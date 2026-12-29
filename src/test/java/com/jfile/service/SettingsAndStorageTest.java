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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsAndStorageTest {

    @TempDir
    Path tempDir;

    private Database db;
    private JFileProperties properties;
    private SettingsRepository settings;
    private StorageService storage;
    private RuntimeConfig runtimeConfig;
    private FileService fileService;

    @BeforeEach
    void setUp() {
        properties = new JFileProperties();
        properties.setDataDir(tempDir.resolve("data"));
        properties.setMaxFileSize(DataSize.ofMegabytes(1));
        properties.setTotalQuota(DataSize.ofMegabytes(2));
        db = new Database(properties.getDataDir());
        settings = new SettingsRepository(db);
        storage = new StorageService(db, settings, properties);
        runtimeConfig = new RuntimeConfig(properties, settings);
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
    void zeroLimitsMeanUnlimited() throws IOException {
        runtimeConfig.update(0L, 0L, null);
        byte[] big = new byte[1536 * 1024]; // 超过原来的 1MB 单文件 / 接近 2MB 总量
        FileService.UploadResult result = upload("big.bin", big);
        assertEquals(big.length, result.file().size());
        assertEquals(big.length, fileService.usedBytes());
    }

    @Test
    void maxFileSizeCannotExceedTotalQuota() {
        ApiException ex = assertThrows(ApiException.class,
                () -> runtimeConfig.update(3L * 1024 * 1024, 2L * 1024 * 1024, null));
        assertEquals("BAD_REQUEST", ex.getCode());
        // 校验失败不落盘：原值保持
        assertEquals(DataSize.ofMegabytes(1).toBytes(), runtimeConfig.maxFileSizeBytes());
        assertThrows(ApiException.class, () -> runtimeConfig.update(-1L, null, null));
    }

    @Test
    void loweringQuotaBelowUsedBlocksNewUploadsButKeepsFiles() throws IOException {
        upload("a.bin", new byte[1024 * 1024]);
        runtimeConfig.update(512L * 1024, 512L * 1024, null); // 调到已用以下：允许保存
        ApiException ex = assertThrows(ApiException.class,
                () -> upload("b.bin", "x".getBytes(StandardCharsets.UTF_8)));
        assertEquals("QUOTA_EXCEEDED", ex.getCode());
        assertEquals(1, fileService.count());
    }

    @Test
    void migrationCopiesBlobsKeepsBackupAndPersists() throws IOException {
        FileService.UploadResult first = upload("a.txt", "hello".getBytes(StandardCharsets.UTF_8));
        Path oldBlob = storage.blobPath(first.file().sha256());
        Path target = tempDir.resolve("new-storage"); // 不存在，迁移时自动创建

        StorageService.MigrationResult result = storage.migrateTo(target.toString());

        assertEquals(1, result.copiedFiles());
        assertEquals(target, storage.blobsDir());
        assertTrue(Files.isRegularFile(oldBlob), "旧目录保留作备份");
        Path newBlob = storage.blobPath(first.file().sha256());
        assertTrue(newBlob.startsWith(target));
        assertEquals("hello", Files.readString(storage.resolveBlobForRead(first.file().sha256())));

        // 持久化：重建 StorageService（模拟重启）仍指向新位置
        StorageService restarted = new StorageService(db, settings, properties);
        assertEquals(target, restarted.blobsDir());

        // 迁移后新上传落到新位置
        FileService.UploadResult second = upload("b.txt", "world".getBytes(StandardCharsets.UTF_8));
        assertTrue(storage.blobPath(second.file().sha256()).startsWith(target));
    }

    @Test
    void migrationRejectsIllegalPaths() {
        assertThrows(ApiException.class, () -> storage.migrateTo("relative/path"));
        assertThrows(ApiException.class, () -> storage.migrateTo(tempDir.getRoot().toString()));
        assertThrows(ApiException.class,
                () -> storage.migrateTo(storage.blobsDir().resolve("inner").toString()));
        assertThrows(ApiException.class, () -> storage.migrateTo(db.dataDir().toString()));
        assertThrows(ApiException.class, () -> storage.migrateTo("  "));
    }

    @Test
    void migrationToChinesePathThatDoesNotExistYet() throws IOException {
        upload("a.txt", "hello".getBytes(StandardCharsets.UTF_8));
        Path target = tempDir.resolve("中文存放目录").resolve("子目录");
        storage.migrateTo(target.toString());
        assertEquals(target, storage.blobsDir());
        assertEquals("hello", Files.readString(
                storage.resolveBlobForRead(fileService.list(1, 0, null).get(0).sha256())));
    }

    @Test
    void migrationRejectsNestingThroughSymlinkedParent() throws IOException {
        upload("a.txt", "hello".getBytes(StandardCharsets.UTF_8));
        Path link = tempDir.resolve("link-to-blobs");
        try {
            Files.createSymbolicLink(link, storage.blobsDir());
        } catch (IOException | UnsupportedOperationException e) {
            Assumptions.abort("当前环境不允许创建符号链接，跳过");
        }
        // 字面上不在当前目录里，但真实路径是当前目录的子目录，必须拒绝
        assertThrows(ApiException.class,
                () -> storage.migrateTo(link.resolve("inner").toString()));
    }

    @Test
    void migrationConflictRollsBackAndKeepsCurrentDir() throws IOException {
        FileService.UploadResult first = upload("a.txt", "hello".getBytes(StandardCharsets.UTF_8));
        Path current = storage.blobsDir();
        Path target = tempDir.resolve("conflict-storage");
        // 在目标位置预置同名但大小不同的文件，迁移必须拒绝且不切换
        Path conflict = target
                .resolve(first.file().sha256().substring(0, 2))
                .resolve(first.file().sha256().substring(2, 4))
                .resolve(first.file().sha256());
        Files.createDirectories(conflict.getParent());
        Files.writeString(conflict, "different-size-content");

        assertThrows(ApiException.class, () -> storage.migrateTo(target.toString()));
        assertEquals(current, storage.blobsDir());
        assertEquals("hello", Files.readString(storage.resolveBlobForRead(first.file().sha256())));
    }
}
