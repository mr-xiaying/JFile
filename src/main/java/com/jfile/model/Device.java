package com.jfile.model;

import java.time.Instant;

/**
 * 一台已配对设备。deviceId 是公开标识，认回设备靠保密令牌（数据库只存哈希）；
 * 权限默认全关，主机逐台授予，收回后立即生效且下次配对仍记住。
 */
public record Device(
        String id,
        String name,
        String userAgent,
        Instant createdAt,
        Instant lastSeenAt,
        boolean canDeleteAll,
        boolean canConfigure
) {
}
