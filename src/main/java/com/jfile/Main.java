package com.jfile;

import com.jfile.controller.FileManager;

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
                System.out.print("JFile > ");
                String input = scanner.nextLine().trim();

                if (input.equalsIgnoreCase("exit")) {
                    System.out.println("\n[提示] 正在退出系统。再见！");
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
                    System.err.println("[错误] 忘记写路径啦。可以输入 help 看一下例子哦。");
                    continue;
                }

                String targetPathStr = parts[1].trim();
                Path targetPath = Path.of(targetPathStr);

                try {
                    switch (command) {
                        case "ls":
                            List<Path> paths = fileManager.list(targetPathStr);
                            System.out.println("\n-----------------------------------------------------");
                            System.out.println(" 查看位置: " + targetPathStr);
                            System.out.println("-----------------------------------------------------");
                            if (paths.isEmpty()) {
                                System.out.println("  (这里是空的)");
                            } else {
                                for (Path p : paths) {
                                    if (Files.isDirectory(p)) {
                                        System.out.println("  [文件夹]  " + p.getFileName());
                                    } else {
                                        System.out.println("  [文  件]  " + p.getFileName());
                                    }
                                }
                            }
                            System.out.println("-----------------------------------------------------\n");
                            break;

                        case "mkdir":
                            fileManager.createDirectory(targetPath);
                            System.out.println("[成功] 文件夹已准备就绪：" + targetPathStr);
                            break;

                        case "touch":
                            fileManager.createFile(targetPath);
                            System.out.println("[成功] 空文件已生成：" + targetPathStr);
                            break;

                        case "rm":
                            fileManager.delete(targetPath);
                            System.out.println("[成功] 目标已彻底删除：" + targetPathStr);
                            break;

                        case "mv":
                            String[] pathArgs = targetPathStr.split("\\s+", 2);
                            if (pathArgs.length < 2) {
                                System.err.println("[错误] 移动/改名需要两个路径。例子: mv D:/旧名字.txt D:/新名字.txt");
                                break;
                            }
                            Path sourcePath = Path.of(pathArgs[0].trim());
                            Path destPath = Path.of(pathArgs[1].trim());
                            fileManager.move(sourcePath, destPath);
                            System.out.println("[成功] 移动/改名完成：" + pathArgs[0] + " -> " + pathArgs[1]);
                            break;

                        case "hash":
                            String fileHash = fileManager.calculateHash(targetPath);
                            System.out.println("\n-----------------------------------------------------");
                            System.out.println(" 目标文件: " + targetPathStr);
                            System.out.println(" 唯一指纹: " + fileHash);
                            System.out.println("-----------------------------------------------------\n");
                            break;

                        default:
                            System.err.println("[错误] 看不懂命令 '" + command + "'。请输入 help 获取帮助。");
                    }
                } catch (FileAlreadyExistsException e) {
                    System.err.println("[拦截] 操作取消：这个位置已经有同名的文件或文件夹了。");
                } catch (NoSuchFileException e) {
                    System.err.println("[拦截] 找不到路径：请检查 '" + e.getFile() + "' 是否拼写正确。");
                } catch (IOException e) {
                    System.err.println("[拦截] 读写失败：可能是文件被别的程序占用了，或者没有修改权限。");
                } catch (Exception e) {
                    System.err.println("[拦截] 系统遇到了一点小状况：" + e.getMessage());
                }
            }
        }
    }

    private static void printHelp() {
        System.out.println("\n=========================================================");
        System.out.println("                 JFile 个人文件管理助手 v1.0             ");
        System.out.println("=========================================================");
        System.out.println(" 基础操作指南 (命令与路径之间请保留一个空格)：\n");
        System.out.println("  1. 查看内容： ls    <路径>      (例: ls D:/Test)");
        System.out.println("  2. 新建目录： mkdir <路径>      (例: mkdir D:/Test/a/b)");
        System.out.println("  3. 新建文件： touch <路径>      (例: touch D:/Test/1.txt)");
        System.out.println("  4. 彻底删除： rm    <路径>      (例: rm D:/Test/1.txt)");
        System.out.println("  5. 移动改名： mv    <源> <目标> (例: mv D:/a.txt D:/b.txt)");
        System.out.println("  6. 提取指纹： hash  <路径>      (例: hash D:/Test/1.txt)");
        System.out.println();
        System.out.println("  说明: 提取指纹可获取文件的唯一特征码，常用于文件防伪或极速传输比对。");
        System.out.println();
        System.out.println("  输入 help 显示本页内容，输入 exit 退出系统。");
        System.out.println("=========================================================\n");
    }
}