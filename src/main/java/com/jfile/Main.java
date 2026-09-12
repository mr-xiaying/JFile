package com.jfile;

import com.jfile.file.FileManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) {
        FileManager fileManager = new FileManager();

        try (Scanner scanner = new Scanner(System.in)) {
            System.out.print("请输入要查看的目录路径：");
            String path = scanner.nextLine();

            try {
                // 1. 调用业务层获取数据集合
                List<Path> paths = fileManager.list(path);

                System.out.println("目录内容如下：");
                // 2. 交互层负责数据的格式化渲染
                for (Path p : paths) {
                    if (Files.isDirectory(p)) {
                        // p.getFileName() 仅获取路径的最后一部分（即自身名称）
                        System.out.println("[DIR]  " + p.getFileName());
                    } else {
                        System.out.println("[FILE] " + p.getFileName());
                    }
                }
            } catch (Exception e) {
                // 捕获业务层抛出的校验异常或 IO 异常
                System.err.println(e.getMessage());
            }
        }
    }
}