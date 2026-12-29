package com.jfile.service;

import com.jfile.config.JFileProperties;
import com.jfile.db.Database;
import com.jfile.repository.ClipboardRepository;
import com.jfile.repository.FileRepository;
import com.jfile.repository.SessionRepository;
import com.jfile.repository.SettingsRepository;
import com.jfile.util.ApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileServiceTest {

    @TempDir
    Path tempDir;

    private Database db;
    private StorageService storage;
    private FileService fileService;

    @BeforeEach
    void setUp() {
        JFileProperties properties = new JFileProperties();
        properties.setDataDir(tempDir);
        properties.setMaxFileSize(DataSize.ofMegabytes(1));
        properties.setTotalQuota(DataSize.ofMegabytes(2));
        db = new Database(tempDir);
        storage = new StorageService(db);
        RuntimeConfig runtimeConfig = new RuntimeConfig(properties, new SettingsRepository(db));
        fileService = new FileService(db, properties, runtimeConfig, storage,
                new FileRepository(db), new ClipboardRepository(db),
                new SessionRepository(db), new EventService());
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    private FileService.UploadResult upload(String name, byte[] content) throws IOException {
        return fileService.upload(new ByteArrayInputStream(content), name, "测试设备", null, content.length);
    }

    @Test
    void uploadDeduplicatesSameContentAndRefCounts() throws IOException {
        byte[] content = "hello jfile".getBytes(StandardCharsets.UTF_8);
        FileService.UploadResult first = upload("a.txt", content);
        FileService.UploadResult second = upload("b.txt", content);

        assertFalse(first.deduplicated());
        assertTrue(second.deduplicated());
        assertEquals(first.file().sha256(), second.file().sha256());
        // 物理占用只算一份
        assertEquals(content.length, fileService.usedBytes());

        Path blob = storage.blobPath(first.file().sha256());
        assertTrue(Files.isRegularFile(blob));
        assertEquals("hello jfile", Files.readString(blob));

        fileService.delete(first.file().id());
        assertTrue(Files.isRegularFile(blob), "还有引用时物理文件不能删");
        fileService.delete(second.file().id());
        assertFalse(Files.exists(blob), "引用归零后物理文件应删除");
        assertEquals(0, fileService.usedBytes());
    }

    @Test
    void zeroByteFileIsAllowed() throws IOException {
        FileService.UploadResult result = upload("empty.bin", new byte[0]);
        assertEquals(0, result.file().size());
        // 空内容的 SHA-256 是固定值
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                result.file().sha256());
    }

    @Test
    void traversalNameIsSanitizedAndStoredByHash() throws IOException {
        FileService.UploadResult result = upload("../../evil.txt",
                "x".getBytes(StandardCharsets.UTF_8));
        assertEquals("evil.txt", result.file().name());
        Path blob = storage.resolveBlobForRead(result.file().sha256());
        assertTrue(blob.startsWith(storage.blobsDir().toRealPath()));
    }

    @Test
    void maxFileSizeAndQuotaAreEnforced() {
        byte[] tooBig = new byte[1024 * 1024 + 1];
        assertThrows(ApiException.class, () -> upload("big.bin", tooBig));

        // 配额 2MB：传满两份不同内容后第三份应被拒
        byte[] oneMb = new byte[1024 * 1024];
        byte[] anotherMb = new byte[1024 * 1024];
        anotherMb[0] = 1;
        try {
            upload("1.bin", oneMb);
            upload("2.bin", anotherMb);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        ApiException ex = assertThrows(ApiException.class,
                () -> upload("3.bin", "overflow".getBytes(StandardCharsets.UTF_8)));
        assertEquals("QUOTA_EXCEEDED", ex.getCode());
    }

    @Test
    void expiredFilesAndOrphanTempFilesAreCleaned() throws Exception {
        FileService.UploadResult result = upload("old.txt",
                "old".getBytes(StandardCharsets.UTF_8));
        // 直接把过期时间改到过去，模拟 TTL 到期
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "UPDATE files SET expires_at = ? WHERE id = ?")) {
                ps.setLong(1, Instant.now().minus(1, ChronoUnit.HOURS).toEpochMilli());
                ps.setString(2, result.file().id());
                ps.executeUpdate();
            }
        }
        Path orphanPart = db.tmpDir().resolve("orphan.part");
        Files.writeString(orphanPart, "partial");
        Files.setLastModifiedTime(orphanPart,
                FileTime.from(Instant.now().minus(2, ChronoUnit.DAYS)));

        fileService.cleanup();

        assertEquals(0, fileService.count());
        assertFalse(Files.exists(orphanPart));
        assertFalse(Files.exists(storage.blobPath(result.file().sha256())));
    }

    @Test
    void symlinkEscapeIsRejectedOnRead() throws IOException {
        Path outside = tempDir.resolve("outside-secret.txt");
        Files.writeString(outside, "secret");
        String fakeSha = "a".repeat(64);
        Path blob = storage.blobPath(fakeSha);
        Files.createDirectories(blob.getParent());
        try {
            Files.createSymbolicLink(blob, outside);
        } catch (IOException | UnsupportedOperationException e) {
            Assumptions.abort("当前环境不允许创建符号链接，跳过");
        }
        assertThrows(ApiException.class, () -> storage.resolveBlobForRead(fakeSha));
    }
}
