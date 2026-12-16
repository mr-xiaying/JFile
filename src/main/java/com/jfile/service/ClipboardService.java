package com.jfile.service;

import com.jfile.model.ClipboardItem;
import com.jfile.model.StoredFile;
import com.jfile.repository.ClipboardRepository;
import com.jfile.util.ApiException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 跨端剪贴板：文本与图片条目的增删查，变更实时广播到全部设备。 */
@Service
public class ClipboardService {

    /** 单条文本上限，防止把剪贴板当文件传。 */
    public static final int MAX_TEXT_LENGTH = 20_000;
    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 100;

    private final ClipboardRepository clipboard;
    private final FileService fileService;
    private final RuntimeConfig runtimeConfig;
    private final EventService events;

    public ClipboardService(ClipboardRepository clipboard, FileService fileService,
                            RuntimeConfig runtimeConfig, EventService events) {
        this.clipboard = clipboard;
        this.fileService = fileService;
        this.runtimeConfig = runtimeConfig;
        this.events = events;
    }

    public List<ClipboardItem> listRecent(Integer limit) {
        int safeLimit = limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(limit, MAX_LIMIT));
        return clipboard.listRecent(safeLimit, Instant.now());
    }

    public ClipboardItem addText(String content, String sender) {
        if (content == null || content.isBlank()) {
            throw ApiException.badRequest("剪贴板内容不能为空");
        }
        if (content.length() > MAX_TEXT_LENGTH) {
            throw ApiException.tooLarge("剪贴板文本过长，请改用文件传输");
        }
        return save(new ClipboardItem(
                UUID.randomUUID().toString(), "text", content, null,
                normalizeSender(sender), Instant.now(), expiry()));
    }

    /** 图片剪贴板：先走文件上传拿到条目 id，再在这里引用。 */
    public ClipboardItem addImage(String fileId, String sender) {
        if (fileId == null || fileId.isBlank()) {
            throw ApiException.badRequest("缺少图片文件标识");
        }
        StoredFile file = fileService.get(fileId);
        if (!file.contentType().startsWith("image/")) {
            throw ApiException.badRequest("引用的文件不是图片");
        }
        return save(new ClipboardItem(
                UUID.randomUUID().toString(), "image", null, file.id(),
                normalizeSender(sender), Instant.now(), expiry()));
    }

    public void delete(String id) {
        if (!clipboard.deleteById(id)) {
            throw ApiException.notFound("剪贴板记录不存在");
        }
        events.publish("clipboard.deleted", java.util.Map.of("id", id));
    }

    public int clearAll() {
        int removed = clipboard.clearAll();
        events.publish("clipboard.cleared", java.util.Map.of("removed", removed));
        return removed;
    }

    private ClipboardItem save(ClipboardItem item) {
        clipboard.insert(item);
        events.publish("clipboard.created", item);
        return item;
    }

    private Instant expiry() {
        Duration ttl = runtimeConfig.defaultTtl();
        return ttl == null || ttl.isZero() || ttl.isNegative() ? null : Instant.now().plus(ttl);
    }

    private String normalizeSender(String sender) {
        if (sender == null || sender.isBlank()) {
            return "未知设备";
        }
        String trimmed = sender.trim();
        return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
    }
}
