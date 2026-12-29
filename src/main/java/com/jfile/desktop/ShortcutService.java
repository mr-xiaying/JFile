package com.jfile.desktop;

import com.jfile.config.AppHome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

/**
 * Windows 桌面快捷方式：释放内嵌 .ico 到程序旁，
 * 用 PowerShell + WScript.Shell 建 JFile.lnk（目标 javaw -jar，工作目录程序目录）。
 * 路径含空格/中文靠单引号转义兜住；桌面目录让 PowerShell 解析（兼容 OneDrive 重定向）。
 */
@Service
public class ShortcutService {

    private static final Logger log = LoggerFactory.getLogger(ShortcutService.class);

    public static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /** @return 成功提示文案；失败抛 IllegalStateException 带可读原因 */
    public String createDesktopShortcut(Path dataDir) throws IOException, InterruptedException {
        if (!isWindows()) {
            throw new IllegalStateException("桌面快捷方式仅支持 Windows");
        }
        Path jar = AppHome.jarFile().orElseThrow(() ->
                new IllegalStateException("当前不是以 JAR 方式运行，无法创建快捷方式"));
        Path javaw = findJavaw().orElseThrow(() ->
                new IllegalStateException("找不到 javaw.exe，请确认已安装 Java 17 并设置 JAVA_HOME"));
        Path icon = extractIcon(dataDir);
        String script = powerShellScript(javaw, jar, AppHome.dir(), icon);
        Process process = new ProcessBuilder(
                "powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", script)
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
        int exit = process.waitFor();
        if (exit != 0) {
            log.warn("创建桌面快捷方式失败: {}", output);
            throw new IllegalStateException("创建快捷方式失败，请查看日志");
        }
        return "桌面快捷方式已创建：JFile";
    }

    private Path extractIcon(Path dataDir) throws IOException {
        byte[] ico = IconResources.icoBytes();
        // 图标文件名带内容哈希：换图标即换路径，绕开 Windows 按路径缓存的旧图标
        String name = "jfile-" + contentHash(ico) + ".ico";
        Path besideProgram = AppHome.dir().resolve(name);
        try {
            Files.write(besideProgram, ico);
            return besideProgram;
        } catch (IOException e) {
            Files.createDirectories(dataDir);
            Path fallback = dataDir.resolve(name);
            Files.write(fallback, ico);
            return fallback;
        }
    }

    static String contentHash(byte[] bytes) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            return "icon";
        }
    }

    static Optional<Path> findJavaw() {
        Path fromJavaHome = Path.of(System.getProperty("java.home"), "bin", "javaw.exe");
        if (Files.isRegularFile(fromJavaHome)) {
            return Optional.of(fromJavaHome);
        }
        String javaHome = System.getenv("JAVA_HOME");
        if (javaHome != null && !javaHome.isBlank()) {
            Path candidate = Path.of(javaHome, "bin", "javaw.exe");
            if (Files.isRegularFile(candidate)) {
                return Optional.of(candidate);
            }
        }
        String path = System.getenv("PATH");
        if (path != null) {
            for (String entry : path.split(";")) {
                if (!entry.isBlank()) {
                    Path candidate = Path.of(entry.trim(), "javaw.exe");
                    if (Files.isRegularFile(candidate)) {
                        return Optional.of(candidate);
                    }
                }
            }
        }
        return Optional.empty();
    }

    static String powerShellScript(Path javaw, Path jar, Path workDir, Path icon) {
        return "$desktop = [Environment]::GetFolderPath('Desktop');"
                + "$shell = New-Object -ComObject WScript.Shell;"
                + "$link = $shell.CreateShortcut((Join-Path $desktop 'JFile.lnk'));"
                + "$link.TargetPath = " + psQuote(javaw.toString()) + ";"
                + "$link.Arguments = '-jar " + psDoubleQuoted(jar.toString()) + "';"
                + "$link.WorkingDirectory = " + psQuote(workDir.toString()) + ";"
                + "$link.IconLocation = " + psQuote(icon.toString()) + ";"
                + "$link.Description = 'JFile';"
                + "$link.Save()";
    }

    /** PowerShell 单引号字符串：内部单引号翻倍转义，空格/中文原样保留。 */
    static String psQuote(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    /** 给 -jar 参数用的双引号包裹（路径含空格时必需），内部双引号转义。 */
    static String psDoubleQuoted(String value) {
        return "\"" + value.replace("\"", "`\"") + "\"";
    }
}
