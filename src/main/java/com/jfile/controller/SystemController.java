package com.jfile.controller;

import com.jfile.security.AuthInterceptor;
import com.jfile.security.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import com.jfile.service.EventService;
import com.jfile.service.FileService;
import com.jfile.service.RuntimeConfig;
import com.jfile.service.SystemInfoService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/** 系统信息与实时事件流。 */
@RestController
@RequestMapping("/api/v2")
public class SystemController {

    private final SystemInfoService systemInfo;
    private final FileService fileService;
    private final RuntimeConfig runtimeConfig;
    private final AuthService authService;
    private final EventService eventService;

    public SystemController(SystemInfoService systemInfo, FileService fileService,
                            RuntimeConfig runtimeConfig, AuthService authService,
                            EventService eventService) {
        this.systemInfo = systemInfo;
        this.fileService = fileService;
        this.runtimeConfig = runtimeConfig;
        this.authService = authService;
        this.eventService = eventService;
    }

    public record SystemInfoResponse(
            String hostName,
            int port,
            boolean authEnabled,
            List<SystemInfoService.LanAddress> addresses,
            long fileCount,
            long usedBytes,
            long quotaBytes,
            long maxFileSizeBytes,
            int onlineDevices) {
    }

    /**
     * 主机与容量信息。addresses 是过滤虚拟网卡后的真实局域网 IPv4，
     * 前端据此生成扫码链接（取第一个即可）。
     */
    @GetMapping("/system/info")
    public SystemInfoResponse info() {
        return new SystemInfoResponse(
                systemInfo.hostName(),
                systemInfo.serverPort(),
                authService.isAuthEnabled(),
                systemInfo.lanAddresses(),
                fileService.count(),
                fileService.usedBytes(),
                runtimeConfig.totalQuotaBytes(),
                runtimeConfig.maxFileSizeBytes(),
                eventService.onlineCount());
    }

    /**
     * SSE 实时事件流：file.created / file.deleted / clipboard.* /
     * settings.changed / storage.changed / device.permissions / device.revoked。
     * 浏览器用 EventSource 订阅（同源自动带会话 Cookie）。
     */
    @GetMapping(value = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(HttpServletRequest request) {
        // 连接绑定设备，主机踢下线时能断开对应 SSE
        return eventService.register(AuthInterceptor.principal(request).deviceId());
    }
}
