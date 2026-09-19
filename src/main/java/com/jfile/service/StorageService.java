package com.jfile.service;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;



@Service
public class StorageService {

    // 默认存储路径：先指向当前用户的主目录下的 jfile_storage 文件夹，保证跨系统兼容
    private Path storageLocation = Paths.get(System.getProperty("user.home"), "jfile_storage");

    public StorageService() {
        // 服务启动时，尝试确保默认目录在物理磁盘上是存在的
        try {
            ensureDirectoryExists(this.storageLocation);
        } catch (IOException e) {
            System.err.println("初始化默认存储目录失败: " + e.getMessage());
        }
    }

    /**
     * 读取当前生效的存储路径绝对路径字符串
     */
    public synchronized String getStoragePath() {
        return this.storageLocation.toAbsolutePath().toString();
    }

    /**
     * 动态更新存储路径，并执行严谨的物理防御检查
     */
    public synchronized void updateStoragePath(String newPathStr) throws IOException {
        if (newPathStr == null || newPathStr.trim().isEmpty()) {
            throw new IllegalArgumentException("路径不能为空");
        }

        // 1. 将字符串解析为物理路径并规范化（去除多余的点号和斜杠）
        Path targetPath = Paths.get(newPathStr.trim()).normalize();

        // 2. 检查与创建目录
        ensureDirectoryExists(targetPath);

        // 3. 校验是否具备写权限（防止指向只读分区或系统受限盘符）
        if (!Files.isWritable(targetPath)) {
            throw new IOException("系统对该路径没有写入权限: " + targetPath);
        }

        // 4. 校验通过，原子替换常驻内存里的路径
        this.storageLocation = targetPath;
    }

    /**
     * 底层辅助方法：如果目录不存在，自动递归创建
     */
    private void ensureDirectoryExists(Path path) throws IOException {
        if (!Files.exists(path)) {
            Files.createDirectories(path);
        } else if (!Files.isDirectory(path)) {
            throw new IllegalArgumentException("目标路径已存在，但它是一个普通文件而非文件夹: " + path);
        }
    }
}