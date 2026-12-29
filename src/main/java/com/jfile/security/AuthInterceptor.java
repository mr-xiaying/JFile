package com.jfile.security;

import com.jfile.repository.SessionRepository;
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
 *   <li>主机（localhost 回环）天然最高权限，免配对且不可撤销；</li>
 *   <li>{@code /api/v2/admin/devices/**} 设备权限管理永远仅主机，
 *       即使设备被授予 can_configure 也调不了；</li>
 *   <li>{@code /api/v2/admin/config}、{@code /api/v2/admin/storage-dir}
 *       主机或被授予 can_configure 的设备可访问；</li>
 *   <li>其余 {@code /api/v2/**} 需有效会话 Cookie（auth 关闭时放行）；</li>
 *   <li>全部写操作要求自定义请求头，配合 SameSite=Lax Cookie 防 CSRF
 *       （含主机本机请求，堵住恶意网页打 localhost 的路）。</li>
 * </ul>
 * 鉴权通过后主体写入 request attribute {@link #ATTR_PRINCIPAL}。
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    public static final String ATTR_DEVICE_NAME = "jfile.deviceName";
    public static final String ATTR_PRINCIPAL = "jfile.principal";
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
        if (MUTATING_METHODS.contains(request.getMethod())
                && request.getHeader("X-JFile-Request") == null) {
            throw ApiException.forbidden("缺少请求标识头");
        }

        String path = request.getRequestURI();
        boolean host = isLocalhost(request);
        RequestPrincipal principal;
        if (host) {
            principal = RequestPrincipal.host();
        } else if (!authService.isAuthEnabled()) {
            principal = RequestPrincipal.authDisabledGuest();
        } else {
            Optional<SessionRepository.SessionInfo> session =
                    authService.authenticate(readSessionCookie(request));
            if (session.isEmpty()) {
                throw ApiException.unauthorized("尚未配对或会话已过期，请先输入 PIN 配对");
            }
            SessionRepository.SessionInfo info = session.get();
            principal = new RequestPrincipal(false, info.deviceId(), info.deviceName(),
                    info.canDeleteAll(), info.canConfigure());
        }

        if (path.startsWith("/api/v2/admin/devices") && !principal.hostAdmin()) {
            throw ApiException.forbidden("设备权限管理仅允许主机操作");
        }
        if ((path.equals("/api/v2/admin/config") || path.equals("/api/v2/admin/storage-dir"))
                && !principal.hostAdmin() && !principal.canConfigure()) {
            throw ApiException.forbidden("当前设备没有修改设置的权限，请让主机在设备管理里授予");
        }

        request.setAttribute(ATTR_PRINCIPAL, principal);
        request.setAttribute(ATTR_DEVICE_NAME, principal.deviceName());
        return true;
    }

    /** 从 request 取主体；拦截器保证已写入，缺失时按最严的普通设备处理。 */
    public static RequestPrincipal principal(HttpServletRequest request) {
        Object value = request.getAttribute(ATTR_PRINCIPAL);
        if (value instanceof RequestPrincipal principal) {
            return principal;
        }
        return new RequestPrincipal(false, null, "未知设备", false, false);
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
        return readCookie(request, AuthService.COOKIE_NAME);
    }

    public static String readDeviceCookie(HttpServletRequest request) {
        return readCookie(request, AuthService.DEVICE_COOKIE_NAME);
    }

    private static String readCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
