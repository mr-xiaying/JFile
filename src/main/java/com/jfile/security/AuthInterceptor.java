package com.jfile.security;

import com.jfile.util.ApiException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.net.InetAddress;
import java.util.Optional;
import java.util.Set;

/**
 * API 鉴权拦截器（注册范围见 WebConfig）：
 * <ul>
 *   <li>{@code /api/v2/auth/**} 放行（配对入口本身）；</li>
 *   <li>{@code /api/v2/admin/**} 严格仅 localhost 可访问，与 PIN 无关；</li>
 *   <li>其余 {@code /api/v2/**} 需有效会话 Cookie（auth 关闭时放行）；</li>
 *   <li>写操作额外要求自定义请求头，配合 SameSite=Lax Cookie 防 CSRF。</li>
 * </ul>
 * 鉴权通过后设备名写入 request attribute {@link #ATTR_DEVICE_NAME}。
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    public static final String ATTR_DEVICE_NAME = "jfile.deviceName";
    private static final Set<String> MUTATING_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final AuthService authService;

    public AuthInterceptor(AuthService authService) {
        this.authService = authService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!isAllowedHost(request.getHeader("Host"))) {
            // 防 DNS 重绑定：外部域名解析到本机时 Host 会带着那个域名，直接拒绝
            throw ApiException.forbidden("不允许通过该域名访问");
        }
        String path = request.getRequestURI();
        if (path.startsWith("/api/v2/admin/")) {
            if (!isLocalhost(request)) {
                throw ApiException.forbidden("管理接口仅允许本机访问");
            }
            request.setAttribute(ATTR_DEVICE_NAME, "本机管理员");
            return true;
        }
        if (!authService.isAuthEnabled() || isLocalhost(request)) {
            // 本机访问免配对：主机自己打开页面不用输 PIN
            request.setAttribute(ATTR_DEVICE_NAME, "本机");
            return true;
        }
        String token = readSessionCookie(request);
        Optional<String> deviceName = authService.authenticate(token);
        if (deviceName.isEmpty()) {
            throw ApiException.unauthorized("尚未配对或会话已过期，请先输入 PIN 配对");
        }
        if (MUTATING_METHODS.contains(request.getMethod())
                && request.getHeader("X-JFile-Request") == null) {
            throw ApiException.forbidden("缺少请求标识头");
        }
        request.setAttribute(ATTR_DEVICE_NAME, deviceName.get());
        return true;
    }

    /**
     * Host 白名单：localhost、IP 字面量、*.local（mDNS）、单标签主机名（如 DESKTOP-ABC）。
     * 带点的公网域名一律拒绝，堵住 DNS 重绑定打本机服务的路。
     */
    static boolean isAllowedHost(String hostHeader) {
        if (hostHeader == null || hostHeader.isBlank()) {
            return true;
        }
        String host = hostHeader.trim();
        if (host.startsWith("[")) {
            return true; // IPv6 字面量
        }
        int colon = host.lastIndexOf(':');
        if (colon > 0) {
            host = host.substring(0, colon);
        }
        host = host.toLowerCase(java.util.Locale.ROOT);
        if (host.equals("localhost") || host.endsWith(".local") || !host.contains(".")) {
            return true;
        }
        // IPv4 字面量
        return host.matches("\\d{1,3}(\\.\\d{1,3}){3}");
    }

    /** 是否本机回环访问。只认 TCP 对端地址，不信任 X-Forwarded-For 等可伪造头。 */
    public static boolean isLocalhost(HttpServletRequest request) {
        try {
            return InetAddress.getByName(request.getRemoteAddr()).isLoopbackAddress();
        } catch (Exception e) {
            return false;
        }
    }

    public static String readSessionCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (AuthService.COOKIE_NAME.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
