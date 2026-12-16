package com.jfile.security;

import com.jfile.config.JFileProperties;
import com.jfile.repository.SessionRepository;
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
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 6 位 PIN 配对鉴权。
 *
 * <ul>
 *   <li>PIN 可由 {@code --jfile.pin=xxxxxx} 固定，未配置则启动随机生成并打印。</li>
 *   <li>配对成功签发随机会话令牌（Cookie 持有，数据库只存其 SHA-256 哈希）。</li>
 *   <li>同一 IP 配对失败有速率限制，防局域网内爆破 6 位 PIN。</li>
 *   <li>{@code --jfile.auth-enabled=false} 可整体关闭（可信网络自担风险）。</li>
 * </ul>
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    public static final String COOKIE_NAME = "JFILE_SESSION";

    private static final int MAX_FAILURES = 5;
    private static final Duration LOCKOUT = Duration.ofMinutes(5);
    private static final Duration FAILURE_WINDOW = Duration.ofMinutes(5);

    private final JFileProperties properties;
    private final SessionRepository sessions;
    private final SecureRandom random = new SecureRandom();
    private final String pin;
    private final Map<String, FailureRecord> failures = new ConcurrentHashMap<>();

    private record FailureRecord(int count, Instant firstFailureAt, Instant lockedUntil) {
    }

    /** 配对结果：会话令牌明文（只进 Cookie）+ 设备名 + 过期时间。 */
    public record PairResult(String token, String deviceName, Instant expiresAt) {
    }

    public AuthService(JFileProperties properties, SessionRepository sessions) {
        this.properties = properties;
        this.sessions = sessions;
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
        Instant now = Instant.now();
        FailureRecord record = failures.get(clientIp);
        if (record != null && record.lockedUntil() != null && record.lockedUntil().isAfter(now)) {
            throw ApiException.tooManyRequests("配对失败次数过多，请稍后再试");
        }
        boolean matches = pinInput != null && MessageDigest.isEqual(
                pin.getBytes(StandardCharsets.UTF_8),
                pinInput.trim().getBytes(StandardCharsets.UTF_8));
        if (!matches) {
            registerFailure(clientIp, now);
            throw ApiException.unauthorized("PIN 不正确");
        }
        failures.remove(clientIp);
        byte[] tokenBytes = new byte[32];
        random.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
        String name = normalizeDeviceName(deviceName);
        Instant expiresAt = now.plus(properties.getSessionTtl());
        sessions.insert(hashToken(token), name, now, expiresAt);
        log.info("新设备配对成功: {}", name);
        return new PairResult(token, name, expiresAt);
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

    /** 校验会话令牌，返回设备名；无效或过期返回空。 */
    public Optional<String> authenticate(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return sessions.findDeviceName(hashToken(token), Instant.now());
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
