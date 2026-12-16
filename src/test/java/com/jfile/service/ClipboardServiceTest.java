package com.jfile.service;

import com.jfile.config.JFileProperties;
import com.jfile.db.Database;
import com.jfile.model.ClipboardItem;
import com.jfile.repository.ClipboardRepository;
import com.jfile.repository.FileRepository;
import com.jfile.repository.SessionRepository;
import com.jfile.repository.SettingsRepository;
import com.jfile.util.ApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ClipboardServiceTest {

    @TempDir
    Path tempDir;

    private Database db;
    private FileService fileService;
    private ClipboardService clipboardService;

    @BeforeEach
    void setUp() {
        JFileProperties properties = new JFileProperties();
        properties.setDataDir(tempDir);
        db = new Database(tempDir);
        RuntimeConfig runtimeConfig = new RuntimeConfig(properties, new SettingsRepository(db));
        fileService = new FileService(db, properties, runtimeConfig, new StorageService(db),
                new FileRepository(db), new ClipboardRepository(db),
                new SessionRepository(db), new EventService());
        clipboardService = new ClipboardService(new ClipboardRepository(db),
                fileService, runtimeConfig, new EventService());
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    @Test
    void listRecentDefaultsToTwentyNewestFirst() {
        for (int i = 0; i < 25; i++) {
            clipboardService.addText("msg-" + i, "手机");
        }
        List<ClipboardItem> recent = clipboardService.listRecent(null);
        assertEquals(20, recent.size());
        assertEquals("msg-24", recent.get(0).content());
    }

    @Test
    void deleteAndClearWork() {
        ClipboardItem item = clipboardService.addText("hello", "电脑");
        clipboardService.delete(item.id());
        assertEquals(0, clipboardService.listRecent(null).size());
        assertThrows(ApiException.class, () -> clipboardService.delete(item.id()));

        clipboardService.addText("a", "电脑");
        clipboardService.addText("b", "电脑");
        assertEquals(2, clipboardService.clearAll());
    }

    @Test
    void imageClipboardRequiresImageFile() throws IOException {
        byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G'};
        FileService.UploadResult image = fileService.upload(
                new ByteArrayInputStream(png), "shot.png", "手机", null, png.length);
        ClipboardItem item = clipboardService.addImage(image.file().id(), "手机");
        assertEquals("image", item.type());
        assertEquals(image.file().id(), item.fileId());

        byte[] text = "not image".getBytes(StandardCharsets.UTF_8);
        FileService.UploadResult txt = fileService.upload(
                new ByteArrayInputStream(text), "note.txt", "手机", null, text.length);
        assertThrows(ApiException.class,
                () -> clipboardService.addImage(txt.file().id(), "手机"));
    }

    @Test
    void blankOrOversizedTextRejected() {
        assertThrows(ApiException.class, () -> clipboardService.addText("  ", "手机"));
        assertThrows(ApiException.class,
                () -> clipboardService.addText("x".repeat(ClipboardService.MAX_TEXT_LENGTH + 1), "手机"));
    }
}
