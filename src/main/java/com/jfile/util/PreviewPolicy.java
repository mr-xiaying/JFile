package com.jfile.util;

import java.util.Map;
import java.util.Set;

/**
 * 在线预览白名单：只有图片 / 音视频 / PDF / 纯文本允许 inline，
 * 且 Content-Type 由服务端按扩展名映射，绝不信任客户端上报的类型。
 * HTML、SVG 等可执行脚本的类型一律强制 attachment 下载，杜绝存储型 XSS。
 */
public final class PreviewPolicy {

    private static final Map<String, String> INLINE_TYPES = Map.ofEntries(
            // 图片（不含 svg：SVG 可内嵌脚本）
            Map.entry("png", "image/png"),
            Map.entry("jpg", "image/jpeg"),
            Map.entry("jpeg", "image/jpeg"),
            Map.entry("gif", "image/gif"),
            Map.entry("webp", "image/webp"),
            Map.entry("bmp", "image/bmp"),
            Map.entry("ico", "image/x-icon"),
            Map.entry("avif", "image/avif"),
            // 音频
            Map.entry("mp3", "audio/mpeg"),
            Map.entry("wav", "audio/wav"),
            Map.entry("ogg", "audio/ogg"),
            Map.entry("m4a", "audio/mp4"),
            Map.entry("flac", "audio/flac"),
            // 视频
            Map.entry("mp4", "video/mp4"),
            Map.entry("webm", "video/webm"),
            Map.entry("mov", "video/quicktime"),
            Map.entry("m4v", "video/x-m4v"),
            // 文档与纯文本
            Map.entry("pdf", "application/pdf"),
            Map.entry("txt", "text/plain; charset=utf-8"),
            Map.entry("md", "text/plain; charset=utf-8"),
            Map.entry("log", "text/plain; charset=utf-8"),
            Map.entry("csv", "text/plain; charset=utf-8"),
            Map.entry("json", "text/plain; charset=utf-8")
    );

    /** 明确禁止 inline 的扩展名（即使将来白名单调整也不要放行）。 */
    private static final Set<String> NEVER_INLINE = Set.of(
            "html", "htm", "xhtml", "shtml", "svg", "xml", "js", "mjs", "jsp", "php", "asp", "aspx");

    private PreviewPolicy() {
    }

    /** 该文件名是否允许 inline 预览。 */
    public static boolean canInline(String fileName) {
        String ext = FileNames.extension(fileName);
        return !NEVER_INLINE.contains(ext) && INLINE_TYPES.containsKey(ext);
    }

    /**
     * 服务端认定的 Content-Type：白名单内按映射返回；
     * 其余一律 application/octet-stream，不按客户端类型或系统猜测放行。
     */
    public static String contentTypeFor(String fileName) {
        return INLINE_TYPES.getOrDefault(FileNames.extension(fileName), "application/octet-stream");
    }
}
