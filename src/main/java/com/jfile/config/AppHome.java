package com.jfile.config;

import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;

/**
 * 程序所在目录（等价于 Spring Boot 的 ApplicationHome 语义，但不引入额外依赖）：
 * 相对路径一律按 JAR 所在目录解析，而不是当前工作目录 user.dir。
 * 这样从任何启动目录（桌面快捷方式、别的盘符的终端）启动，
 * 默认 ./jfile-data 都落在程序旁边，不会因为启动目录不同建到 C 盘去。
 */
public final class AppHome {

    private static volatile Path cached;

    private AppHome() {
    }

    /** 程序所在目录：JAR 运行时是 JAR 的父目录；IDE 里跑 classes 时回退到工作目录。 */
    public static Path dir() {
        Path result = cached;
        if (result == null) {
            result = detect();
            cached = result;
        }
        return result;
    }

    /** 以 JAR 运行时返回 JAR 文件本身；IDE/classes 运行时为空。 */
    public static java.util.Optional<Path> jarFile() {
        try {
            CodeSource codeSource = AppHome.class.getProtectionDomain().getCodeSource();
            if (codeSource != null && codeSource.getLocation() != null) {
                Path source = sourcePath(codeSource.getLocation());
                if (Files.isRegularFile(source)) {
                    return java.util.Optional.of(source.toAbsolutePath().normalize());
                }
            }
        } catch (Exception ignored) {
        }
        return java.util.Optional.empty();
    }

    /** 绝对路径原样规范化；相对路径按程序所在目录解析。 */
    public static Path resolve(Path path) {
        return resolve(path, dir());
    }

    static Path resolve(Path path, Path appHome) {
        if (path == null) {
            return null;
        }
        Path resolved = path.isAbsolute() ? path : appHome.resolve(path);
        return resolved.normalize();
    }

    private static Path detect() {
        try {
            CodeSource codeSource = AppHome.class.getProtectionDomain().getCodeSource();
            URL location = codeSource == null ? null : codeSource.getLocation();
            if (location != null) {
                Path source = sourcePath(location);
                if (Files.isRegularFile(source)) {
                    // java -jar 运行：source 是 JAR 文件本身
                    Path parent = source.getParent();
                    if (parent != null) {
                        return parent.toAbsolutePath().normalize();
                    }
                }
                // IDE / mvn spring-boot:run：source 是 target/classes，
                // 程序目录取项目根（target 的上级），数据落在项目旁而不是 target 里
                Path parent = source.getParent();
                if (parent != null && "classes".equals(String.valueOf(source.getFileName()))
                        && "target".equals(String.valueOf(parent.getFileName()))
                        && parent.getParent() != null) {
                    return parent.getParent().toAbsolutePath().normalize();
                }
            }
        } catch (URISyntaxException | RuntimeException ignored) {
            // 探测失败走下面的回退
        }
        return Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
    }

    /**
     * 代码源位置转本地路径。Spring Boot fat JAR 里是
     * jar:file:/path/JFile.jar!/BOOT-INF/classes!/ 这种嵌套地址，
     * 要先剥出内层 JAR 文件路径；普通 file: 地址直接转。
     */
    static Path sourcePath(URL location) throws URISyntaxException {
        String text = location.toString();
        if (text.startsWith("jar:")) {
            String inner = text.substring("jar:".length());
            int bang = inner.indexOf('!');
            if (bang >= 0) {
                inner = inner.substring(0, bang);
            }
            return Path.of(java.net.URI.create(inner));
        }
        return Path.of(location.toURI());
    }
}
