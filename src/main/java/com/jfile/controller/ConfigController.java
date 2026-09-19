package com.jfile.controller;

import com.jfile.service.StorageService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;

@RestController
@RequestMapping("/api/config")
public class ConfigController {

    private final StorageService storageService;

    // 构造器注入：Spring IoC 容器会自动把单例的 StorageService 递给网关
    public ConfigController(StorageService storageService) {
        this.storageService = storageService;
    }

    /**
     * 对应 HTTP 协议：GET /api/config/path
     * 作用：幂等、安全的只读查询
     */
    @GetMapping("/path")
    public ResponseEntity<String> getPath() {
        String currentPath = storageService.getStoragePath();
        return ResponseEntity.ok(currentPath);
    }

    /**
     * 对应 HTTP 协议：POST /api/config/path
     * 作用：提交新的路径配置，产生系统级状态变更
     */
    @PostMapping("/path")
    public ResponseEntity<String> updatePath(@RequestParam("path") String newPath) {
        try {
            storageService.updateStoragePath(newPath);
            return ResponseEntity.ok("存储路径更新成功，当前生效路径: " + storageService.getStoragePath());
        } catch (IllegalArgumentException e) {
            // 客户端传参语义错误（空路径、或者传的是已有文件） -> 400 Bad Request
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("参数错误: " + e.getMessage());
        } catch (IOException e) {
            // 系统物理 I/O 错误（无权限创建或不可写） -> 400 告知路径不可用
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("路径不可用: " + e.getMessage());
        }
    }
}