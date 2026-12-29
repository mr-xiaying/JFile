package com.jfile.config;

import com.jfile.db.Database;
import com.jfile.security.AuthService;
import com.jfile.service.StorageService;
import com.jfile.service.FileService;
import com.jfile.service.SystemInfoService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动横幅：在主机控制台打印局域网访问地址与配对 PIN，
 * 这是零配置体验的入口——手机扫码/输地址，再输 PIN 即可配对。
 * PIN 只出现在这里，绝不通过任何接口暴露。
 */
@Component
public class StartupRunner implements ApplicationRunner {

    private final AuthService authService;
    private final SystemInfoService systemInfo;
    private final FileService fileService;
    private final Database db;
    private final StorageService storage;

    public StartupRunner(AuthService authService, SystemInfoService systemInfo, FileService fileService,
                         Database db, StorageService storage) {
        this.authService = authService;
        this.systemInfo = systemInfo;
        this.fileService = fileService;
        this.db = db;
        this.storage = storage;
    }

    @Override
    public void run(ApplicationArguments args) {
        StringBuilder banner = new StringBuilder();
        banner.append("\n============================================================\n");
        banner.append("  JFile v2 已启动\n");
        banner.append("  本机访问: http://localhost:").append(systemInfo.serverPort()).append("/\n");
        for (SystemInfoService.LanAddress address : systemInfo.lanAddresses()) {
            banner.append("  局域网访问: ").append(address.url())
                    .append("  (").append(address.interfaceName()).append(")\n");
        }
        if (authService.isAuthEnabled()) {
            banner.append("  配对 PIN: ").append(authService.currentPin())
                    .append("   （新设备首次访问时输入）\n");
        } else {
            banner.append("  鉴权已关闭（--jfile.auth-enabled=false），局域网内可直接访问\n");
        }
        banner.append("  数据目录: ").append(db.dataDir()).append("\n");
        banner.append("  文件存放: ").append(storage.blobsDir()).append("\n");
        banner.append("============================================================\n");
        System.out.println(banner);

        // 启动时清一遍过期与孤儿文件，放后台线程不拖慢启动
        Thread cleanupThread = new Thread(fileService::cleanup, "jfile-startup-cleanup");
        cleanupThread.setDaemon(true);
        cleanupThread.start();
    }
}
