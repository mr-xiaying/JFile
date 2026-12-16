package com.jfile.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileNamesTest {

    @Test
    void sanitizeStripsPathTraversal() {
        assertEquals("passwd", FileNames.sanitize("../../etc/passwd"));
        assertEquals("evil.txt", FileNames.sanitize("..\\..\\evil.txt"));
        assertEquals("unnamed", FileNames.sanitize(".."));
        assertEquals("unnamed", FileNames.sanitize(""));
        assertEquals("unnamed", FileNames.sanitize(null));
    }

    @Test
    void sanitizeHandlesWindowsReservedAndIllegalChars() {
        assertEquals("_CON.txt", FileNames.sanitize("CON.txt"));
        assertEquals("_nul", FileNames.sanitize("nul"));
        assertEquals("a_b_c_.txt", FileNames.sanitize("a<b>c?.txt"));
        assertEquals("name", FileNames.sanitize("name...  "));
    }

    @Test
    void sanitizeKeepsChineseAndTruncatesLongNames() {
        assertEquals("地心游记.pdf", FileNames.sanitize("地心游记.pdf"));
        String longName = "长".repeat(200) + ".txt";
        String sanitized = FileNames.sanitize(longName);
        assertTrue(sanitized.endsWith(".txt"));
        assertTrue(sanitized.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 200);
    }

    @Test
    void contentDispositionIsRfc5987() {
        String header = FileNames.contentDisposition(false, "地心游记.pdf");
        assertTrue(header.startsWith("attachment; filename=\""));
        assertTrue(header.contains("filename*=UTF-8''"));
        // “地” 的 UTF-8 百分号编码
        assertTrue(header.contains("%E5%9C%B0"));
        assertFalse(header.contains("地心游记.pdf\";"));
    }

    @Test
    void extensionParsing() {
        assertEquals("png", FileNames.extension("Photo.PNG"));
        assertEquals("", FileNames.extension("README"));
        assertEquals("", FileNames.extension(".gitignore"));
        assertEquals("", FileNames.extension("trailing."));
    }
}
