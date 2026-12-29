package com.jfile.desktop;

import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.net.URI;
import java.nio.file.Path;
import java.util.Locale;

/** 打开默认浏览器 / 文件夹；无头或不支持时优雅降级，绝不让桌面功能拖垮服务。 */
public final class BrowserLauncher {

    private BrowserLauncher() {
    }

    public static boolean openUrl(String url) {
        try {
            if (!GraphicsEnvironment.isHeadless() && Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                return true;
            }
        } catch (Throwable ignored) {
            // 落到命令行兜底
        }
        return runFallback(url);
    }

    public static boolean openDirectory(Path dir) {
        try {
            if (!GraphicsEnvironment.isHeadless() && Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(dir.toFile());
                return true;
            }
        } catch (Throwable ignored) {
        }
        return runFallback(dir.toString());
    }

    private static boolean runFallback(String target) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String[] command = os.contains("win")
                ? new String[]{"rundll32", "url.dll,FileProtocolHandler", target}
                : os.contains("mac")
                ? new String[]{"open", target}
                : new String[]{"xdg-open", target};
        try {
            new ProcessBuilder(command).start();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** javaw 无控制台时给用户看的错误弹窗；无头环境静默跳过。 */
    public static void showError(String message) {
        try {
            if (!GraphicsEnvironment.isHeadless()) {
                javax.swing.JOptionPane.showMessageDialog(
                        null, message, "JFile", javax.swing.JOptionPane.ERROR_MESSAGE);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void showInfo(String message) {
        try {
            if (!GraphicsEnvironment.isHeadless()) {
                javax.swing.JOptionPane.showMessageDialog(
                        null, message, "JFile", javax.swing.JOptionPane.INFORMATION_MESSAGE);
            }
        } catch (Throwable ignored) {
        }
    }
}
