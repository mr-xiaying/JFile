package com.jfile.security;

import com.jfile.config.JFileProperties;
import com.jfile.db.Database;
import com.jfile.model.ClipboardItem;
import com.jfile.repository.ClipboardRepository;
import com.jfile.repository.DeviceRepository;
import com.jfile.repository.FileRepository;
import com.jfile.repository.SessionRepository;
import com.jfile.repository.SettingsRepository;
import com.jfile.service.ClipboardService;
import com.jfile.service.EventService;
import com.jfile.service.FileService;
import com.jfile.service.RuntimeConfig;
import com.jfile.service.StorageService;
import com.jfile.util.ApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DevicePermissionTest {

    @TempDir
    Path tempDir;

    private Database db;
    private AuthService authService;
    private FileService fileService;
    private ClipboardService clipboardService;

    @BeforeEach
    void setUp() {
        JFileProperties properties = new JFileProperties();
        properties.setDataDir(tempDir);
        properties.setPin("123456");
        db = new Database(tempDir);
        EventService events = new EventService();
        authService = new AuthService(properties, new SessionRepository(db),
                new DeviceRepository(db), events);
        RuntimeConfig runtimeConfig = new RuntimeConfig(properties, new SettingsRepository(db));
        fileService = new FileService(db, properties, runtimeConfig, new StorageService(db),
                new FileRepository(db), new ClipboardRepository(db),
                new SessionRepository(db), events);
        clipboardService = new ClipboardService(new ClipboardRepository(db),
                fileService, runtimeConfig, events);
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    @Test
    void deviceIsRecognizedAfterReloginAndPermissionsAreRemembered() {
        AuthService.PairResult first = authService.pair(
                "192.168.1.20", "123456", "小米手机", "UA", null);
        assertTrue(first.deviceCookieValue() != null && first.deviceCookieValue().contains("."));
        // 新设备默认无权限
        SessionRepository.SessionInfo info = authService.authenticate(first.token()).orElseThrow();
        assertFalse(info.canDeleteAll());
        assertFalse(info.canConfigure());

        authService.updateDevicePermissions(first.deviceId(), true, true);
        // 授予后当前会话立即生效（鉴权实时读 devices 表）
        info = authService.authenticate(first.token()).orElseThrow();
        assertTrue(info.canDeleteAll());
        assertTrue(info.canConfigure());

        // 注销后凭设备 Cookie 重新配对：同一台设备，权限还在，不下发新 Cookie
        authService.logout(first.token());
        AuthService.PairResult second = authService.pair(
                "192.168.1.20", "123456", "小米手机", "UA", first.deviceCookieValue());
        assertEquals(first.deviceId(), second.deviceId());
        assertNull(second.deviceCookieValue());
        info = authService.authenticate(second.token()).orElseThrow();
        assertTrue(info.canDeleteAll());
        assertTrue(info.canConfigure());

        // 收回后立即失效
        authService.updateDevicePermissions(first.deviceId(), false, false);
        info = authService.authenticate(second.token()).orElseThrow();
        assertFalse(info.canDeleteAll());
        assertFalse(info.canConfigure());
    }

    @Test
    void wrongDeviceSecretCreatesNewDevice() {
        AuthService.PairResult first = authService.pair(
                "192.168.1.20", "123456", "手机", "UA", null);
        String forged = first.deviceId() + ".forged-secret";
        AuthService.PairResult second = authService.pair(
                "192.168.1.21", "123456", "冒充者", "UA", forged);
        assertNotEquals(first.deviceId(), second.deviceId());
        assertFalse(authService.authenticate(second.token()).orElseThrow().canConfigure());
    }

    @Test
    void kickInvalidatesSessionButKeepsDeviceAndPermissions() {
        AuthService.PairResult first = authService.pair(
                "192.168.1.20", "123456", "手机", "UA", null);
        authService.updateDevicePermissions(first.deviceId(), true, false);
        authService.kickDevice(first.deviceId());
        assertTrue(authService.authenticate(first.token()).isEmpty());
        assertEquals(1, authService.listDevices().size());

        AuthService.PairResult second = authService.pair(
                "192.168.1.20", "123456", "手机", "UA", first.deviceCookieValue());
        assertEquals(first.deviceId(), second.deviceId());
        assertTrue(authService.authenticate(second.token()).orElseThrow().canDeleteAll());
    }

    @Test
    void forgetRemovesDeviceAndPermissions() {
        AuthService.PairResult first = authService.pair(
                "192.168.1.20", "123456", "手机", "UA", null);
        authService.updateDevicePermissions(first.deviceId(), true, true);
        authService.forgetDevice(first.deviceId());
        assertTrue(authService.authenticate(first.token()).isEmpty());
        assertEquals(0, authService.listDevices().size());

        AuthService.PairResult second = authService.pair(
                "192.168.1.20", "123456", "手机", "UA", first.deviceCookieValue());
        assertNotEquals(first.deviceId(), second.deviceId());
        assertFalse(authService.authenticate(second.token()).orElseThrow().canDeleteAll());
    }

    @Test
    void uploadDoesNotCommitWhenSessionRevokedMidUpload() {
        byte[] content = "in-flight".getBytes(StandardCharsets.UTF_8);
        ApiException ex = assertThrows(ApiException.class, () -> fileService.upload(
                new ByteArrayInputStream(content), "a.txt", "手机", "device-a",
                null, content.length, () -> false));
        assertEquals("UNAUTHORIZED", ex.getCode());
        assertEquals(0, fileService.count());
        assertEquals(0, fileService.usedBytes());
    }

    @Test
    void ordinaryDeviceDeletesOnlyOwnFilesAndClipboard() throws IOException {
        RequestPrincipal alice = new RequestPrincipal(false, "device-a", "Alice", false, false);
        RequestPrincipal bob = new RequestPrincipal(false, "device-b", "Bob", false, false);
        RequestPrincipal bobAdmin = new RequestPrincipal(false, "device-b", "Bob", true, false);

        byte[] content = "mine".getBytes(StandardCharsets.UTF_8);
        FileService.UploadResult uploaded = fileService.upload(
                new ByteArrayInputStream(content), "a.txt", "Alice", "device-a", null, content.length);

        ApiException ex = assertThrows(ApiException.class,
                () -> fileService.delete(uploaded.file().id(), bob));
        assertEquals("FORBIDDEN", ex.getCode());
        fileService.delete(uploaded.file().id(), alice); // 本人可删

        FileService.UploadResult second = fileService.upload(
                new ByteArrayInputStream(content), "a2.txt", "Alice", "device-a", null, content.length);
        fileService.delete(second.file().id(), bobAdmin); // can_delete_all 可删他人

        ClipboardItem item = clipboardService.addText("hello", "Alice", "device-a");
        assertThrows(ApiException.class, () -> clipboardService.delete(item.id(), bob));
        assertThrows(ApiException.class, () -> clipboardService.clearAll(bob));
        clipboardService.delete(item.id(), alice);
        clipboardService.addText("x", "Alice", "device-a");
        assertEquals(1, clipboardService.clearAll(RequestPrincipal.host()));
    }
}
