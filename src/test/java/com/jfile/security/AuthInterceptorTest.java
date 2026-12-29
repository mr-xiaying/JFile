package com.jfile.security;

import com.jfile.config.JFileProperties;
import com.jfile.controller.AuthController;
import com.jfile.db.Database;
import com.jfile.repository.DeviceRepository;
import com.jfile.repository.SessionRepository;
import com.jfile.service.EventService;
import com.jfile.util.ApiException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthInterceptorTest {

    @TempDir
    Path tempDir;

    private Database db;
    private AuthService authService;
    private AuthInterceptor interceptor;

    @BeforeEach
    void setUp() {
        JFileProperties properties = new JFileProperties();
        properties.setDataDir(tempDir);
        properties.setPin("123456");
        db = new Database(tempDir);
        authService = new AuthService(properties, new SessionRepository(db),
                new DeviceRepository(db), new EventService());
        interceptor = new AuthInterceptor(authService);
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    private MockHttpServletRequest request(String remoteAddr, String method, String uri,
                                           String sessionToken) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setRemoteAddr(remoteAddr);
        request.addHeader("Host", remoteAddr + ":8080");
        if (!"GET".equals(method)) {
            request.addHeader("X-JFile-Request", "1");
        }
        if (sessionToken != null) {
            request.setCookies(new Cookie(AuthService.COOKIE_NAME, sessionToken));
        }
        return request;
    }

    @Test
    void hostHasFullAccessIncludingDeviceManagement() {
        MockHttpServletRequest req = request("127.0.0.1", "GET", "/api/v2/admin/devices", null);
        assertTrue(interceptor.preHandle(req, new MockHttpServletResponse(), new Object()));
        assertTrue(AuthInterceptor.principal(req).hostAdmin());
    }

    @Test
    void ordinaryDeviceCannotChangeSettingsOrManageDevices() {
        AuthService.PairResult paired = authService.pair("192.168.1.20", "123456", "手机");
        ApiException config = assertThrows(ApiException.class, () -> interceptor.preHandle(
                request("192.168.1.20", "PUT", "/api/v2/admin/config", paired.token()),
                new MockHttpServletResponse(), new Object()));
        assertEquals("FORBIDDEN", config.getCode());
        assertThrows(ApiException.class, () -> interceptor.preHandle(
                request("192.168.1.20", "POST", "/api/v2/admin/storage-dir", paired.token()),
                new MockHttpServletResponse(), new Object()));
        assertThrows(ApiException.class, () -> interceptor.preHandle(
                request("192.168.1.20", "GET", "/api/v2/admin/devices", paired.token()),
                new MockHttpServletResponse(), new Object()));
    }

    @Test
    void canConfigureDeviceCanChangeSettingsButNeverManageDevices() {
        AuthService.PairResult paired = authService.pair("192.168.1.20", "123456", "平板");
        authService.updateDevicePermissions(paired.deviceId(), false, true);

        assertTrue(interceptor.preHandle(
                request("192.168.1.20", "PUT", "/api/v2/admin/config", paired.token()),
                new MockHttpServletResponse(), new Object()));
        // 设备权限管理永远仅主机
        ApiException ex = assertThrows(ApiException.class, () -> interceptor.preHandle(
                request("192.168.1.20", "GET", "/api/v2/admin/devices", paired.token()),
                new MockHttpServletResponse(), new Object()));
        assertEquals("FORBIDDEN", ex.getCode());

        // 收回后立即失效
        authService.updateDevicePermissions(paired.deviceId(), false, false);
        assertThrows(ApiException.class, () -> interceptor.preHandle(
                request("192.168.1.20", "PUT", "/api/v2/admin/config", paired.token()),
                new MockHttpServletResponse(), new Object()));
    }

    @Test
    void mutatingRequestsRequireCsrfHeaderEvenFromLocalhost() {
        MockHttpServletRequest req = new MockHttpServletRequest("PUT", "/api/v2/admin/config");
        req.setRemoteAddr("127.0.0.1");
        req.addHeader("Host", "localhost:8080");
        ApiException ex = assertThrows(ApiException.class,
                () -> interceptor.preHandle(req, new MockHttpServletResponse(), new Object()));
        assertEquals("FORBIDDEN", ex.getCode());
    }

    @Test
    void qrTokenIssuingRequiresCsrfHeader() {
        AuthController controller = new AuthController(authService, new JFileProperties());
        MockHttpServletRequest noHeader = new MockHttpServletRequest("GET", "/api/v2/auth/qr-token");
        noHeader.setRemoteAddr("127.0.0.1");
        ApiException ex = assertThrows(ApiException.class, () -> controller.qrToken(noHeader));
        assertEquals("FORBIDDEN", ex.getCode());

        MockHttpServletRequest withHeader = new MockHttpServletRequest("GET", "/api/v2/auth/qr-token");
        withHeader.setRemoteAddr("127.0.0.1");
        withHeader.addHeader("X-JFile-Request", "1");
        assertTrue(controller.qrToken(withHeader).token() != null);
    }

    @Test
    void unpairedDeviceIsUnauthorized() {
        ApiException ex = assertThrows(ApiException.class, () -> interceptor.preHandle(
                request("192.168.1.99", "GET", "/api/v2/files", null),
                new MockHttpServletResponse(), new Object()));
        assertEquals("UNAUTHORIZED", ex.getCode());
    }
}
