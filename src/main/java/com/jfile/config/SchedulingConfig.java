package com.jfile.config;

import com.jfile.service.EventService;
import com.jfile.service.FileService;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import java.time.Duration;

/**
 * 定时任务注册：过期清理（间隔可配）与 SSE 心跳。
 * 用 SchedulingConfigurer 而非 @Scheduled 注解，是为了让清理间隔
 * 直接读取 jfile.cleanup-interval 的 Duration 配置。
 */
@Configuration
public class SchedulingConfig implements SchedulingConfigurer {

    private final JFileProperties properties;
    private final FileService fileService;
    private final EventService eventService;

    public SchedulingConfig(JFileProperties properties, FileService fileService, EventService eventService) {
        this.properties = properties;
        this.fileService = fileService;
        this.eventService = eventService;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        Duration interval = properties.getCleanupInterval();
        if (interval == null || interval.isZero() || interval.isNegative()) {
            interval = Duration.ofHours(1);
        }
        registrar.addFixedDelayTask(fileService::cleanup, interval);
        registrar.addFixedRateTask(eventService::heartbeat, Duration.ofSeconds(25));
    }
}
