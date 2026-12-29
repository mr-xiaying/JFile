package com.jfile.controller;

import com.jfile.model.ClipboardItem;
import com.jfile.security.AuthInterceptor;
import com.jfile.security.RequestPrincipal;
import com.jfile.service.ClipboardService;
import com.jfile.util.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 跨端剪贴板接口：默认返回最近 20 条，变更经 SSE 实时推送到其他设备。 */
@RestController
@RequestMapping("/api/v2/clipboard")
public class ClipboardController {

    private final ClipboardService clipboardService;

    public ClipboardController(ClipboardService clipboardService) {
        this.clipboardService = clipboardService;
    }

    /** type=text 传 content；type=image 传已上传图片的 fileId。 */
    public record CreateRequest(String type, String content, String fileId) {
    }

    public record ClipboardDto(String id, String type, String content, String fileId,
                               String imageUrl, String sender, String ownerDeviceId,
                               String createdAt, String expiresAt) {
        static ClipboardDto from(ClipboardItem item) {
            String imageUrl = "image".equals(item.type()) && item.fileId() != null
                    ? "/api/v2/files/" + item.fileId() + "/content"
                    : null;
            return new ClipboardDto(item.id(), item.type(), item.content(), item.fileId(),
                    imageUrl, item.sender(), item.ownerDeviceId(), item.createdAt().toString(),
                    item.expiresAt() == null ? null : item.expiresAt().toString());
        }
    }

    @GetMapping
    public List<ClipboardDto> list(@RequestParam(required = false) Integer limit) {
        return clipboardService.listRecent(limit).stream()
                .map(ClipboardDto::from)
                .toList();
    }

    @PostMapping
    public ResponseEntity<ClipboardDto> create(@RequestBody CreateRequest body, HttpServletRequest request) {
        if (body == null || body.type() == null) {
            throw ApiException.badRequest("缺少剪贴板类型");
        }
        RequestPrincipal principal = AuthInterceptor.principal(request);
        ClipboardItem item = switch (body.type()) {
            case "text" -> clipboardService.addText(
                    body.content(), principal.deviceName(), principal.deviceId());
            case "image" -> clipboardService.addImage(
                    body.fileId(), principal.deviceName(), principal.deviceId());
            default -> throw ApiException.badRequest("不支持的剪贴板类型");
        };
        return ResponseEntity.status(HttpStatus.CREATED).body(ClipboardDto.from(item));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id, HttpServletRequest request) {
        clipboardService.delete(id, AuthInterceptor.principal(request));
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping
    public Map<String, Integer> clearAll(HttpServletRequest request) {
        return Map.of("removed", clipboardService.clearAll(AuthInterceptor.principal(request)));
    }
}
