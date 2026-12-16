package com.jfile.service;

import com.jfile.config.JFileProperties;
import com.jfile.repository.SettingsRepository;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 运行时可调配置：启动时取 application.properties 的值，
 * 管理员接口修改后写入 settings 表持久化，重启后仍生效。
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

    public void update(Long maxFileSizeBytes, Long totalQuotaBytes, Long defaultTtlSeconds) {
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
