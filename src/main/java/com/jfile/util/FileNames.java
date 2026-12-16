package com.jfile.util;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;

/**
 * 文件名清洗与 Content-Disposition 构造。
 * 原始文件名在 v2 里只是元数据，永不参与落盘路径拼接；
 * 这里的清洗是为了展示与下载时不出问题（Windows 保留名、控制字符、路径分隔符等）。
 */
public final class FileNames {

    private static final Set<String> WINDOWS_RESERVED = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

    /** 文件名 UTF-8 字节上限（常见文件系统为 255）。 */
    private static final int MAX_NAME_BYTES = 200;

    private FileNames() {
    }

    /**
     * 清洗用户提供的文件名：去掉路径部分、控制字符与 Windows 非法字符，
     * 处理保留名与尾部点/空格，过长则按字节截断（保留扩展名）。
     * 清洗后为空时返回 "unnamed"。
     */
    public static String sanitize(String raw) {
        if (raw == null) {
            return "unnamed";
        }
        // 只保留最后一段，杜绝 ../../ 之类的路径成分混进展示名
        String name = raw.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        StringBuilder sb = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == 0x7F || "<>:\"|?*".indexOf(c) >= 0) {
                sb.append('_');
            } else {
                sb.append(c);
            }
        }
        name = sb.toString().trim();
        // Windows 不允许以点或空格结尾
        while (name.endsWith(".") || name.endsWith(" ")) {
            name = name.substring(0, name.length() - 1);
        }
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            return "unnamed";
        }
        String base = name;
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
        }
        if (WINDOWS_RESERVED.contains(base.toUpperCase(Locale.ROOT))) {
            name = "_" + name;
        }
        return truncateUtf8(name, MAX_NAME_BYTES);
    }

    /** 取小写扩展名（不含点），无扩展名返回空串。 */
    public static String extension(String name) {
        if (name == null) {
            return "";
        }
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * 构造 RFC 5987 规范的 Content-Disposition：
     * 同时给出 ASCII 兜底名与 filename*=UTF-8'' 百分号编码名，中文名不乱码。
     */
    public static String contentDisposition(boolean inline, String fileName) {
        String disposition = inline ? "inline" : "attachment";
        String fallback = asciiFallback(fileName);
        String encoded = percentEncodeUtf8(fileName);
        return disposition + "; filename=\"" + fallback + "\"; filename*=UTF-8''" + encoded;
    }

    /** ASCII 兜底名：非 ASCII 与引号/反斜杠替换为下划线。 */
    static String asciiFallback(String fileName) {
        StringBuilder sb = new StringBuilder(fileName.length());
        for (int i = 0; i < fileName.length(); i++) {
            char c = fileName.charAt(i);
            if (c >= 0x20 && c < 0x7F && c != '"' && c != '\\') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        String result = sb.toString().trim();
        return result.isEmpty() ? "download" : result;
    }

    /** RFC 5987 attr-char 之外的字节全部百分号编码。 */
    static String percentEncodeUtf8(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(bytes.length);
        HexFormat hex = HexFormat.of().withUpperCase();
        for (byte b : bytes) {
            int v = b & 0xFF;
            if (isAttrChar(v)) {
                sb.append((char) v);
            } else {
                sb.append('%').append(hex.toHexDigits((byte) v));
            }
        }
        return sb.toString();
    }

    private static boolean isAttrChar(int v) {
        // RFC 5987: ALPHA / DIGIT / "!" / "#" / "$" / "&" / "+" / "-" / "." / "^" / "_" / "`" / "|" / "~"
        if ((v >= 'A' && v <= 'Z') || (v >= 'a' && v <= 'z') || (v >= '0' && v <= '9')) {
            return true;
        }
        return "!#$&+-.^_`|~".indexOf(v) >= 0;
    }

    private static String truncateUtf8(String name, int maxBytes) {
        if (name.getBytes(StandardCharsets.UTF_8).length <= maxBytes) {
            return name;
        }
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0 && name.length() - dot <= 16) {
            ext = name.substring(dot);
            name = name.substring(0, dot);
        }
        int budget = maxBytes - ext.getBytes(StandardCharsets.UTF_8).length;
        StringBuilder sb = new StringBuilder();
        int used = 0;
        for (int i = 0; i < name.length(); ) {
            int cp = name.codePointAt(i);
            int len = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
            if (used + len > budget) {
                break;
            }
            sb.appendCodePoint(cp);
            used += len;
            i += Character.charCount(cp);
        }
        String result = sb.toString().trim();
        if (result.isEmpty()) {
            result = "unnamed";
        }
        return result + ext;
    }
}
