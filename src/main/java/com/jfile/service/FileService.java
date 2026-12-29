package com.jfile.service;

import com.jfile.config.JFileProperties;
import com.jfile.db.Database;
import com.jfile.model.StoredFile;
import com.jfile.repository.ClipboardRepository;
import com.jfile.repository.FileRepository;
import com.jfile.repository.SessionRepository;
import com.jfile.security.RequestPrincipal;
import com.jfile.util.ApiException;
import com.jfile.util.FileNames;
import com.jfile.util.PreviewPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

/**
 * 文件业务核心：单遍流式上传、容量防线、删除与过期清理。
 *
 * <p>上传只读一遍请求流：256KB 缓冲边写 tmp/&lt;id&gt;.part 边算 SHA-256，
 * 写完原子移动进 blobs/ 内容寻址目录。全程常量内存，0 字节文件合法。</p>
 */
@Service
public class FileService {

    private static final Logger log = LoggerFactory.getLogger(FileService.class);
    private static final int BUFFER_SIZE = 256 * 1024;
    private static final Duration MAX_TTL = Duration.ofDays(30);
    private static final Duration ORPHAN_BLOB_MIN_AGE = Duration.ofHours(1);

    private final Database db;
    private final JFileProperties properties;
    private final RuntimeConfig runtimeConfig;
    private final StorageService storage;
    private final FileRepository files;
    private final ClipboardRepository clipboard;
    private final SessionRepository sessions;
    private final EventService events;

    /** 配额账本：已落盘物理占用 + 正在上传的预留字节，同一把锁保护。 */
    private final Object quotaLock = new Object();
    private long usedBytes;
    private long inFlightBytes;

    public FileService(Database db, JFileProperties properties, RuntimeConfig runtimeConfig,
                       StorageService storage, FileRepository files,
                       ClipboardRepository clipboard, SessionRepository sessions,
                       EventService events) {
        this.db = db;
        this.properties = properties;
        this.runtimeConfig = runtimeConfig;
        this.storage = storage;
        this.files = files;
        this.clipboard = clipboard;
        this.sessions = sessions;
        this.events = events;
        this.usedBytes = files.totalBlobBytes();
    }

    /** 上传结果：文件条目 + 是否命中去重（相同内容已存在）。 */
    public record UploadResult(StoredFile file, boolean deduplicated) {
    }

    /**
     * 单遍流式上传。
     *
     * @param in            请求体输入流（原始文件字节，非 multipart）
     * @param rawName       客户端提供的文件名（只作元数据，会清洗）
     * @param uploader      上传设备名
     * @param ttlSeconds    存活秒数：null 用默认值，0 表示永不过期，超出上限自动截断
     * @param contentLength 客户端声明的长度，未知传 -1（仅作预检，流式计数才是准绳）
     */
    public UploadResult upload(InputStream in, String rawName, String uploader,
                               Long ttlSeconds, long contentLength) throws IOException {
        return upload(in, rawName, uploader, null, ttlSeconds, contentLength);
    }

    public UploadResult upload(InputStream in, String rawName, String uploader, String ownerDeviceId,
                               Long ttlSeconds, long contentLength) throws IOException {
        return upload(in, rawName, uploader, ownerDeviceId, ttlSeconds, contentLength, null);
    }

    /**
     * @param sessionStillValid 落盘前复查会话是否仍有效（可空）：
     *                          主机在上传途中踢下线/忘记设备时，本次上传不落盘
     */
    public UploadResult upload(InputStream in, String rawName, String uploader, String ownerDeviceId,
                               Long ttlSeconds, long contentLength,
                               BooleanSupplier sessionStillValid) throws IOException {
        String name = FileNames.sanitize(rawName);
        long maxFileSize = runtimeConfig.maxFileSizeBytes();
        long quota = runtimeConfig.totalQuotaBytes();
        // 上限为 0 表示不限
        if (maxFileSize > 0 && contentLength > maxFileSize) {
            throw ApiException.tooLarge("文件超过单文件大小上限，可在设置里调大");
        }
        if (quota > 0 && contentLength > 0) {
            synchronized (quotaLock) {
                if (contentLength > quota - usedBytes - inFlightBytes) {
                    throw ApiException.quotaExceeded("存储空间不足，请删除旧文件或在设置里调大总空间");
                }
            }
        }

        Path tempFile = storage.newTempFile();
        long written = 0;
        long reserved = 0;
        boolean committed = false;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[BUFFER_SIZE];
            try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(tempFile), BUFFER_SIZE)) {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (read == 0) {
                        continue;
                    }
                    written += read;
                    if (maxFileSize > 0 && written > maxFileSize) {
                        throw ApiException.tooLarge("文件超过单文件大小上限，可在设置里调大");
                    }
                    reserveQuota(read, quota);
                    reserved += read;
                    digest.update(buffer, 0, read);
                    out.write(buffer, 0, read);
                }
            }
            String sha256 = HexFormat.of().formatHex(digest.digest());
            if (sessionStillValid != null && !sessionStillValid.getAsBoolean()) {
                throw ApiException.unauthorized("会话已失效，请重新配对后再上传");
            }
            boolean deduplicated = storage.commitTempFile(tempFile, sha256);
            committed = true;

            Instant now = Instant.now();
            StoredFile entry = new StoredFile(
                    UUID.randomUUID().toString(),
                    name,
                    sha256,
                    written,
                    PreviewPolicy.contentTypeFor(name),
                    uploader,
                    ownerDeviceId,
                    now,
                    resolveExpiry(ttlSeconds, now));
            files.insert(entry);
            if (!deduplicated) {
                synchronized (quotaLock) {
                    usedBytes += written;
                }
            }
            events.publish("file.created", entry);
            return new UploadResult(entry, deduplicated);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("系统不支持 SHA-256 算法", e);
        } finally {
            synchronized (quotaLock) {
                inFlightBytes -= reserved;
                if (inFlightBytes < 0) {
                    inFlightBytes = 0;
                }
            }
            if (!committed) {
                storage.deleteTempQuietly(tempFile);
            }
        }
    }

    private void reserveQuota(long chunkBytes, long quota) {
        if (quota <= 0) {
            return; // 0 表示不限
        }
        synchronized (quotaLock) {
            if (chunkBytes > quota - usedBytes - inFlightBytes) {
                throw ApiException.quotaExceeded("存储空间不足，请删除旧文件或在设置里调大总空间");
            }
            inFlightBytes += chunkBytes;
        }
    }

    private Instant resolveExpiry(Long ttlSeconds, Instant now) {
        if (ttlSeconds != null) {
            if (ttlSeconds < 0) {
                throw ApiException.badRequest("存活时间不能为负数");
            }
            if (ttlSeconds == 0) {
                return null;
            }
            Duration ttl = Duration.ofSeconds(Math.min(ttlSeconds, MAX_TTL.toSeconds()));
            return now.plus(ttl);
        }
        Duration ttl = runtimeConfig.defaultTtl();
        return ttl == null || ttl.isZero() || ttl.isNegative() ? null : now.plus(ttl);
    }

    public StoredFile get(String id) {
        StoredFile file = files.findById(id)
                .orElseThrow(() -> ApiException.notFound("文件不存在或已过期"));
        if (file.isExpired(Instant.now())) {
            deleteInternal(id);
            throw ApiException.notFound("文件不存在或已过期");
        }
        return file;
    }

    public List<StoredFile> list(int limit, int offset, String query) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        int safeOffset = Math.max(0, offset);
        return files.list(safeLimit, safeOffset, query);
    }

    public long count() {
        return files.count();
    }

    public long usedBytes() {
        synchronized (quotaLock) {
            return usedBytes;
        }
    }

    /**
     * 按权限删除条目：主机 / can_delete_all / 上传者本人。
     * 旧版本遗留的无主条目只有主机或 can_delete_all 能删。
     */
    public void delete(String id, RequestPrincipal principal) {
        StoredFile file = files.findById(id)
                .orElseThrow(() -> ApiException.notFound("文件不存在或已过期"));
        if (!principal.canDelete(file.ownerDeviceId())) {
            throw ApiException.forbidden("只能删除自己上传的文件，如需删除他人的请让主机授予权限");
        }
        deleteInternal(id);
    }

    /** 删除条目（内部清理与已通过权限校验的调用）；物理 blob 引用归零时一并删除。 */
    public void delete(String id) {
        deleteInternal(id);
    }

    private void deleteInternal(String id) {
        FileRepository.DeleteResult result = files.delete(id);
        if (!result.found()) {
            throw ApiException.notFound("文件不存在或已过期");
        }
        if (result.blobShaToDelete() != null) {
            storage.deleteBlobQuietly(result.blobShaToDelete());
            refreshUsedBytes();
        }
        events.publish("file.deleted", java.util.Map.of("id", id));
    }

    /**
     * 定时清理：过期文件、过期剪贴板、过期会话、孤儿 .part、孤儿 blob。
     * 由 SchedulingConfig 按 jfile.cleanup-interval 周期调用，启动时也跑一次。
     * 与存储迁移互斥：物理删除与孤儿清扫走 StorageService 读锁，
     * 迁移持写锁期间它们等待，迁移完成后再对新位置生效，不会误删/漏删。
     */
    public void cleanup() {
        Instant now = Instant.now();
        try {
            for (String id : files.findExpiredIds(now, 500)) {
                try {
                    delete(id);
                } catch (ApiException ignored) {
                    // 已被并发删除，跳过
                }
            }
            clipboard.deleteExpired(now);
            sessions.deleteExpired(now);
            cleanupOrphanTempFiles(now);
            cleanupOrphanBlobs(now);
            refreshUsedBytes();
        } catch (RuntimeException e) {
            log.warn("定时清理执行失败，下个周期重试", e);
        }
    }

    private void cleanupOrphanTempFiles(Instant now) {
        Instant cutoff = now.minus(properties.getTempFileMaxAge());
        try (Stream<Path> stream = Files.list(db.tmpDir())) {
            stream.filter(p -> p.getFileName().toString().endsWith(".part"))
                    .filter(p -> isOlderThan(p, cutoff))
                    .forEach(storage::deleteTempQuietly);
        } catch (IOException e) {
            log.warn("清理孤儿临时文件失败", e);
        }
    }

    private void cleanupOrphanBlobs(Instant now) {
        Set<String> known = files.allBlobShas();
        Instant cutoff = now.minus(ORPHAN_BLOB_MIN_AGE);
        // 与存储迁移互斥：迁移复制期间不扫当前目录，避免误删刚复制/待复制的文件
        storage.withBlobsDirReadLock(() -> cleanupOrphanBlobsLocked(known, cutoff));
    }

    private void cleanupOrphanBlobsLocked(Set<String> known, Instant cutoff) {
        try (Stream<Path> stream = Files.walk(storage.blobsDir(), 3)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> !Files.isSymbolicLink(p))
                    .filter(p -> !known.contains(p.getFileName().toString()))
                    .filter(p -> isOlderThan(p, cutoff))
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                            log.info("已清理孤儿物理文件");
                        } catch (IOException e) {
                            log.warn("清理孤儿物理文件失败", e);
                        }
                    });
        } catch (IOException e) {
            log.warn("清理孤儿物理文件失败", e);
        }
    }

    private boolean isOlderThan(Path path, Instant cutoff) {
        try {
            FileTime modified = Files.getLastModifiedTime(path);
            return modified.toInstant().isBefore(cutoff);
        } catch (IOException e) {
            return false;
        }
    }

    private void refreshUsedBytes() {
        long actual = files.totalBlobBytes();
        synchronized (quotaLock) {
            usedBytes = actual;
        }
    }
}
