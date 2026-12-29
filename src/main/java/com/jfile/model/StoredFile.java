package com.jfile.model;

import java.time.Instant;

/**
 * 一个文件条目（元数据）。物理内容按 sha256 存在 blobs/ 下，
 * 多个条目可共享同一份物理内容（引用计数在 blobs 表维护）。
 * expiresAt 为 null 表示永不过期。
 */
public record StoredFile(
        String id,
        String name,
        String sha256,
        long size,
        String contentType,
        String uploader,
        String ownerDeviceId,
        Instant createdAt,
        Instant expiresAt
) {
    public boolean isExpired(Instant now) {
        return expiresAt != null && !expiresAt.isAfter(now);
    }
}
