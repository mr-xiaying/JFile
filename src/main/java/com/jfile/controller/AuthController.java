package com.jfile.controller;

import com.jfile.config.JFileProperties;
import com.jfile.security.AuthInterceptor;
import com.jfile.security.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/**
 * PIN 配对接口。配对成功后下发 HttpOnly 会话 Cookie；
 * 局域网走 http，Cookie 不能设 Secure（否则浏览器不发送），
 * 靠 HttpOnly + SameSite=Lax + 写操作自定义头防窃取与 CSRF。
 */
@RestController
@RequestMapping("/api/v2/auth")
public class AuthController {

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

    public record PairResponse(String deviceName, String expiresAt) {
    }

    public record MeResponse(boolean authEnabled, boolean paired, String deviceName) {
    }

    @PostMapping("/pair")
    public ResponseEntity<PairResponse> pair(@RequestBody PairRequest body, HttpServletRequest request) {
        return withSessionCookie(authService.pair(
                request.getRemoteAddr(),
                body == null ? null : body.pin(),
                body == null ? null : body.deviceName()));
    }

    /**
     * 签发二维码配对令牌。仅本机或已配对设备可取（未配对者不能给自己发通行证）；
     * 每次签发轮换旧令牌。前端把令牌放进二维码 URL 的 #pair= 片段，扫码即配对。
     */
    @GetMapping("/qr-token")
    public QrTokenResponse qrToken(HttpServletRequest request) {
        if (authService.isAuthEnabled()
                && !AuthInterceptor.isLocalhost(request)
                && authService.authenticate(AuthInterceptor.readSessionCookie(request)).isEmpty()) {
            throw com.jfile.util.ApiException.unauthorized("尚未配对，不能签发二维码令牌");
        }
        AuthService.QrToken token = authService.issueQrToken();
        return new QrTokenResponse(token.token(), token.expiresAt().toString());
    }

    /** 扫码自动配对：令牌在 URL 片段里，前端读出后调用本接口。 */
    @PostMapping("/pair-qr")
    public ResponseEntity<PairResponse> pairQr(@RequestBody QrPairRequest body, HttpServletRequest request) {
        return withSessionCookie(authService.pairWithQrToken(
                request.getRemoteAddr(),
                body == null ? null : body.token(),
                body == null ? null : body.deviceName()));
    }

    private ResponseEntity<PairResponse> withSessionCookie(AuthService.PairResult result) {
        ResponseCookie cookie = ResponseCookie.from(AuthService.COOKIE_NAME, result.token())
                .httpOnly(true)
                .sameSite("Lax")
                .path("/")
                .maxAge(properties.getSessionTtl())
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(new PairResponse(result.deviceName(), result.expiresAt().toString()));
    }

    /** 前端启动时探测：是否需要配对、当前设备是否已配对。 */
    @GetMapping("/me")
    public MeResponse me(HttpServletRequest request) {
        if (!authService.isAuthEnabled() || AuthInterceptor.isLocalhost(request)) {
            return new MeResponse(authService.isAuthEnabled(), true, "本机");
        }
        Optional<String> deviceName = authService.authenticate(
                AuthInterceptor.readSessionCookie(request));
        return new MeResponse(true, deviceName.isPresent(), deviceName.orElse(null));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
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
