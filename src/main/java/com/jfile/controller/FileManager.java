package com.jfile.controller;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import org.springframework.stereotype.Service;

@Service
public class FileManager {

    /**
     * 读取指定路径下的所有文件和文件夹。
     */
    public List<Path> list(String pathStr) {
        Path dirPath = Path.of(pathStr);

        if (!Files.exists(dirPath)) {
            throw new IllegalArgumentException("错误：路径不存在 -> " + pathStr);
        }
        if (!Files.isDirectory(dirPath)) {
            throw new IllegalArgumentException("错误：目标不是一个目录 -> " + pathStr);
        }

        List<Path> resultList = new ArrayList<>();

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dirPath)) {
            for (Path entry : stream) {
                resultList.add(entry);
            }
        } catch (IOException e) {
            throw new RuntimeException("读取目录内容时发生 IO 异常", e);
        }

        return resultList;
    }

    /**
     * 递归创建目录（支持多级目录递归创建）
     */
    public Path createDirectory(Path dirPath) throws IOException {
        return Files.createDirectories(dirPath);
    }

    /**
     * 创建空文件
     */
    public Path createFile(Path filePath) throws IOException {
        Path parent = filePath.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        return Files.createFile(filePath);
    }

    /**
     * 移动或重命名文件/文件夹
     */
    public void move(Path source, Path target) throws IOException {
        if (!Files.exists(source)) {
            throw new NoSuchFileException(source.toString());
        }
        // REPLACE_EXISTING 确保目标位置有同名文件时直接覆盖
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * 安全删除文件或目录（支持非空目录递归级联删除）
     */
    public void delete(Path path) throws IOException {
        if (!Files.exists(path)) {
            throw new NoSuchFileException(path.toString());
        }

        if (Files.isDirectory(path)) {
            // 借助 NIO.2 的文件树遍历工具，自底向上清理目录
            Files.walkFileTree(path, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } else {
            // 单文件直接删除
            Files.delete(path);
        }
    } // <--- 重点：之前就是漏了这一个大括号，导致下面的方法被“吞”进去了

    /**
     * 流式计算文件的 SHA-256 数字指纹（极低内存占用）
     * 面试亮点：哪怕文件有 10GB，内存占用也仅有 8KB（buffer数组的大小）
     */
    public String calculateHash(Path path) throws IOException {
        if (!Files.exists(path) || Files.isDirectory(path)) {
            throw new IllegalArgumentException("哈希计算失败：目标必须是存在的文件");
        }

        try {
            // 获取 SHA-256 的摘要计算器
            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            // 打开 NIO 的高级文件流，放入 try-with-resources 自动关闭资源
            try (InputStream is = Files.newInputStream(path)) {
                // 声明一个 8KB 的缓冲区（水桶）
                byte[] buffer = new byte[8192];
                int bytesRead;

                // 循环从文件流里“舀水”，读多少，就喂给计算器多少
                while ((bytesRead = is.read(buffer)) != -1) {
                    digest.update(buffer, 0, bytesRead);
                }
            }

            // 计算出最终的哈希字节数组
            byte[] hashBytes = digest.digest();

            // 将字节数组转换为我们人类能看懂的 16 进制字符串
            StringBuilder hexString = new StringBuilder();
            for (byte b : hashBytes) {
                // %02x 意思是转为小写的 16 进制，如果不足两位自动补 0
                hexString.append(String.format("%02x", b));
            }

            return hexString.toString();

        } catch (NoSuchAlgorithmException e) {
            // 兜底异常，由于 SHA-256 是 Java 原生支持的，理论上永远不会走到这里
            throw new RuntimeException("系统不支持 SHA-256 算法", e);
        }
    }
}