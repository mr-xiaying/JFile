package com.jfile.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URL;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AppHomeTest {

    @TempDir
    Path tempDir;

    @Test
    void relativePathResolvesAgainstAppHomeNotWorkingDir() {
        Path appHome = tempDir.resolve("program");
        assertEquals(appHome.resolve("jfile-data"),
                AppHome.resolve(Path.of("./jfile-data"), appHome));
        assertEquals(appHome.resolve("data"),
                AppHome.resolve(Path.of("data"), appHome));
    }

    @Test
    void absolutePathIsKeptAsIs() {
        Path absolute = tempDir.resolve("elsewhere").resolve("jfile-data");
        assertEquals(absolute, AppHome.resolve(absolute, tempDir.resolve("program")));
    }

    @Test
    void nestedFatJarLocationYieldsJarFilePath() throws Exception {
        URL location = new URL("jar:file:/D:/MyProgramJFile/JFile/JFile-2.1.0.jar!/BOOT-INF/classes!/");
        Path source = AppHome.sourcePath(location);
        assertEquals("JFile-2.1.0.jar", source.getFileName().toString());
        assertEquals("JFile", source.getParent().getFileName().toString());
    }
}
