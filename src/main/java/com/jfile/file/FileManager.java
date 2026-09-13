package com.jfile.file;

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
    }
}