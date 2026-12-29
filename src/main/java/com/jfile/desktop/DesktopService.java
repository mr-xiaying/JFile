package com.jfile.desktop;

import com.jfile.config.JFileProperties;
import com.jfile.db.Database;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.awt.GraphicsEnvironment;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;

/**
 * 桌面集成：记录实际绑定端口、系统托盘、启动后打开浏览器。
 * 无头环境（Linux 服务器/CI）全部静默跳过，桌面功能绝不拖垮服务。
 */
@Component
public class DesktopService {

    private static final Logger log = LoggerFactory.getLogger(DesktopService.class);

    private final JFileProperties properties;
    private final Database db;
    private final ShortcutService shortcutService;
    private final ConfigurableApplicationContext context;

    private volatile int actualPort = 8080;
    private TrayIcon trayIcon;

    public DesktopService(JFileProperties properties, Database db,
                          ShortcutService shortcutService,
                          ConfigurableApplicationContext context) {
        this.properties = properties;
        this.db = db;
        this.shortcutService = shortcutService;
        this.context = context;
    }

    /** 实际绑定端口（兼容 --server.port=0 动态端口），写入 jfile.port 给第二个实例指路。 */
    @EventListener
    public void onWebServerInitialized(WebServerInitializedEvent event) {
        actualPort = event.getWebServer().getPort();
        SingleInstance.writePortFile(db.dataDir(), actualPort);
    }

    @EventListener
    public void onReady(ApplicationReadyEvent event) {
        if (!properties.isDesktopEnabled()) {
            return;
        }
        installTrayQuietly();
        if (properties.isOpenBrowser()) {
            BrowserLauncher.openUrl(localUrl());
        }
    }

    @EventListener
    public void onClosed(ContextClosedEvent event) {
        removeTray();
        SingleInstance.deletePortFile(db.dataDir());
    }

    String localUrl() {
        return "http://localhost:" + actualPort;
    }

    private void installTrayQuietly() {
        try {
            if (GraphicsEnvironment.isHeadless() || !SystemTray.isSupported()) {
                log.info("当前环境不支持系统托盘，跳过");
                return;
            }
            PopupMenu menu = new PopupMenu();
            // AWT 托盘菜单默认宋体，与系统 UI 脱节；统一微软雅黑
            menu.setFont(new java.awt.Font("Microsoft YaHei UI", java.awt.Font.PLAIN, 13));
            menu.add(item("打开 JFile 网页", () -> BrowserLauncher.openUrl(localUrl())));
            menu.add(item("显示扫码连接", () -> BrowserLauncher.openUrl(localUrl() + "/?qr=1")));
            menu.add(item("打开数据目录", () -> BrowserLauncher.openDirectory(db.dataDir())));
            if (ShortcutService.isWindows()) {
                menu.add(item("创建桌面快捷方式", this::createShortcut));
            }
            menu.addSeparator();
            menu.add(item("退出 JFile", this::exitGracefully));

            trayIcon = new TrayIcon(IconResources.trayImage(), "JFile", menu);
            trayIcon.setImageAutoSize(true);
            trayIcon.addActionListener(e -> BrowserLauncher.openUrl(localUrl()));
            SystemTray.getSystemTray().add(trayIcon);
        } catch (Throwable e) {
            // 无头/缺 DISPLAY/托盘不可用都只降级，不报错退出
            log.warn("系统托盘不可用，已跳过: {}", e.toString());
            trayIcon = null;
        }
    }

    private MenuItem item(String label, Runnable action) {
        MenuItem menuItem = new MenuItem(label);
        menuItem.setFont(new java.awt.Font("Microsoft YaHei UI", java.awt.Font.PLAIN, 13));
        menuItem.addActionListener(e -> {
            try {
                action.run();
            } catch (Throwable ex) {
                log.warn("托盘菜单操作失败 [{}]: {}", label, ex.toString());
            }
        });
        return menuItem;
    }

    private void createShortcut() {
        new Thread(() -> {
            try {
                BrowserLauncher.showInfo(shortcutService.createDesktopShortcut(db.dataDir()));
            } catch (Exception e) {
                BrowserLauncher.showError(e.getMessage());
            }
        }, "jfile-shortcut").start();
    }

    /** 先移托盘图标、再关 Spring；非守护线程残留时兜底退出，不留 javaw 占端口和锁。 */
    private void exitGracefully() {
        removeTray();
        Thread closer = new Thread(() -> {
            try {
                context.close();
            } finally {
                System.exit(0);
            }
        }, "jfile-exit");
        closer.setDaemon(false);
        closer.start();
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(5000);
            } catch (InterruptedException ignored) {
            }
            System.exit(0);
        }, "jfile-exit-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    private synchronized void removeTray() {
        if (trayIcon != null) {
            try {
                SystemTray.getSystemTray().remove(trayIcon);
            } catch (Throwable ignored) {
            }
            trayIcon = null;
        }
    }
}
