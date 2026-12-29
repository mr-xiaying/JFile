package com.jfile.controller;

import com.jfile.model.StoredFile;
import com.jfile.security.AuthInterceptor;
import com.jfile.security.AuthService;
import com.jfile.security.RequestPrincipal;
import com.jfile.service.FileService;
import com.jfile.service.RuntimeConfig;
import com.jfile.service.StorageService;
import com.jfile.util.ApiException;
import com.jfile.util.FileNames;
import com.jfile.util.PreviewPolicy;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.PathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

/**
 * 文件接口 v2。
 *
 * <p>上传采用原始请求体（非 multipart）：前端 fetch 直接把 File 作为 body 发送，
 * 文件名放 X-File-Name 头（UTF-8 百分号编码）。这样服务端能单遍流式落盘，
 * 不经过容器临时文件，也天然支持 0 字节文件。</p>
 */
@RestController
@RequestMapping("/api/v2/files")
public class FileController {

    private final FileService fileService;
    private final StorageService storage;
    private final RuntimeConfig runtimeConfig;
    private final AuthService authService;

    public FileController(FileService fileService, StorageService storage,
                          RuntimeConfig runtimeConfig, AuthService authService) {
        this.fileService = fileService;
        this.storage = storage;
        this.runtimeConfig = runtimeConfig;
        this.authService = authService;
    }

    public record FileDto(String id, String name, long size, String sha256, String contentType,
                          boolean previewable, String uploader, String ownerDeviceId,
                          String createdAt, String expiresAt, String downloadUrl) {
        static FileDto from(StoredFile file) {
            return new FileDto(
                    file.id(),
                    file.name(),
                    file.size(),
                    file.sha256(),
                    file.contentType(),
                    PreviewPolicy.canInline(file.name()),
                    file.uploader(),
                    file.ownerDeviceId(),
                    file.createdAt().toString(),
                    file.expiresAt() == null ? null : file.expiresAt().toString(),
                    "/api/v2/files/" + file.id() + "/content?download=true");
        }
    }

    public record UploadResponse(FileDto file, boolean deduplicated) {
    }

    public record FileListResponse(List<FileDto> items, long total, long usedBytes, long quotaBytes) {
    }

    /**
     * 上传文件。请求头：
     * X-File-Name（必填，UTF-8 百分号编码的文件名）、
     * X-Ttl-Seconds（可选，0=永不过期）。
     */
    @PostMapping
    public ResponseEntity<UploadResponse> upload(HttpServletRequest request) throws IOException {
        String encodedName = request.getHeader("X-File-Name");
        if (encodedName == null || encodedName.isBlank()) {
            throw ApiException.badRequest("缺少 X-File-Name 请求头");
        }
        String fileName = UriUtils.decode(encodedName, StandardCharsets.UTF_8);
        Long ttlSeconds = parseTtlHeader(request.getHeader("X-Ttl-Seconds"));
        RequestPrincipal principal = AuthInterceptor.principal(request);
        // 上传途中被踢下线/忘记：落盘前复查会话，失效则整份不落盘
        java.util.function.BooleanSupplier sessionStillValid =
                principal.hostAdmin() || !authService.isAuthEnabled()
                        ? null
                        : () -> authService.authenticate(
                                AuthInterceptor.readSessionCookie(request)).isPresent();
        FileService.UploadResult result = fileService.upload(
                request.getInputStream(), fileName, principal.deviceName(),
                principal.deviceId(), ttlSeconds, request.getContentLengthLong(),
                sessionStillValid);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new UploadResponse(FileDto.from(result.file()), result.deduplicated()));
    }

    @GetMapping
    public FileListResponse list(@RequestParam(defaultValue = "50") int limit,
                                 @RequestParam(defaultValue = "0") int offset,
                                 @RequestParam(required = false) String q) {
        List<FileDto> items = fileService.list(limit, offset, q).stream()
                .map(FileDto::from)
                .toList();
        return new FileListResponse(items, fileService.count(),
                fileService.usedBytes(), runtimeConfig.totalQuotaBytes());
    }

    @GetMapping("/{id}")
    public FileDto get(@PathVariable String id) {
        return FileDto.from(fileService.get(id));
    }

    /**
     * 下载 / 预览。返回 PathResource，Spring MVC 自动处理 Range 请求（206 断点续传）。
     * 仅白名单类型允许 inline，其余强制 attachment；统一加 nosniff，
     * inline 时再加 CSP sandbox，杜绝存储型 XSS。
     */
    @GetMapping("/{id}/content")
    public ResponseEntity<Resource> content(@PathVariable String id,
                                            @RequestParam(defaultValue = "false") boolean download) {
        StoredFile file = fileService.get(id);
        Path blob = storage.resolveBlobForRead(file.sha256());
        boolean inline = !download && PreviewPolicy.canInline(file.name());
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(PreviewPolicy.contentTypeFor(file.name())))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        FileNames.contentDisposition(inline, file.name()))
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-cache")
                .eTag("\"" + file.sha256() + "\"");
        if (inline) {
            builder.header("Content-Security-Policy", "sandbox");
        }
        return builder.body(new PathResource(blob));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id, HttpServletRequest request) {
        fileService.delete(id, AuthInterceptor.principal(request));
        return ResponseEntity.noContent().build();
    }

    private Long parseTtlHeader(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("X-Ttl-Seconds 必须是整数秒");
        }
    }
}
