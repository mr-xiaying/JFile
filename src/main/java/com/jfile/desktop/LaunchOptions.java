package com.jfile.desktop;

import com.jfile.config.AppHome;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * 启动前解析（Spring 起来之前就要用：日志路径、单实例探测、headless）。
 * 只认与桌面启动相关的几个参数，其余原样交给 Spring。
 */
public record LaunchOptions(int port, Path dataDir, boolean openBrowser, boolean desktopEnabled) {

    public static LaunchOptions parse(String[] args) {
        return parse(args, System.getenv());
    }

    static LaunchOptions parse(String[] args, Map<String, String> env) {
        Map<String, String> options = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--")) {
                continue;
            }
            int eq = arg.indexOf('=');
            if (eq > 2) {
                options.put(arg.substring(2, eq), arg.substring(eq + 1));
            } else if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                options.put(arg.substring(2), args[++i]);
            } else {
                options.put(arg.substring(2), "true");
            }
        }
        int port = parsePort(firstNonBlank(options.get("server.port"), env.get("SERVER_PORT")));
        String dataDirText = firstNonBlank(options.get("jfile.data-dir"), env.get("JFILE_DATA_DIR"));
        Path dataDir = AppHome.resolve(Path.of(dataDirText == null ? "jfile-data" : dataDirText));
        boolean openBrowser = parseBoolean(options.get("jfile.open-browser"), true);
        boolean desktopEnabled = parseBoolean(options.get("jfile.desktop-enabled"), true);
        return new LaunchOptions(port, dataDir, openBrowser, desktopEnabled);
    }

    public Path logFile() {
        return dataDir.resolve("logs").resolve("jfile.log");
    }

    public String localUrl() {
        return "http://localhost:" + port;
    }

    private static int parsePort(String text) {
        if (text == null || text.isBlank()) {
            return 8080;
        }
        try {
            int port = Integer.parseInt(text.trim());
            return port >= 0 && port <= 65535 ? port : 8080;
        } catch (NumberFormatException e) {
            return 8080;
        }
    }

    private static boolean parseBoolean(String text, boolean fallback) {
        return text == null || text.isBlank() ? fallback : Boolean.parseBoolean(text.trim());
    }

    private static String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }
}
