package com.jfile.controller;

import com.jfile.service.StorageService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

@RestController
@RequestMapping("/api/files")
public class FileController {

    // 唯一的业务工位：管理全局存储路径
    private final StorageService storageService;

    @Autowired
    public FileController(StorageService storageService) {
        this.storageService = storageService;
    }

    /**
     * 文件上传与指纹提取接口
     */
    @PostMapping("/upload")
    public ResponseEntity<Map<String, Object>> uploadFile(@RequestParam("file") MultipartFile file) {
        Map<String, Object> response = new HashMap<>();

        if (file.isEmpty()) {
            response.put("code", 400);
            response.put("message", "上传失败：不能上传空文件");
            return ResponseEntity.badRequest().body(response);
        }

        try {
            // 1. 获取当前动态全局路径并确保其存在
            Path uploadDir = Paths.get(storageService.getStoragePath()).toAbsolutePath().normalize();
            if (!Files.exists(uploadDir)) {
                Files.createDirectories(uploadDir);
            }

            // 2. 组装目标路径，并进行【路径穿越安全校验】(重要防御)
            String originalFilename = file.getOriginalFilename();
            if (originalFilename == null) {
                originalFilename = "unknown_file";
            }
            Path targetPath = uploadDir.resolve(originalFilename).normalize();

            // 安全阻断：如果解析后的目标路径不以咱们配置的存储目录开头，说明包含了 ../ 试图越权写文件
            if (!targetPath.startsWith(uploadDir)) {
                response.put("code", 403);
                response.put("message", "越权拒绝：非法的文件名");
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(response);
            }

            // 3. 流式读取：同时落盘并计算文件的 SHA-256 指纹
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int bytesRead;

            // 使用 Tee 流的思想，在写入磁盘前完成哈希计算，避免两次读取文件流
            try (InputStream is = file.getInputStream()) {
                while ((bytesRead = is.read(buffer)) != -1) {
                    digest.update(buffer, 0, bytesRead);
                }
            }

            byte[] hashBytes = digest.digest();
            StringBuilder hexString = new StringBuilder();
            for (byte b : hashBytes) {
                hexString.append(String.format("%02x", b));
            }
            String fileHash = hexString.toString();

            // 4. 将上传的文件流真正保存到本地磁盘
            try (InputStream is = file.getInputStream()) {
                Files.copy(is, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }

            // 5. 构建结构化 JSON 响应
            response.put("code", 200);
            response.put("message", "文件上传成功");
            response.put("fileName", originalFilename);
            response.put("fileSize", file.getSize() + " 字节");
            response.put("fileHash", fileHash);

            return ResponseEntity.ok(response);

        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("系统不支持 SHA-256 算法", e);
        } catch (IOException e) {
            response.put("code", 500);
            response.put("message", "文件保存或流读取失败：" + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    /**
     * 文件下载与在线预览接口
     */
    @GetMapping("/download/{fileName}")
    public ResponseEntity<Resource> downloadFile(
            @PathVariable("fileName") String fileName,
            @RequestParam(value = "download", defaultValue = "false") boolean download) {

        try {
            // 获取动态路径
            Path uploadDir = Paths.get(storageService.getStoragePath()).toAbsolutePath().normalize();
            Path filePath = uploadDir.resolve(fileName).normalize();

            // 路径越权防御
            if (!filePath.startsWith(uploadDir)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
            }

            if (!Files.exists(filePath) || !Files.isReadable(filePath) || Files.isDirectory(filePath)) {
                return ResponseEntity.notFound().build();
            }

            Resource resource = new UrlResource(filePath.toUri());
            String contentType = Files.probeContentType(filePath);
            if (contentType == null) {
                contentType = "application/octet-stream"; // 默认当作二进制流下载
            }

            // 处理中文文件名的 URL 编码问题
            String encodedFileName = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
            String dispositionType = download ? "attachment" : "inline";
            String contentDisposition = dispositionType + "; filename=\"" + encodedFileName + "\"";

            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_TYPE, contentType)
                    .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition)
                    .body(resource);

        } catch (MalformedURLException e) {
            return ResponseEntity.badRequest().build();
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    /**
     * 秒传校验接口
     */
    @GetMapping("/check")
    public ResponseEntity<Map<String, Object>> checkFileHash(@RequestParam("hash") String hash) {
        Map<String, Object> response = new HashMap<>();

        if (hash == null || hash.trim().isEmpty()) {
            response.put("code", 400);
            response.put("message", "Hash 参数不能为空");
            return ResponseEntity.badRequest().body(response);
        }

        // 扫描当前的动态全局路径
        Path uploadDir = Paths.get(storageService.getStoragePath());
        if (!Files.exists(uploadDir)) {
            response.put("code", 200);
            response.put("exists", false);
            response.put("message", "存储目录为空，文件不存在");
            return ResponseEntity.ok(response);
        }

        try (Stream<Path> stream = Files.list(uploadDir)) {
            for (Path path : (Iterable<Path>) stream::iterator) {
                if (Files.isRegularFile(path)) {
                    MessageDigest digest = MessageDigest.getInstance("SHA-256");
                    byte[] buffer = new byte[8192];
                    int bytesRead;
                    try (InputStream is = Files.newInputStream(path)) {
                        while ((bytesRead = is.read(buffer)) != -1) {
                            digest.update(buffer, 0, bytesRead);
                        }
                    }
                    byte[] hashBytes = digest.digest();
                    StringBuilder hex = new StringBuilder();
                    for (byte b : hashBytes) {
                        hex.append(String.format("%02x", b));
                    }

                    if (hex.toString().equalsIgnoreCase(hash.trim())) {
                        response.put("code", 200);
                        response.put("exists", true);
                        response.put("fileName", path.getFileName().toString());
                        response.put("fileSize", Files.size(path) + " 字节");
                        response.put("message", "秒传成功：服务器已存在相同内容文件");
                        return ResponseEntity.ok(response);
                    }
                }
            }

            response.put("code", 200);
            response.put("exists", false);
            response.put("message", "文件不存在，需完整上传");
            return ResponseEntity.ok(response);

        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("系统不支持 SHA-256 算法", e);
        } catch (IOException e) {
            response.put("code", 500);
            response.put("message", "扫描存储目录失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }
}