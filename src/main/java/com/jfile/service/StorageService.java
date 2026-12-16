package com.jfile.service;

import com.jfile.db.Database;
import com.jfile.util.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 物理存储层：内容寻址落盘。
 *
 * <p>落盘路径只由服务端算出的 SHA-256 决定（blobs/aa/bb/&lt;sha256&gt;），
 * 原始文件名永不参与路径拼接，从根源上杜绝路径穿越与同名覆盖。
 * 读取时再用 toRealPath() 复核真实路径仍在 blobs/ 内，符号链接也逃不出去。</p>
 */
@Service
public class StorageService {

    private static final Logger log = LoggerFactory.getLogger(StorageService.class);
    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");

    private final Database db;

    public StorageService(Database db) {
        this.db = db;
    }

    /** 由哈希推导 blob 路径；哈希格式非法直接拒绝，绝不拼用户输入。 */
    public Path blobPath(String sha256) {
        if (sha256 == null || !SHA256_HEX.matcher(sha256).matches()) {
            throw ApiException.badRequest("文件标识不合法");
        }
        return db.blobsDir()
                .resolve(sha256.substring(0, 2))
                .resolve(sha256.substring(2, 4))
                .resolve(sha256);
    }

    /** 新建一个上传临时文件路径（tmp/&lt;uuid&gt;.part）。 */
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
    }

    /**
     * 解析可安全读取的 blob 真实路径：
     * 拒绝符号链接，并用 toRealPath() 复核真实位置仍在 blobs/ 目录内。
     */
    public Path resolveBlobForRead(String sha256) {
        Path path = blobPath(sha256);
        try {
            if (Files.isSymbolicLink(path) || !Files.isRegularFile(path)) {
                throw ApiException.notFound("文件内容不存在或已过期");
            }
            Path real = path.toRealPath();
            Path blobsReal = db.blobsDir().toRealPath();
            if (!real.startsWith(blobsReal)) {
                log.warn("拦截到逃出 blobs 目录的路径访问");
                throw ApiException.forbidden("禁止访问该文件");
            }
            return real;
        } catch (IOException e) {
            throw ApiException.notFound("文件内容不存在或已过期");
        }
    }

    /** 删除物理 blob（引用计数归零后调用）；失败只记日志，孤儿清扫会兜底。 */
    public void deleteBlobQuietly(String sha256) {
        try {
            Files.deleteIfExists(blobPath(sha256));
        } catch (IOException | RuntimeException e) {
            log.warn("删除物理文件失败，等待孤儿清扫处理", e);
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
}
