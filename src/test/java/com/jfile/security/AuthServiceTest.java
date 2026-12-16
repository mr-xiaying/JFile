package com.jfile.security;

import com.jfile.config.JFileProperties;
import com.jfile.db.Database;
import com.jfile.repository.SessionRepository;
import com.jfile.util.ApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthServiceTest {

    @TempDir
    Path tempDir;

    private Database db;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        JFileProperties properties = new JFileProperties();
        properties.setDataDir(tempDir);
        properties.setPin("123456");
        db = new Database(tempDir);
        authService = new AuthService(properties, new SessionRepository(db));
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    @Test
    void pairWithCorrectPinIssuesWorkingSession() {
        AuthService.PairResult result = authService.pair("192.168.1.20", "123456", "小米手机");
        assertEquals("小米手机", result.deviceName());
        assertEquals("小米手机", authService.authenticate(result.token()).orElseThrow());

        authService.logout(result.token());
        assertTrue(authService.authenticate(result.token()).isEmpty());
    }

    @Test
    void wrongPinIsRejectedAndRateLimited() {
        for (int i = 0; i < 5; i++) {
            assertThrows(ApiException.class,
                    () -> authService.pair("192.168.1.99", "000000", "攻击者"));
        }
        // 锁定后即使 PIN 正确也拒绝
        ApiException ex = assertThrows(ApiException.class,
                () -> authService.pair("192.168.1.99", "123456", "攻击者"));
        assertEquals("TOO_MANY_REQUESTS", ex.getCode());
        // 其他 IP 不受影响
        authService.pair("192.168.1.21", "123456", "正常设备");
    }

    @Test
    void invalidConfiguredPinFailsFast() {
        JFileProperties bad = new JFileProperties();
        bad.setPin("abc");
        assertThrows(IllegalStateException.class,
                () -> new AuthService(bad, new SessionRepository(db)));
    }
}
