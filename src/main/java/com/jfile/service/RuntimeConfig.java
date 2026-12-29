package com.jfile.service;

import com.jfile.config.JFileProperties;
import com.jfile.repository.SettingsRepository;
import com.jfile.util.ApiException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 运行时可调配置：启动时取 application.properties 的值，
 * 设置面板修改后写入 settings 表持久化，重启后仍生效。
 * 单文件上限与总配额为 0 表示不限。
 */
@Service
public class RuntimeConfig {

    private static final String KEY_MAX_FILE_SIZE = "max_file_size_bytes";
    private static final String KEY_TOTAL_QUOTA = "total_quota_bytes";
    private static final String KEY_DEFAULT_TTL = "default_ttl_seconds";

    private final SettingsRepository settings;
    private final AtomicLong maxFileSizeBytes;
    private final AtomicLong totalQuotaBytes;
    private final AtomicReference<Duration> defaultTtl;

    public RuntimeConfig(JFileProperties properties, SettingsRepository settings) {
        this.settings = settings;
        this.maxFileSizeBytes = new AtomicLong(
                readLong(KEY_MAX_FILE_SIZE, properties.getMaxFileSize().toBytes()));
        this.totalQuotaBytes = new AtomicLong(
                readLong(KEY_TOTAL_QUOTA, properties.getTotalQuota().toBytes()));
        long ttlSeconds = readLong(KEY_DEFAULT_TTL, properties.getDefaultTtl().toSeconds());
        this.defaultTtl = new AtomicReference<>(Duration.ofSeconds(ttlSeconds));
    }

    private long readLong(String key, long fallback) {
        try {
            return settings.get(key).map(Long::parseLong).orElse(fallback);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public long maxFileSizeBytes() {
        return maxFileSizeBytes.get();
    }

    public long totalQuotaBytes() {
        return totalQuotaBytes.get();
    }

    public Duration defaultTtl() {
        return defaultTtl.get();
    }

    /**
     * 更新配置并校验组合合法性：不能为负；两者都有限时单文件上限不能超过总配额。
     * 调小总配额到已用空间以下允许（只拦新上传，不删旧文件）。
     */
    public void update(Long maxFileSizeBytes, Long totalQuotaBytes, Long defaultTtlSeconds) {
        long newMax = maxFileSizeBytes != null ? maxFileSizeBytes : this.maxFileSizeBytes.get();
        long newQuota = totalQuotaBytes != null ? totalQuotaBytes : this.totalQuotaBytes.get();
        if (newMax < 0 || newQuota < 0) {
            throw ApiException.badRequest("容量上限不能为负数，填 0 表示不限");
        }
        if (newMax > 0 && newQuota > 0 && newMax > newQuota) {
            throw ApiException.badRequest("单文件上限不能超过总存储空间，请先调大总空间或调小单文件上限");
        }
        if (defaultTtlSeconds != null && defaultTtlSeconds < 0) {
            throw ApiException.badRequest("默认存活时间不能为负数");
        }
        if (maxFileSizeBytes != null) {
            this.maxFileSizeBytes.set(maxFileSizeBytes);
            settings.put(KEY_MAX_FILE_SIZE, String.valueOf(maxFileSizeBytes));
        }
        if (totalQuotaBytes != null) {
            this.totalQuotaBytes.set(totalQuotaBytes);
            settings.put(KEY_TOTAL_QUOTA, String.valueOf(totalQuotaBytes));
        }
        if (defaultTtlSeconds != null) {
            this.defaultTtl.set(Duration.ofSeconds(defaultTtlSeconds));
            settings.put(KEY_DEFAULT_TTL, String.valueOf(defaultTtlSeconds));
        }
    }
}
