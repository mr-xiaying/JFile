package com.jfile;

import com.jfile.config.JFileProperties;
import com.jfile.desktop.BrowserLauncher;
import com.jfile.desktop.LaunchOptions;
import com.jfile.desktop.SingleInstance;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Optional;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(JFileProperties.class)
public class JFileApplication {

    /** 进程生命周期内持有的数据目录锁，退出时释放。 */
    private static SingleInstance.InstanceLock instanceLock;

    public static void main(String[] args) {
        LaunchOptions options = LaunchOptions.parse(args);
        prepareLogFile(options);

        // 单实例：JFile 已在运行就打开浏览器；端口被别的程序占用就明确提示
        if (options.port() > 0) {
            SingleInstance.PortState state = SingleInstance.probe(options.port());
            if (state == SingleInstance.PortState.JFILE) {
                BrowserLauncher.openUrl(options.localUrl());
                return;
            }
            if (state == SingleInstance.PortState.OTHER) {
                fail(options, "端口 " + options.port() + " 已被其他程序占用，JFile 无法启动。\n"
                        + "可换个端口启动，例如 --server.port=9000");
                return;
            }
        }
        try {
            Optional<SingleInstance.InstanceLock> lock = SingleInstance.tryAcquire(options.dataDir());
            if (lock.isEmpty()) {
                openExistingInstance(options);
                return;
            }
            instanceLock = lock.get();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                SingleInstance.deletePortFile(options.dataDir());
                instanceLock.close();
            }, "jfile-lock-release"));
        } catch (IOException e) {
            fail(options, "数据目录不可写：" + options.dataDir());
            return;
        }

        try {
            // Spring Boot 默认 headless=true 会让托盘/弹窗直接抛异常；
            // 桌面模式显式关掉，无头环境由 DesktopService 捕获降级
            new SpringApplicationBuilder(JFileApplication.class)
                    .headless(!options.desktopEnabled())
                    .run(args);
        } catch (Throwable e) {
            // 启动竞态：另一个实例刚抢先绑了端口
            if (options.port() > 0
                    && SingleInstance.probe(options.port()) == SingleInstance.PortState.JFILE) {
                BrowserLauncher.openUrl(options.localUrl());
                return;
            }
            fail(options, "JFile 启动失败，详情见日志：\n" + options.logFile());
        }
    }

    /**
     * 日志绝对路径必须在 Spring 初始化 Logback 之前注入，
     * 否则相对路径按工作目录解析（可能落到 C 盘），
     * 未定义变量还会生成 *_IS_UNDEFINED 目录。
     */
    private static void prepareLogFile(LaunchOptions options) {
        try {
            Files.createDirectories(options.dataDir().resolve("logs"));
        } catch (IOException ignored) {
            // 目录建不了时后面的锁/数据库会给出明确错误
        }
        if (System.getProperty("logging.file.name") == null) {
            System.setProperty("logging.file.name", options.logFile().toString());
        }
    }

    private static void openExistingInstance(LaunchOptions options) {
        Optional<Integer> port = SingleInstance.readPortFile(options.dataDir());
        if (port.isPresent()
                && SingleInstance.probe(port.get()) == SingleInstance.PortState.JFILE) {
            BrowserLauncher.openUrl("http://localhost:" + port.get());
        } else {
            BrowserLauncher.showError("JFile 已在运行（数据目录被占用）：\n" + options.dataDir());
        }
    }

    private static void fail(LaunchOptions options, String message) {
        System.err.println("[JFile] " + message);
        if (options.desktopEnabled()) {
            BrowserLauncher.showError(message);
        }
        System.exit(1);
    }
}
