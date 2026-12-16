package com.jfile.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreviewPolicyTest {

    @Test
    void whitelistAllowsMediaPdfAndText() {
        assertTrue(PreviewPolicy.canInline("photo.png"));
        assertTrue(PreviewPolicy.canInline("song.mp3"));
        assertTrue(PreviewPolicy.canInline("movie.mp4"));
        assertTrue(PreviewPolicy.canInline("book.pdf"));
        assertTrue(PreviewPolicy.canInline("notes.txt"));
    }

    @Test
    void scriptableTypesNeverInline() {
        assertFalse(PreviewPolicy.canInline("evil.html"));
        assertFalse(PreviewPolicy.canInline("evil.htm"));
        assertFalse(PreviewPolicy.canInline("evil.svg"));
        assertFalse(PreviewPolicy.canInline("evil.js"));
        assertFalse(PreviewPolicy.canInline("archive.zip"));
        assertFalse(PreviewPolicy.canInline("noextension"));
    }

    @Test
    void contentTypeComesFromServerMappingOnly() {
        assertEquals("image/png", PreviewPolicy.contentTypeFor("a.png"));
        assertEquals("application/octet-stream", PreviewPolicy.contentTypeFor("a.html"));
        assertEquals("application/octet-stream", PreviewPolicy.contentTypeFor("a.svg"));
        assertEquals("text/plain; charset=utf-8", PreviewPolicy.contentTypeFor("a.md"));
    }
}
