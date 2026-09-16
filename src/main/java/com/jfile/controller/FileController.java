package com.jfile.controller;

import com.jfile.file.FileManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/files")
public class FileController {

    private final FileManager fileManager;

    // 依赖注入：由 Spring 容器自动把托管好的 FileManager 递进来
    @Autowired
    public FileController(FileManager fileManager) {
        this.fileManager = fileManager;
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
            // 1. 流式边读取边计算文件的 SHA-256 指纹
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int bytesRead;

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

            // 2. 模拟服务器存储目录（临时落在项目运行目录下的 uploads 文件夹）
            Path uploadDir = Path.of("uploads");
            if (!Files.exists(uploadDir)) {
                fileManager.createDirectory(uploadDir);
            }

            // 3. 将上传的文件流保存到本地磁盘
            Path targetPath = uploadDir.resolve(file.getOriginalFilename());
            try (InputStream is = file.getInputStream()) {
                Files.copy(is, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }

            // 4. 构建结构化 JSON 响应
            response.put("code", 200);
            response.put("message", "文件上传成功");
            response.put("fileName", file.getOriginalFilename());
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
     * @param fileName 目标文件名
     * @param download 是否强制作为附件下载（true: 弹窗保存, false: 浏览器尝试在线预览）
     */
    @GetMapping("/download/{fileName}")
    public ResponseEntity<org.springframework.core.io.Resource> downloadFile(
            @PathVariable("fileName") String fileName,
            @RequestParam(value = "download", defaultValue = "false") boolean download) {

        try {
            // 1. 定位目标文件路径（严格限制在 uploads 目录内）
            Path uploadDir = Path.of("uploads").toAbsolutePath().normalize();
            Path filePath = uploadDir.resolve(fileName).normalize();

            // 防御性校验：防止路径穿越攻击（例如请求 ../../test.txt）
            if (!filePath.startsWith(uploadDir)) {
                return ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN).build();
            }

            // 2. 检查文件是否存在且可读
            if (!Files.exists(filePath) || !Files.isReadable(filePath) || Files.isDirectory(filePath)) {
                return ResponseEntity.notFound().build();
            }

            // 3. 将文件封装为 Spring 的 Resource 对象
            org.springframework.core.io.Resource resource =
                    new org.springframework.core.io.UrlResource(filePath.toUri());

            // 4. 自动推断文件的 MIME 类型
            String contentType = Files.probeContentType(filePath);
            if (contentType == null) {
                contentType = "application/octet-stream";
            }

            // 5. 编码文件名以支持中文或特殊字符
            String encodedFileName = java.net.URLEncoder.encode(fileName, java.nio.charset.StandardCharsets.UTF_8)
                    .replace("+", "%20");

            // 6. 根据参数决定是在线预览还是强制下载
            String dispositionType = download ? "attachment" : "inline";
            String contentDisposition = dispositionType + "; filename=\"" + encodedFileName + "\"";

            return ResponseEntity.ok()
                    .header(org.springframework.http.HttpHeaders.CONTENT_TYPE, contentType)
                    .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, contentDisposition)
                    .body(resource);

        } catch (java.net.MalformedURLException e) {
            return ResponseEntity.badRequest().build();
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    /**
     * 秒传校验接口
     * @param hash 客户端计算的文件 SHA-256 指纹
     * @return 是否命中秒传及匹配的文件信息
     */
    @GetMapping("/check")
    public ResponseEntity<Map<String, Object>> checkFileHash(@RequestParam("hash") String hash) {
        Map<String, Object> response = new HashMap<>();

        if (hash == null || hash.trim().isEmpty()) {
            response.put("code", 400);
            response.put("message", "Hash 参数不能为空");
            return ResponseEntity.badRequest().body(response);
        }

        Path uploadDir = Path.of("uploads");
        if (!Files.exists(uploadDir)) {
            response.put("code", 200);
            response.put("exists", false);
            response.put("message", "文件不存在，需完整上传");
            return ResponseEntity.ok(response);
        }

        try (java.util.stream.Stream<Path> stream = Files.list(uploadDir)) {
            // 遍历 uploads 目录，计算对比已有文件指纹
            for (Path path : (Iterable<Path>) stream::iterator) {
                if (Files.isRegularFile(path)) {
                    // 读取文件计算 SHA-256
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
                        // 命中秒传
                        response.put("code", 200);
                        response.put("exists", true);
                        response.put("fileName", path.getFileName().toString());
                        response.put("fileSize", Files.size(path) + " 字节");
                        response.put("message", "秒传成功：服务器已存在相同内容文件");
                        return ResponseEntity.ok(response);
                    }
                }
            }

            // 未命中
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