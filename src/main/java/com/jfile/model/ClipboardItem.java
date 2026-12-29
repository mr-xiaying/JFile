package com.jfile.model;

import java.time.Instant;

/**
 * 一条跨端剪贴板记录。type=text 时 content 为文本；
 * type=image 时 fileId 指向已上传的图片文件条目，content 可为空。
 */
public record ClipboardItem(
        String id,
        String type,
        String content,
        String fileId,
        String sender,
        String ownerDeviceId,
        Instant createdAt,
        Instant expiresAt
) {
}
