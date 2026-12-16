package com.jfile.controller;

import com.jfile.security.AuthService;
import com.jfile.service.FileService;
import com.jfile.service.RuntimeConfig;
import com.jfile.util.ApiException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理配置接口。AuthInterceptor 已严格限制仅 localhost 可访问，
 * 局域网设备即使配对成功也调不了这里。
 * 修改会持久化到 settings 表，重启后仍生效；数据目录与 PIN 只能启动参数改。
 */
@RestController
@RequestMapping("/api/v2/admin")
public class AdminController {

    private final RuntimeConfig runtimeConfig;
    private final FileService fileService;
    private final AuthService authService;

    public AdminController(RuntimeConfig runtimeConfig, FileService fileService, AuthService authService) {
        this.runtimeConfig = runtimeConfig;
        this.fileService = fileService;
        this.authService = authService;
    }

    public record ConfigResponse(boolean authEnabled, long maxFileSizeBytes, long totalQuotaBytes,
                                 long defaultTtlSeconds, long usedBytes, long fileCount) {
    }

    /** 全部字段可选，只更新传了的；defaultTtlSeconds=0 表示新文件永不过期。 */
    public record UpdateConfigRequest(Long maxFileSizeBytes, Long totalQuotaBytes, Long defaultTtlSeconds) {
    }

    @GetMapping("/config")
    public ConfigResponse getConfig() {
        return current();
    }

    @PutMapping("/config")
    public ConfigResponse updateConfig(@RequestBody UpdateConfigRequest body) {
        if (body == null) {
            throw ApiException.badRequest("缺少配置内容");
        }
        if (body.maxFileSizeBytes() != null && body.maxFileSizeBytes() <= 0) {
            throw ApiException.badRequest("单文件上限必须为正数");
        }
        if (body.totalQuotaBytes() != null && body.totalQuotaBytes() <= 0) {
            throw ApiException.badRequest("总配额必须为正数");
        }
        if (body.defaultTtlSeconds() != null && body.defaultTtlSeconds() < 0) {
            throw ApiException.badRequest("默认存活时间不能为负数");
        }
        runtimeConfig.update(body.maxFileSizeBytes(), body.totalQuotaBytes(), body.defaultTtlSeconds());
        return current();
    }

    private ConfigResponse current() {
        return new ConfigResponse(
                authService.isAuthEnabled(),
                runtimeConfig.maxFileSizeBytes(),
                runtimeConfig.totalQuotaBytes(),
                runtimeConfig.defaultTtl().toSeconds(),
                fileService.usedBytes(),
                fileService.count());
    }
}
