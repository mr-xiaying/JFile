package com.jfile;

import com.jfile.file.FileManager;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) {
        FileManager fileManager = new FileManager();

        try (Scanner scanner = new Scanner(System.in)) {
            printHelp();

            while (true) {
                System.out.print("JFile> ");
                String input = scanner.nextLine().trim();

                if (input.equalsIgnoreCase("exit")) {
                    System.out.println("[INFO] 正在退出 JFile，再见！");
                    break;
                }

                if (input.equalsIgnoreCase("help")) {
                    printHelp();
                    continue;
                }

                if (input.isEmpty()) {
                    continue;
                }

                String[] parts = input.split("\\s+", 2);
                String command = parts[0].toLowerCase();

                if (parts.length < 2) {
                    System.err.println("[ERROR] 缺少路径参数。请输入 help 查看命令示例。");
                    continue;
                }

                String targetPathStr = parts[1].trim();
                Path targetPath = Path.of(targetPathStr);

                try {
                    switch (command) {
                        case "ls":
                            List<Path> paths = fileManager.list(targetPathStr);
                            System.out.println("[INFO] 目录 [" + targetPathStr + "] 内容如下：");
                            for (Path p : paths) {
                                if (Files.isDirectory(p)) {
                                    System.out.println("  [目录] " + p.getFileName());
                                } else {
                                    System.out.println("  [文件] " + p.getFileName());
                                }
                            }
                            break;

                        case "mkdir":
                            fileManager.createDirectory(targetPath);
                            System.out.println("[SUCCESS] 文件夹创建成功：" + targetPathStr);
                            break;

                        case "touch":
                            fileManager.createFile(targetPath);
                            System.out.println("[SUCCESS] 空文件创建成功：" + targetPathStr);
                            break;

                        case "rm":
                            fileManager.delete(targetPath);
                            System.out.println("[SUCCESS] 删除成功：" + targetPathStr);
                            break;

                        case "mv":
                            String[] pathArgs = targetPathStr.split("\\s+", 2);
                            if (pathArgs.length < 2) {
                                System.err.println("[ERROR] mv 缺少目标路径。示例: mv D:/old.txt D:/new.txt");
                                break;
                            }
                            Path sourcePath = Path.of(pathArgs[0].trim());
                            Path destPath = Path.of(pathArgs[1].trim());
                            fileManager.move(sourcePath, destPath);
                            System.out.println("[SUCCESS] 移动/重命名成功：" + pathArgs[0] + " -> " + pathArgs[1]);
                            break;

                        default:
                            System.err.println("[ERROR] 未知命令：" + command + "。请输入 help 查看支持的命令。");
                    }
                } catch (FileAlreadyExistsException e) {
                    System.err.println("[ERROR] 创建失败：文件或文件夹已存在 -> " + targetPathStr);
                } catch (NoSuchFileException e) {
                    System.err.println("[ERROR] 找不到指定的路径或父目录 -> " + e.getFile());
                } catch (IOException e) {
                    System.err.println("[ERROR] 读写失败（请检查是否有权限或文件被占用） -> " + e.getMessage());
                } catch (Exception e) {
                    System.err.println("[ERROR] 操作失败：" + e.getMessage());
                }
            }
        }
    }

    private static void printHelp() {
        System.out.println("=== 欢迎使用 JFile 本地文件管理系统 ===");
        System.out.println("请在提示符后输入命令和路径，中间用空格隔开。");
        System.out.println("可用命令示例：");
        System.out.println("  ls    <路径>      (示例: ls D:/Test)             - 查看该目录下的内容");
        System.out.println("  mkdir <路径>      (示例: mkdir D:/Test/a/b)      - 自动级联创建多层文件夹");
        System.out.println("  touch <路径>      (示例: touch D:/Test/1.txt)    - 创建一个空白文件");
        System.out.println("  rm    <路径>      (示例: rm D:/Test/1.txt)       - 彻底删除文件或非空目录");
        System.out.println("  mv    <源> <目标> (示例: mv D:/a.txt D:/b.txt)   - 移动或重命名文件/目录");
        System.out.println("  help                                             - 显示本帮助信息");
        System.out.println("  exit                                             - 退出系统");
        System.out.println("=======================================\n");
    }
}