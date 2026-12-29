package com.jfile.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.nio.file.Path;
import java.time.Duration;

/**
 * JFile 全部可调配置，前缀 {@code jfile}。
 * 支持启动参数覆盖，例如 {@code --jfile.pin=123456}、{@code --jfile.auth-enabled=false}。
 */
@ConfigurationProperties(prefix = "jfile")
public class JFileProperties {

    /** 数据目录：jfile.db、tmp/ 和默认 blobs/ 在它下面。默认程序旁 ./jfile-data（相对 JAR 所在目录），不进用户主目录。 */
    private Path dataDir = Path.of("jfile-data");

    /**
     * 文件存放位置（blobs 目录）的初始值；留空用 dataDir/blobs。
     * 设置面板迁移后以 settings 表里持久化的路径为准，这里只决定第一次启动。
     */
    private Path storageDir;

    /** 是否启用 PIN 配对鉴权。关闭后局域网内任何设备可直接访问，仅建议可信网络使用。 */
    private boolean authEnabled = true;

    /** 固定配对 PIN（6 位数字）。留空则每次启动随机生成并打印到控制台。 */
    private String pin = "";

    /** 配对会话有效期。 */
    private Duration sessionTtl = Duration.ofDays(30);

    /** 单文件大小上限。 */
    private DataSize maxFileSize = DataSize.ofGigabytes(2);

    /** 全部文件物理占用总配额（按去重后的 blob 计算）。 */
    private DataSize totalQuota = DataSize.ofGigabytes(10);

    /** 文件与剪贴板条目的默认存活时间。 */
    private Duration defaultTtl = Duration.ofDays(7);

    /** 定时清理间隔。 */
    private Duration cleanupInterval = Duration.ofHours(1);

    /** tmp/ 下孤儿 .part 文件的最大保留时间，超过即视为残留并清理。 */
    private Duration tempFileMaxAge = Duration.ofHours(6);

    /** 启动成功后自动用默认浏览器打开本机页面；开机自启/服务器部署可关。 */
    private boolean openBrowser = true;

    /** 桌面集成总开关：系统托盘、自动打开浏览器。无头环境自动跳过。 */
    private boolean desktopEnabled = true;

    public boolean isOpenBrowser() {
        return openBrowser;
    }

    public void setOpenBrowser(boolean openBrowser) {
        this.openBrowser = openBrowser;
    }

    public boolean isDesktopEnabled() {
        return desktopEnabled;
    }

    public void setDesktopEnabled(boolean desktopEnabled) {
        this.desktopEnabled = desktopEnabled;
    }

    public Path getDataDir() {
        return dataDir;
    }

    public void setDataDir(Path dataDir) {
        this.dataDir = dataDir;
    }

    public Path getStorageDir() {
        return storageDir;
    }

    public void setStorageDir(Path storageDir) {
        this.storageDir = storageDir;
    }

    public boolean isAuthEnabled() {
        return authEnabled;
    }

    public void setAuthEnabled(boolean authEnabled) {
        this.authEnabled = authEnabled;
    }

    public String getPin() {
        return pin;
    }

    public void setPin(String pin) {
        this.pin = pin;
    }

    public Duration getSessionTtl() {
        return sessionTtl;
    }

    public void setSessionTtl(Duration sessionTtl) {
        this.sessionTtl = sessionTtl;
    }

    public DataSize getMaxFileSize() {
        return maxFileSize;
    }

    public void setMaxFileSize(DataSize maxFileSize) {
        this.maxFileSize = maxFileSize;
    }

    public DataSize getTotalQuota() {
        return totalQuota;
    }

    public void setTotalQuota(DataSize totalQuota) {
        this.totalQuota = totalQuota;
    }

    public Duration getDefaultTtl() {
        return defaultTtl;
    }

    public void setDefaultTtl(Duration defaultTtl) {
        this.defaultTtl = defaultTtl;
    }

    public Duration getCleanupInterval() {
        return cleanupInterval;
    }

    public void setCleanupInterval(Duration cleanupInterval) {
        this.cleanupInterval = cleanupInterval;
    }

    public Duration getTempFileMaxAge() {
        return tempFileMaxAge;
    }

    public void setTempFileMaxAge(Duration tempFileMaxAge) {
        this.tempFileMaxAge = tempFileMaxAge;
    }
}
