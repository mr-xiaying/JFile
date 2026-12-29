package com.jfile.controller;

import com.jfile.db.Database;
import com.jfile.model.Device;
import com.jfile.security.AuthService;
import com.jfile.service.EventService;
import com.jfile.service.FileService;
import com.jfile.service.RuntimeConfig;
import com.jfile.service.StorageService;
import com.jfile.util.ApiException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 设置与设备管理接口。权限由 AuthInterceptor 把关：
 * config / storage-dir 需主机或 can_configure；devices 永远仅主机。
 * 修改持久化到 settings / devices 表，重启后仍生效。
 */
@RestController
@RequestMapping("/api/v2/admin")
public class AdminController {

    private final RuntimeConfig runtimeConfig;
    private final FileService fileService;
    private final AuthService authService;
    private final StorageService storage;
    private final Database db;
    private final EventService events;

    public AdminController(RuntimeConfig runtimeConfig, FileService fileService,
                           AuthService authService, StorageService storage,
                           Database db, EventService events) {
        this.runtimeConfig = runtimeConfig;
        this.fileService = fileService;
        this.authService = authService;
        this.storage = storage;
        this.db = db;
        this.events = events;
    }

    public record ConfigResponse(boolean authEnabled, long maxFileSizeBytes, long totalQuotaBytes,
                                 long defaultTtlSeconds, long usedBytes, long fileCount,
                                 String dataDir, String storageDir, String defaultStorageDir,
                                 long storageUsableBytes) {
    }

    /**
     * 全部字段可选，只更新传了的；maxFileSizeBytes / totalQuotaBytes 为 0 表示不限，
     * defaultTtlSeconds=0 表示新文件永不过期。
     */
    public record UpdateConfigRequest(Long maxFileSizeBytes, Long totalQuotaBytes, Long defaultTtlSeconds) {
    }

    public record StorageDirRequest(String path) {
    }

    public record StorageMigrationResponse(String previousDir, String currentDir,
                                           long copiedFiles, long copiedBytes, long skippedFiles,
                                           ConfigResponse config) {
    }

    public record DeviceDto(String id, String name, String userAgent,
                            String createdAt, String lastSeenAt,
                            boolean canDeleteAll, boolean canConfigure) {
        static DeviceDto from(Device device) {
            return new DeviceDto(device.id(), device.name(), device.userAgent(),
                    device.createdAt().toString(), device.lastSeenAt().toString(),
                    device.canDeleteAll(), device.canConfigure());
        }
    }

    public record UpdateDeviceRequest(Boolean canDeleteAll, Boolean canConfigure, String name) {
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
        runtimeConfig.update(body.maxFileSizeBytes(), body.totalQuotaBytes(), body.defaultTtlSeconds());
        events.publish("settings.changed", Map.of());
        return current();
    }

    /** 迁移文件存放位置（blobs 目录）；旧目录保留作备份，失败不切换。 */
    @PostMapping("/storage-dir")
    public StorageMigrationResponse migrateStorage(@RequestBody StorageDirRequest body) {
        if (body == null) {
            throw ApiException.badRequest("缺少新的文件存放位置");
        }
        StorageService.MigrationResult result = storage.migrateTo(body.path());
        events.publish("storage.changed", Map.of("storageDir", result.currentDir()));
        events.publish("settings.changed", Map.of());
        return new StorageMigrationResponse(result.previousDir(), result.currentDir(),
                result.copiedFiles(), result.copiedBytes(), result.skippedFiles(), current());
    }

    @GetMapping("/devices")
    public List<DeviceDto> listDevices() {
        return authService.listDevices().stream().map(DeviceDto::from).toList();
    }

    /** 授予 / 收回权限或改名；权限变更对该设备下一个请求立即生效。 */
    @PatchMapping("/devices/{id}")
    public DeviceDto updateDevice(@PathVariable String id, @RequestBody UpdateDeviceRequest body) {
        if (body == null) {
            throw ApiException.badRequest("缺少要修改的内容");
        }
        Device device = authService.listDevices().stream()
                .filter(d -> d.id().equals(id))
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("设备不存在"));
        if (body.name() != null && !body.name().isBlank()) {
            device = authService.renameDevice(id, body.name());
        }
        if (body.canDeleteAll() != null || body.canConfigure() != null) {
            device = authService.updateDevicePermissions(id,
                    body.canDeleteAll() != null ? body.canDeleteAll() : device.canDeleteAll(),
                    body.canConfigure() != null ? body.canConfigure() : device.canConfigure());
        }
        return DeviceDto.from(device);
    }

    /** 踢下线：会话失效，设备与权限保留。 */
    @PostMapping("/devices/{id}/kick")
    public Map<String, Boolean> kickDevice(@PathVariable String id) {
        authService.kickDevice(id);
        return Map.of("kicked", true);
    }

    /** 忘记设备：设备记录与权限一并删除。 */
    @DeleteMapping("/devices/{id}")
    public Map<String, Boolean> forgetDevice(@PathVariable String id) {
        authService.forgetDevice(id);
        return Map.of("forgotten", true);
    }

    private ConfigResponse current() {
        return new ConfigResponse(
                authService.isAuthEnabled(),
                runtimeConfig.maxFileSizeBytes(),
                runtimeConfig.totalQuotaBytes(),
                runtimeConfig.defaultTtl().toSeconds(),
                fileService.usedBytes(),
                fileService.count(),
                db.dataDir().toString(),
                storage.blobsDir().toString(),
                storage.defaultBlobsDir().toString(),
                storage.usableSpaceBytes());
    }
}
