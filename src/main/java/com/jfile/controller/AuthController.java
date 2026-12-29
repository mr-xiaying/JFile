package com.jfile.controller;

import com.jfile.config.JFileProperties;
import com.jfile.repository.SessionRepository;
import com.jfile.security.AuthInterceptor;
import com.jfile.security.AuthService;
import com.jfile.util.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Optional;

/**
 * PIN / 扫码配对接口。配对成功下发 HttpOnly 会话 Cookie；
 * 首次配对再下发长效设备 Cookie（公开 ID + 保密令牌），
 * 以后会话过期重新配对时凭它认回同一台设备并保留主机授予的权限。
 * 局域网走 http，Cookie 不能设 Secure（否则浏览器不发送），
 * 靠 HttpOnly + SameSite=Lax + 写操作自定义头防窃取与 CSRF。
 */
@RestController
@RequestMapping("/api/v2/auth")
public class AuthController {

    /** 设备 Cookie 有效期：足够长，权限记忆不因 Cookie 过期丢失。 */
    private static final Duration DEVICE_COOKIE_TTL = Duration.ofDays(3650);

    private final AuthService authService;
    private final JFileProperties properties;

    public AuthController(AuthService authService, JFileProperties properties) {
        this.authService = authService;
        this.properties = properties;
    }

    public record PairRequest(String pin, String deviceName) {
    }

    public record QrPairRequest(String token, String deviceName) {
    }

    public record QrTokenResponse(String token, String expiresAt) {
    }

    public record PairResponse(String deviceId, String deviceName, String expiresAt) {
    }

    /**
     * 当前身份：hostAdmin 为主机最高权限；canDeleteAll / canConfigure
     * 是主机授予这台设备的权限，前端据此显隐按钮，后端始终再校验一遍。
     */
    /** app 是单实例探测的专属标识字段，第二个实例靠它确认端口上跑的是 JFile。 */
    public record MeResponse(String app, boolean authEnabled, boolean paired, String deviceId,
                             String deviceName, boolean hostAdmin,
                             boolean canDeleteAll, boolean canConfigure) {
    }

    @PostMapping("/pair")
    public ResponseEntity<PairResponse> pair(@RequestBody PairRequest body, HttpServletRequest request) {
        requireCsrfHeader(request);
        return withCookies(authService.pair(
                request.getRemoteAddr(),
                body == null ? null : body.pin(),
                body == null ? null : body.deviceName(),
                request.getHeader("User-Agent"),
                AuthInterceptor.readDeviceCookie(request)));
    }

    /**
     * 签发二维码配对令牌。仅主机或有 can_configure 的设备可取：
     * 普通设备不能自己给别人发通行证。每次签发轮换旧令牌，
     * 前端把令牌放进二维码 URL 的 #pair= 片段，扫码即配对。
     */
    @GetMapping("/qr-token")
    public QrTokenResponse qrToken(HttpServletRequest request) {
        // 签发会轮换旧令牌，是写操作：要求防 CSRF 头，恶意网页的 <img> 请求带不了
        requireCsrfHeader(request);
        if (authService.isAuthEnabled() && !AuthInterceptor.isLocalhost(request)) {
            Optional<SessionRepository.SessionInfo> session =
                    authService.authenticate(AuthInterceptor.readSessionCookie(request));
            if (session.isEmpty()) {
                throw ApiException.unauthorized("尚未配对，不能签发二维码令牌");
            }
            if (!session.get().canConfigure()) {
                throw ApiException.forbidden("当前设备没有邀请新设备的权限，请在主机上打开二维码");
            }
        }
        AuthService.QrToken token = authService.issueQrToken();
        return new QrTokenResponse(token.token(), token.expiresAt().toString());
    }

    /** 扫码自动配对：令牌在 URL 片段里，前端读出后调用本接口。 */
    @PostMapping("/pair-qr")
    public ResponseEntity<PairResponse> pairQr(@RequestBody QrPairRequest body, HttpServletRequest request) {
        requireCsrfHeader(request);
        return withCookies(authService.pairWithQrToken(
                request.getRemoteAddr(),
                body == null ? null : body.token(),
                body == null ? null : body.deviceName(),
                request.getHeader("User-Agent"),
                AuthInterceptor.readDeviceCookie(request)));
    }

    /** auth 接口不在拦截器范围内，写操作的防 CSRF 头在这里手动校验。 */
    private void requireCsrfHeader(HttpServletRequest request) {
        if (request.getHeader("X-JFile-Request") == null) {
            throw ApiException.forbidden("缺少请求标识头");
        }
    }

    private ResponseEntity<PairResponse> withCookies(AuthService.PairResult result) {
        ResponseCookie sessionCookie = ResponseCookie.from(AuthService.COOKIE_NAME, result.token())
                .httpOnly(true)
                .sameSite("Lax")
                .path("/")
                .maxAge(properties.getSessionTtl())
                .build();
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, sessionCookie.toString());
        if (result.deviceCookieValue() != null) {
            ResponseCookie deviceCookie = ResponseCookie
                    .from(AuthService.DEVICE_COOKIE_NAME, result.deviceCookieValue())
                    .httpOnly(true)
                    .sameSite("Lax")
                    .path("/")
                    .maxAge(DEVICE_COOKIE_TTL)
                    .build();
            builder.header(HttpHeaders.SET_COOKIE, deviceCookie.toString());
        }
        return builder.body(new PairResponse(
                result.deviceId(), result.deviceName(), result.expiresAt().toString()));
    }

    /** 前端启动时探测：是否需要配对、当前身份与权限。 */
    @GetMapping("/me")
    public MeResponse me(HttpServletRequest request) {
        if (AuthInterceptor.isLocalhost(request)) {
            return new MeResponse("JFile", authService.isAuthEnabled(), true, null, "本机", true, true, true);
        }
        if (!authService.isAuthEnabled()) {
            return new MeResponse("JFile", false, true, null, "访客设备", false, true, false);
        }
        Optional<SessionRepository.SessionInfo> session =
                authService.authenticate(AuthInterceptor.readSessionCookie(request));
        return session
                .map(info -> new MeResponse("JFile", true, true, info.deviceId(), info.deviceName(),
                        false, info.canDeleteAll(), info.canConfigure()))
                .orElseGet(() -> new MeResponse("JFile", true, false, null, null, false, false, false));
    }

    /** 注销只清会话；设备 Cookie 保留，重新配对仍认回同一台设备与权限。 */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        requireCsrfHeader(request);
        authService.logout(AuthInterceptor.readSessionCookie(request));
        ResponseCookie cleared = ResponseCookie.from(AuthService.COOKIE_NAME, "")
                .httpOnly(true)
                .sameSite("Lax")
                .path("/")
                .maxAge(0)
                .build();
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cleared.toString())
                .build();
    }
}
