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

    public record PairResponse(String deviceName, String expiresAt) {
    }

    public record MeResponse(boolean authEnabled, boolean paired, String deviceName) {
    }

    @PostMapping("/pair")
    public ResponseEntity<PairResponse> pair(@RequestBody PairRequest body, HttpServletRequest request) {
        AuthService.PairResult result = authService.pair(
                request.getRemoteAddr(),
                body == null ? null : body.pin(),
                body == null ? null : body.deviceName());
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
