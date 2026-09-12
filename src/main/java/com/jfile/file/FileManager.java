package com.jfile.file;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class FileManager {

    /**
     * 读取指定路径下的所有文件和文件夹。
     *
     * @param pathStr 目标目录的字符串路径
     * @return 包含该目录下所有 Path 对象的集合
     * @throws IllegalArgumentException 当路径不存在或不是目录时抛出
     * @throws RuntimeException 当底层 IO 读取失败时抛出
     */
    public List<Path> list(String pathStr) {
        // 1. 将字符串转换为 NIO.2 的 Path 对象
        Path dirPath = Path.of(pathStr);

        // 2. 防御性编程：前置校验
        if (!Files.exists(dirPath)) {
            throw new IllegalArgumentException("错误：路径不存在 -> " + pathStr);
        }
        if (!Files.isDirectory(dirPath)) {
            throw new IllegalArgumentException("错误：目标不是一个目录 -> " + pathStr);
        }

        List<Path> resultList = new ArrayList<>();

        // 3. 核心 IO 操作：打开目录流并遍历
        // DirectoryStream 实现了 AutoCloseable，必须放在 try() 中确保文件句柄释放
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dirPath)) {
            for (Path entry : stream) {
                resultList.add(entry);
            }
        } catch (IOException e) {
            // 早期阶段先用 RuntimeException 包装受检异常，后续 V1.2 会引入全局异常体系
            throw new RuntimeException("读取目录内容时发生 IO 异常", e);
        }

        return resultList;
    }
}
