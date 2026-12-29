package com.jfile.security;

import com.jfile.config.JFileProperties;
import com.jfile.model.Device;
import com.jfile.repository.DeviceRepository;
import com.jfile.repository.SessionRepository;
import com.jfile.service.EventService;
import com.jfile.util.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 6 位 PIN 配对鉴权。
 *
 * <ul>
 *   <li>PIN 可由 {@code --jfile.pin=xxxxxx} 固定，未配置则启动随机生成并打印。</li>
 *   <li>配对成功签发随机会话令牌（Cookie 持有，数据库只存其 SHA-256 哈希）。</li>
 *   <li>设备身份 = 公开 device_id + 保密令牌（长效 Cookie，数据库只存哈希）；
 *       会话过期重新配对时凭令牌认回同一台设备，主机授予的权限因此被记住。</li>
 *   <li>同一 IP 配对失败有速率限制，防局域网内爆破 6 位 PIN。</li>
 *   <li>{@code --jfile.auth-enabled=false} 可整体关闭（可信网络自担风险）。</li>
 * </ul>
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    public static final String COOKIE_NAME = "JFILE_SESSION";
    /** 设备认回令牌 Cookie：值形如 deviceId.secret，secret 只存哈希。 */
    public static final String DEVICE_COOKIE_NAME = "JFILE_DEVICE";

    private static final int MAX_FAILURES = 5;
    private static final Duration LOCKOUT = Duration.ofMinutes(5);
    private static final Duration FAILURE_WINDOW = Duration.ofMinutes(5);

    private final JFileProperties properties;
    private final SessionRepository sessions;
    private final DeviceRepository devices;
    private final EventService events;
    private final SecureRandom random = new SecureRandom();
    private final String pin;
    private final Map<String, FailureRecord> failures = new ConcurrentHashMap<>();

    /** 二维码配对令牌有效期：够全班扫码，又不至于截图长期有效。 */
    private static final Duration QR_TOKEN_TTL = Duration.ofMinutes(10);
    /** 当前二维码令牌的哈希与过期时间（内存态，重启即失效；只存哈希）。 */
    private volatile String qrTokenHash;
    private volatile Instant qrTokenExpiresAt;

    private record FailureRecord(int count, Instant firstFailureAt, Instant lockedUntil) {
    }

    /**
     * 配对结果：会话令牌明文（只进 Cookie）+ 设备身份 + 过期时间。
     * deviceCookieValue 非空时表示新建了设备，调用方需下发设备 Cookie；
     * 认回旧设备时为空（沿用浏览器已有的设备 Cookie）。
     */
    public record PairResult(String token, String deviceId, String deviceName,
                             Instant expiresAt, String deviceCookieValue) {
    }

    /** 二维码配对令牌：明文只进二维码，服务端只留哈希。 */
    public record QrToken(String token, Instant expiresAt) {
    }

    public AuthService(JFileProperties properties, SessionRepository sessions,
                       DeviceRepository devices, EventService events) {
        this.properties = properties;
        this.sessions = sessions;
        this.devices = devices;
        this.events = events;
        String configured = properties.getPin() == null ? "" : properties.getPin().trim();
        if (!configured.isEmpty() && !configured.matches("\\d{6}")) {
            throw new IllegalStateException("jfile.pin 必须是 6 位数字");
        }
        this.pin = configured.isEmpty()
                ? String.format("%06d", random.nextInt(1_000_000))
                : configured;
    }

    public boolean isAuthEnabled() {
        return properties.isAuthEnabled();
    }

    /** 当前 PIN（仅供启动横幅打印到主机控制台，绝不通过接口暴露）。 */
    public String currentPin() {
        return pin;
    }

    /**
     * 用 PIN 配对新设备。
     *
     * @param clientIp   客户端 IP（速率限制维度）
     * @param pinInput   用户输入的 PIN
     * @param deviceName 设备名（可空）
     */
    public PairResult pair(String clientIp, String pinInput, String deviceName) {
        return pair(clientIp, pinInput, deviceName, null, null);
    }

    public PairResult pair(String clientIp, String pinInput, String deviceName,
                           String userAgent, String deviceCookieValue) {
        Instant now = Instant.now();
        checkNotLocked(clientIp, now);
        boolean matches = pinInput != null && MessageDigest.isEqual(
                pin.getBytes(StandardCharsets.UTF_8),
                pinInput.trim().getBytes(StandardCharsets.UTF_8));
        if (!matches) {
            registerFailure(clientIp, now);
            throw ApiException.unauthorized("PIN 不正确");
        }
        failures.remove(clientIp);
        return createSession(deviceName, userAgent, deviceCookieValue, now);
    }

    /**
     * 签发新的二维码配对令牌（扫码即配对，免输 PIN）。
     * 每次签发都会轮换：旧二维码立即作废，截图转发出去也用不了。
     * 有效期内可多次使用，方便班长把二维码发群里全班扫。
     */
    public QrToken issueQrToken() {
        byte[] tokenBytes = new byte[24];
        random.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
        Instant expiresAt = Instant.now().plus(QR_TOKEN_TTL);
        qrTokenHash = hashToken(token);
        qrTokenExpiresAt = expiresAt;
        return new QrToken(token, expiresAt);
    }

    /** 用二维码令牌配对：校验哈希与有效期，失败同样计入 IP 速率限制。 */
    public PairResult pairWithQrToken(String clientIp, String tokenInput, String deviceName) {
        return pairWithQrToken(clientIp, tokenInput, deviceName, null, null);
    }

    public PairResult pairWithQrToken(String clientIp, String tokenInput, String deviceName,
                                      String userAgent, String deviceCookieValue) {
        Instant now = Instant.now();
        checkNotLocked(clientIp, now);
        boolean matches = tokenInput != null
                && qrTokenHash != null
                && qrTokenExpiresAt != null
                && qrTokenExpiresAt.isAfter(now)
                && MessageDigest.isEqual(
                        qrTokenHash.getBytes(StandardCharsets.UTF_8),
                        hashToken(tokenInput.trim()).getBytes(StandardCharsets.UTF_8));
        if (!matches) {
            registerFailure(clientIp, now);
            throw ApiException.unauthorized("二维码已过期，请重新扫码或输入 PIN");
        }
        failures.remove(clientIp);
        return createSession(deviceName, userAgent, deviceCookieValue, now);
    }

    private void checkNotLocked(String clientIp, Instant now) {
        FailureRecord record = failures.get(clientIp);
        if (record != null && record.lockedUntil() != null && record.lockedUntil().isAfter(now)) {
            throw ApiException.tooManyRequests("配对失败次数过多，请稍后再试");
        }
    }

    private PairResult createSession(String deviceName, String userAgent,
                                     String deviceCookieValue, Instant now) {
        byte[] tokenBytes = new byte[32];
        random.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
        String name = normalizeDeviceName(deviceName);
        String ua = normalizeUserAgent(userAgent);

        // 先凭设备 Cookie 认回旧设备（权限随之保留），认不回才新建
        Device device = recognizeDevice(deviceCookieValue).orElse(null);
        String newDeviceCookie = null;
        if (device == null) {
            byte[] secretBytes = new byte[32];
            random.nextBytes(secretBytes);
            String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(secretBytes);
            device = new Device(UUID.randomUUID().toString(), name, ua, now, now, false, false);
            devices.insert(device, hashToken(secret));
            newDeviceCookie = device.id() + "." + secret;
            log.info("新设备首次配对: {}", name);
        } else {
            devices.touch(device.id(), name, ua, now);
            log.info("已认回设备并配对: {}", name);
        }

        Instant expiresAt = now.plus(properties.getSessionTtl());
        sessions.insert(hashToken(token), device.id(), name, now, expiresAt);
        return new PairResult(token, device.id(), name, expiresAt, newDeviceCookie);
    }

    /** 解析设备 Cookie 并校验保密令牌；格式不对或令牌不对一律认不回。 */
    private Optional<Device> recognizeDevice(String deviceCookieValue) {
        if (deviceCookieValue == null || deviceCookieValue.isBlank()) {
            return Optional.empty();
        }
        int dot = deviceCookieValue.indexOf('.');
        if (dot <= 0 || dot == deviceCookieValue.length() - 1) {
            return Optional.empty();
        }
        String deviceId = deviceCookieValue.substring(0, dot);
        String secret = deviceCookieValue.substring(dot + 1);
        return devices.findByIdAndSecretHash(deviceId, hashToken(secret));
    }

    private String normalizeUserAgent(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return null;
        }
        String trimmed = userAgent.trim();
        return trimmed.length() > 256 ? trimmed.substring(0, 256) : trimmed;
    }

    private void registerFailure(String clientIp, Instant now) {
        failures.compute(clientIp, (ip, old) -> {
            if (old == null || old.firstFailureAt().plus(FAILURE_WINDOW).isBefore(now)) {
                return new FailureRecord(1, now, null);
            }
            int count = old.count() + 1;
            Instant lockedUntil = count >= MAX_FAILURES ? now.plus(LOCKOUT) : null;
            return new FailureRecord(count, old.firstFailureAt(), lockedUntil);
        });
    }

    /** 校验会话令牌，返回设备身份与当前权限；无效或过期返回空。 */
    public Optional<SessionRepository.SessionInfo> authenticate(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String tokenHash = hashToken(token);
        Instant now = Instant.now();
        Optional<SessionRepository.SessionInfo> session = sessions.findSession(tokenHash, now);
        // 最近活跃时间节流更新（5 分钟一次），避免每个请求都写库
        session.filter(info -> info.lastSeenAt().plus(Duration.ofMinutes(5)).isBefore(now))
                .ifPresent(info -> {
                    sessions.touch(tokenHash, now);
                    if (info.deviceId() != null) {
                        devices.touchLastSeen(info.deviceId(), now);
                    }
                });
        return session;
    }

    // ---- 设备管理（仅主机调用，入口在 AdminController，拦截器已限 localhost） ----

    public List<Device> listDevices() {
        return devices.listAll();
    }

    /** 授予 / 收回权限：后端鉴权实时读 devices 表，下一个请求立即生效。 */
    public Device updateDevicePermissions(String deviceId, boolean canDeleteAll, boolean canConfigure) {
        if (!devices.updatePermissions(deviceId, canDeleteAll, canConfigure)) {
            throw ApiException.notFound("设备不存在");
        }
        events.publish("device.permissions", java.util.Map.of("deviceId", deviceId));
        return devices.findById(deviceId).orElseThrow(() -> ApiException.notFound("设备不存在"));
    }

    public Device renameDevice(String deviceId, String name) {
        String normalized = normalizeDeviceName(name);
        if (!devices.rename(deviceId, normalized)) {
            throw ApiException.notFound("设备不存在");
        }
        events.publish("device.permissions", java.util.Map.of("deviceId", deviceId));
        return devices.findById(deviceId).orElseThrow(() -> ApiException.notFound("设备不存在"));
    }

    /** 踢下线：删会话并断开 SSE，设备与权限保留，重新配对仍认回。 */
    public void kickDevice(String deviceId) {
        if (devices.findById(deviceId).isEmpty()) {
            throw ApiException.notFound("设备不存在");
        }
        sessions.deleteByDeviceId(deviceId);
        events.closeDevice(deviceId);
        events.publish("device.revoked", java.util.Map.of("deviceId", deviceId));
    }

    /** 忘记设备：删会话与设备记录，权限一并清掉，下次配对是全新设备。 */
    public void forgetDevice(String deviceId) {
        sessions.deleteByDeviceId(deviceId);
        if (!devices.delete(deviceId)) {
            throw ApiException.notFound("设备不存在");
        }
        events.closeDevice(deviceId);
        events.publish("device.revoked", java.util.Map.of("deviceId", deviceId));
    }

    public void logout(String token) {
        if (token != null && !token.isBlank()) {
            sessions.delete(hashToken(token));
        }
    }

    static String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("系统不支持 SHA-256 算法", e);
        }
    }

    private String normalizeDeviceName(String deviceName) {
        if (deviceName == null || deviceName.isBlank()) {
            return "未命名设备";
        }
        String trimmed = deviceName.trim();
        return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
    }
}
