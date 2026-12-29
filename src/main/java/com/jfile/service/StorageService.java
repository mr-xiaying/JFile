package com.jfile.service;

import com.jfile.config.AppHome;
import com.jfile.config.JFileProperties;
import com.jfile.db.Database;
import com.jfile.repository.SettingsRepository;
import com.jfile.util.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 物理存储层：内容寻址落盘 + 文件存放位置（blobs 目录）可迁移。
 *
 * <p>落盘路径只由服务端算出的 SHA-256 决定（blobs/aa/bb/&lt;sha256&gt;），
 * 原始文件名永不参与路径拼接，从根源上杜绝路径穿越与同名覆盖。
 * 读取时再用 toRealPath() 复核真实路径仍在当前 blobs 目录内。</p>
 *
 * <p>数据目录（数据库/设置）与文件存放位置拆分：迁移只搬 blobs，
 * 旧目录保留作备份不自动删除；复制校验全部通过后才切换并持久化，
 * 失败则不切换、清理本次复制的文件（回滚）。迁移期间上传的落盘提交、
 * 删除与读取解析会短暂等待，流式接收本身不受影响。</p>
 */
@Service
public class StorageService {

    private static final Logger log = LoggerFactory.getLogger(StorageService.class);
    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");
    static final String KEY_STORAGE_DIR = "storage_dir";

    private final Database db;
    private final SettingsRepository settings;
    private final AtomicReference<Path> blobsDir;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    /** 迁移结果：旧/新位置与本次实际复制的量（已存在且大小一致的跳过）。 */
    public record MigrationResult(String previousDir, String currentDir,
                                  long copiedFiles, long copiedBytes, long skippedFiles) {
    }

    @Autowired
    public StorageService(Database db, SettingsRepository settings, JFileProperties properties) {
        this.db = db;
        this.settings = settings;
        this.blobsDir = new AtomicReference<>(resolveInitialDir(settings, properties));
    }

    /** 供单元测试：只用默认位置，不读持久化设置。 */
    public StorageService(Database db) {
        this.db = db;
        this.settings = null;
        this.blobsDir = new AtomicReference<>(db.defaultBlobsDir());
    }

    private Path resolveInitialDir(SettingsRepository settings, JFileProperties properties) {
        Path configured = settings.get(KEY_STORAGE_DIR)
                .filter(v -> !v.isBlank())
                .map(Path::of)
                .orElse(properties.getStorageDir());
        if (configured == null || configured.toString().isBlank()) {
            return db.defaultBlobsDir();
        }
        Path dir = AppHome.resolve(configured);
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            // 配置的存放位置不可用时宁可启动失败，也不能悄悄切回默认目录装作文件丢了
            throw new IllegalStateException(
                    "文件存放位置不可用，请检查该目录是否存在且可写后重试", e);
        }
        log.info("JFile file storage directory: {}", dir);
        return dir;
    }

    /** 当前生效的文件存放位置（blobs 目录）。 */
    public Path blobsDir() {
        return blobsDir.get();
    }

    public Path defaultBlobsDir() {
        return db.defaultBlobsDir();
    }

    /** 当前存放位置所在磁盘的可用空间；查不到返回 -1。 */
    public long usableSpaceBytes() {
        try {
            return Files.getFileStore(blobsDir.get()).getUsableSpace();
        } catch (IOException e) {
            return -1;
        }
    }

    /** 由哈希推导 blob 路径；哈希格式非法直接拒绝，绝不拼用户输入。 */
    public Path blobPath(String sha256) {
        if (sha256 == null || !SHA256_HEX.matcher(sha256).matches()) {
            throw ApiException.badRequest("文件标识不合法");
        }
        return blobsDir.get()
                .resolve(sha256.substring(0, 2))
                .resolve(sha256.substring(2, 4))
                .resolve(sha256);
    }

    /** 新建一个上传临时文件路径（数据目录 tmp/&lt;uuid&gt;.part）。 */
    public Path newTempFile() throws IOException {
        Files.createDirectories(db.tmpDir());
        return db.tmpDir().resolve(UUID.randomUUID() + ".part");
    }

    /**
     * 把写完的临时文件原子移动到内容寻址位置。
     *
     * @return true 表示相同内容已存在（秒传去重，临时文件已删除）；false 表示新落盘
     */
    public boolean commitTempFile(Path tempFile, String sha256) throws IOException {
        lock.readLock().lock();
        try {
            Path target = blobPath(sha256);
            if (Files.isRegularFile(target) && !Files.isSymbolicLink(target)) {
                Files.deleteIfExists(tempFile);
                return true;
            }
            Files.createDirectories(target.getParent());
            try {
                Files.move(tempFile, target, StandardCopyOption.ATOMIC_MOVE);
                return false;
            } catch (AtomicMoveNotSupportedException e) {
                // 跨文件系统等场景不支持原子移动时退回普通移动（仍不覆盖已有文件）
                try {
                    Files.move(tempFile, target);
                    return false;
                } catch (FileAlreadyExistsException exists) {
                    Files.deleteIfExists(tempFile);
                    return true;
                }
            } catch (FileAlreadyExistsException e) {
                // 并发上传相同内容：别人先落盘了，本份直接去重
                Files.deleteIfExists(tempFile);
                return true;
            }
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * 解析可安全读取的 blob 真实路径：
     * 拒绝符号链接，并用 toRealPath() 复核真实位置仍在当前 blobs 目录内。
     */
    public Path resolveBlobForRead(String sha256) {
        lock.readLock().lock();
        try {
            Path path = blobPath(sha256);
            try {
                if (Files.isSymbolicLink(path) || !Files.isRegularFile(path)) {
                    throw ApiException.notFound("文件内容不存在或已过期");
                }
                Path real = path.toRealPath();
                Path blobsReal = blobsDir.get().toRealPath();
                if (!real.startsWith(blobsReal)) {
                    log.warn("拦截到逃出 blobs 目录的路径访问");
                    throw ApiException.forbidden("禁止访问该文件");
                }
                return real;
            } catch (IOException e) {
                throw ApiException.notFound("文件内容不存在或已过期");
            }
        } finally {
            lock.readLock().unlock();
        }
    }

    /** 删除物理 blob（引用计数归零后调用）；失败只记日志，孤儿清扫会兜底。 */
    public void deleteBlobQuietly(String sha256) {
        lock.readLock().lock();
        try {
            Files.deleteIfExists(blobPath(sha256));
        } catch (IOException | RuntimeException e) {
            log.warn("删除物理文件失败，等待孤儿清扫处理", e);
        } finally {
            lock.readLock().unlock();
        }
    }

    public void deleteTempQuietly(Path tempFile) {
        if (tempFile == null) {
            return;
        }
        try {
            Files.deleteIfExists(tempFile);
        } catch (IOException e) {
            log.warn("删除上传临时文件失败，等待定时清理", e);
        }
    }

    /** 孤儿清扫等需要遍历当前 blobs 目录的操作，在读锁内执行。 */
    public void withBlobsDirReadLock(Runnable body) {
        lock.readLock().lock();
        try {
            body.run();
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * 把文件存放位置迁移到新目录：校验 → 创建 → 复制并逐个校验大小 →
     * 持久化设置 → 切换。任一步失败都不切换（回滚），旧目录原样保留作备份。
     *
     * @param rawPath 用户输入的新位置，必须是绝对路径；不存在会自动创建
     */
    public MigrationResult migrateTo(String rawPath) {
        Path target = validateTarget(rawPath);
        lock.writeLock().lock();
        try {
            Path current = blobsDir.get();
            // 防套娃按真实路径比：目标还不存在时解析已存在的祖先（junction/符号链接父级也逃不过），
            // 盘符大小写、中文路径、跨盘都走同一套 Path 语义
            Path canonicalTarget = canonical(target);
            Path canonicalCurrent = canonical(current);
            if (canonicalTarget.equals(canonicalCurrent)) {
                return new MigrationResult(current.toString(), current.toString(), 0, 0, 0);
            }
            if (canonicalTarget.startsWith(canonicalCurrent)
                    || canonicalCurrent.startsWith(canonicalTarget)) {
                throw ApiException.badRequest("新位置不能建在当前存放位置里面，也不能是它的上级目录");
            }
            target = canonicalTarget;
            prepareTarget(target);

            List<Path> sourceFiles = listBlobFiles(current);
            long totalBytes = 0;
            for (Path source : sourceFiles) {
                totalBytes += sizeOf(source);
            }
            long usable = usableSpaceOf(target);
            if (usable >= 0 && usable < totalBytes) {
                throw ApiException.quotaExceeded("目标磁盘可用空间不足，无法迁移全部文件");
            }

            List<Path> copiedThisRun = new ArrayList<>();
            long copiedFiles = 0;
            long copiedBytes = 0;
            long skippedFiles = 0;
            try {
                for (Path source : sourceFiles) {
                    Path relative = current.relativize(source);
                    Path destination = target.resolve(relative);
                    long size = sizeOf(source);
                    if (Files.isRegularFile(destination) && !Files.isSymbolicLink(destination)) {
                        if (Files.size(destination) != size) {
                            throw ApiException.badRequest(
                                    "目标位置已有同名但大小不同的文件，为避免覆盖已取消迁移");
                        }
                        skippedFiles++;
                        continue;
                    }
                    if (Files.exists(destination)) {
                        throw ApiException.badRequest("目标位置已有冲突的同名条目，已取消迁移");
                    }
                    Files.createDirectories(destination.getParent());
                    Path staging = destination.resolveSibling(
                            destination.getFileName() + ".migrating-" + UUID.randomUUID());
                    try {
                        Files.copy(source, staging);
                        if (Files.size(staging) != size) {
                            throw new IOException("复制后大小校验不一致");
                        }
                        Files.move(staging, destination);
                    } finally {
                        Files.deleteIfExists(staging);
                    }
                    copiedThisRun.add(destination);
                    copiedFiles++;
                    copiedBytes += size;
                }
                // 全部复制校验通过后才持久化 + 切换；持久化失败同样回滚
                if (settings != null) {
                    settings.put(KEY_STORAGE_DIR, target.toString());
                }
            } catch (IOException e) {
                rollbackCopied(copiedThisRun);
                log.warn("文件存放位置迁移失败，已回滚，继续使用原位置", e);
                throw ApiException.badRequest("迁移失败，已保留原位置不变，请检查目标目录权限与空间后重试");
            } catch (RuntimeException e) {
                rollbackCopied(copiedThisRun);
                throw e;
            }
            blobsDir.set(target);
            log.info("文件存放位置已迁移: {} -> {}（复制 {} 个文件，旧目录保留作备份）",
                    current, target, copiedFiles);
            return new MigrationResult(current.toString(), target.toString(),
                    copiedFiles, copiedBytes, skippedFiles);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * 真实路径规范化：已存在的部分用 toRealPath 解析符号链接/junction 与盘符大小写，
     * 还不存在的尾部（目标目录待创建）逐段拼回。防套娃校验据此比较，
     * 目标不存在、中文路径、跨盘都不受影响。
     */
    static Path canonical(Path path) {
        Path absolute = path.toAbsolutePath().normalize();
        Path existing = absolute;
        java.util.Deque<Path> tail = new java.util.ArrayDeque<>();
        while (existing != null && !Files.exists(existing)) {
            tail.push(existing.getFileName());
            existing = existing.getParent();
        }
        if (existing == null) {
            return absolute;
        }
        try {
            Path real = existing.toRealPath();
            while (!tail.isEmpty()) {
                real = real.resolve(tail.pop());
            }
            return real.normalize();
        } catch (IOException e) {
            return absolute;
        }
    }

    private Path validateTarget(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw ApiException.badRequest("请填写新的文件存放位置");
        }
        Path target;
        try {
            target = Path.of(rawPath.trim());
        } catch (InvalidPathException e) {
            throw ApiException.badRequest("路径格式不合法，请填写完整的绝对路径");
        }
        if (!target.isAbsolute()) {
            throw ApiException.badRequest("请填写绝对路径，例如 D:\\JFileFiles 或 /data/jfile-files");
        }
        target = target.normalize();
        if (target.getParent() == null || target.getNameCount() == 0) {
            // 本地盘根（C:\）与 UNC 共享根（\\server\share）都拒绝
            throw ApiException.badRequest("不能直接把磁盘根目录设为存放位置，请建一个子文件夹");
        }
        Path canonicalTarget = canonical(target);
        if (canonicalTarget.equals(canonical(db.dataDir()))
                || canonicalTarget.startsWith(canonical(db.tmpDir()))) {
            throw ApiException.badRequest("新位置不能是数据目录本身或临时目录，请换一个文件夹");
        }
        if (Files.isSymbolicLink(target)) {
            throw ApiException.badRequest("新位置不能是符号链接，请填写真实文件夹路径");
        }
        if (Files.exists(target) && !Files.isDirectory(target)) {
            throw ApiException.badRequest("该路径已存在且不是文件夹，请换一个位置");
        }
        return target;
    }

    /** 创建目标目录并用探针文件验证可写。 */
    private void prepareTarget(Path target) {
        try {
            Files.createDirectories(target);
            Path probe = target.resolve(".jfile-write-probe-" + UUID.randomUUID());
            try {
                Files.writeString(probe, "ok");
            } finally {
                Files.deleteIfExists(probe);
            }
        } catch (IOException e) {
            throw ApiException.badRequest("无法在该位置创建或写入文件夹，请检查路径与权限");
        }
    }

    private List<Path> listBlobFiles(Path current) {
        if (!Files.isDirectory(current)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.walk(current, 3)) {
            return stream
                    .filter(p -> Files.isRegularFile(p) && !Files.isSymbolicLink(p))
                    .filter(p -> SHA256_HEX.matcher(p.getFileName().toString()).matches())
                    .toList();
        } catch (IOException e) {
            throw ApiException.badRequest("读取当前存放位置失败，已取消迁移");
        }
    }

    private long sizeOf(Path path) {
        try {
            return Files.size(path);
        } catch (IOException e) {
            throw ApiException.badRequest("读取当前存放位置失败，已取消迁移");
        }
    }

    private long usableSpaceOf(Path target) {
        try {
            return Files.getFileStore(target).getUsableSpace();
        } catch (IOException e) {
            return -1;
        }
    }

    private void rollbackCopied(List<Path> copiedThisRun) {
        for (Path copied : copiedThisRun) {
            try {
                Files.deleteIfExists(copied);
            } catch (IOException e) {
                log.warn("迁移回滚时清理已复制文件失败", e);
            }
        }
    }
}
