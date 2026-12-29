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
        authService = new AuthService(properties, new SessionRepository(db),
                new com.jfile.repository.DeviceRepository(db), new com.jfile.service.EventService());
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    @Test
    void pairWithCorrectPinIssuesWorkingSession() {
        AuthService.PairResult result = authService.pair("192.168.1.20", "123456", "小米手机");
        assertEquals("小米手机", result.deviceName());
        assertEquals("小米手机", authService.authenticate(result.token()).orElseThrow().deviceName());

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
    void qrTokenPairsWithoutPinAndRotates() {
        AuthService.QrToken first = authService.issueQrToken();
        AuthService.PairResult result =
                authService.pairWithQrToken("192.168.1.30", first.token(), "扫码手机");
        assertEquals("扫码手机", authService.authenticate(result.token()).orElseThrow().deviceName());

        // 有效期内可多人扫码（班长发群里全班扫）
        authService.pairWithQrToken("192.168.1.31", first.token(), "同学手机");

        // 轮换后旧二维码立即作废
        AuthService.QrToken second = authService.issueQrToken();
        assertThrows(ApiException.class,
                () -> authService.pairWithQrToken("192.168.1.32", first.token(), "截图转发者"));
        authService.pairWithQrToken("192.168.1.32", second.token(), "正常扫码");
    }

    @Test
    void invalidConfiguredPinFailsFast() {
        JFileProperties bad = new JFileProperties();
        bad.setPin("abc");
        assertThrows(IllegalStateException.class,
                () -> new AuthService(bad, new SessionRepository(db),
                        new com.jfile.repository.DeviceRepository(db), new com.jfile.service.EventService()));
    }
}
