package com.jfile.desktop;

import com.jfile.config.JFileProperties;
import com.jfile.db.Database;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DesktopLauncherTest {

    @TempDir
    Path tempDir;

    @Test
    void launchOptionsParseArgsAndEnv() {
        LaunchOptions defaults = LaunchOptions.parse(new String[0], Map.of());
        assertEquals(8080, defaults.port());
        assertTrue(defaults.openBrowser());
        assertTrue(defaults.desktopEnabled());
        assertTrue(defaults.dataDir().isAbsolute());
        assertEquals(defaults.dataDir().resolve("logs").resolve("jfile.log"), defaults.logFile());

        LaunchOptions custom = LaunchOptions.parse(new String[]{
                "--server.port=9000",
                "--jfile.data-dir=" + tempDir.resolve("数据"),
                "--jfile.open-browser=false",
                "--jfile.desktop-enabled=false"}, Map.of());
        assertEquals(9000, custom.port());
        assertEquals(tempDir.resolve("数据"), custom.dataDir());
        assertFalse(custom.openBrowser());
        assertFalse(custom.desktopEnabled());
        assertEquals("http://localhost:9000", custom.localUrl());

        LaunchOptions fromEnv = LaunchOptions.parse(new String[0],
                Map.of("SERVER_PORT", "18080", "JFILE_DATA_DIR", tempDir.toString()));
        assertEquals(18080, fromEnv.port());
        assertEquals(tempDir, fromEnv.dataDir());
    }

    @Test
    void probeDistinguishesFreeJFileAndOther() throws IOException {
        int freePort;
        try (ServerSocket socket = new ServerSocket(0)) {
            freePort = socket.getLocalPort();
        }
        assertEquals(SingleInstance.PortState.FREE, SingleInstance.probe(freePort));

        HttpServer jfile = startServer("{\"app\":\"JFile\",\"authEnabled\":true}");
        try {
            assertEquals(SingleInstance.PortState.JFILE,
                    SingleInstance.probe(jfile.getAddress().getPort()));
        } finally {
            jfile.stop(0);
        }

        HttpServer other = startServer("{\"hello\":\"world\"}");
        try {
            assertEquals(SingleInstance.PortState.OTHER,
                    SingleInstance.probe(other.getAddress().getPort()));
        } finally {
            other.stop(0);
        }
    }

    private HttpServer startServer(String body) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v2/auth/me", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        return server;
    }

    @Test
    void dataDirLockBlocksSecondInstanceAndPortFileRoundTrips() throws IOException {
        Optional<SingleInstance.InstanceLock> first = SingleInstance.tryAcquire(tempDir);
        assertTrue(first.isPresent());
        try {
            assertTrue(SingleInstance.tryAcquire(tempDir).isEmpty());
            SingleInstance.writePortFile(tempDir, 18080);
            assertEquals(Optional.of(18080), SingleInstance.readPortFile(tempDir));
        } finally {
            first.get().close();
        }
        Optional<SingleInstance.InstanceLock> again = SingleInstance.tryAcquire(tempDir);
        assertTrue(again.isPresent());
        again.get().close();
        SingleInstance.deletePortFile(tempDir);
        assertTrue(SingleInstance.readPortFile(tempDir).isEmpty());
    }

    @Test
    void shortcutScriptQuotesSpacesChineseAndQuotes() {
        String script = ShortcutService.powerShellScript(
                Path.of("C:\\Program Files\\Java\\bin\\javaw.exe"),
                Path.of("D:\\我的 程序\\JFile-2.1.0.jar"),
                Path.of("D:\\我的 程序"),
                Path.of("D:\\我的 程序\\jfile.ico"));
        assertTrue(script.contains("'C:\\Program Files\\Java\\bin\\javaw.exe'"));
        assertTrue(script.contains("-jar \"D:\\我的 程序\\JFile-2.1.0.jar\""));
        assertTrue(script.contains("GetFolderPath('Desktop')"));
        assertEquals("'a''b'", ShortcutService.psQuote("a'b"));
        // 图标文件名带内容哈希，换图标即换路径，绕开 Windows 图标缓存
        assertEquals(ShortcutService.contentHash(new byte[]{1, 2, 3}),
                ShortcutService.contentHash(new byte[]{1, 2, 3}));
        assertTrue(!ShortcutService.contentHash(new byte[]{1, 2, 3})
                .equals(ShortcutService.contentHash(new byte[]{4, 5, 6})));
    }

    @Test
    void embeddedIconsDecode() throws IOException {
        byte[] ico = IconResources.icoBytes();
        assertTrue(ico.length > 100);
        // ICO 头：reserved=0, type=1
        assertEquals(0, ico[0]);
        assertEquals(1, ico[2]);
        assertEquals(256, IconResources.trayImage().getWidth(null));
    }

    @Test
    void desktopServiceDegradesQuietlyWhenHeadless() throws IOException {
        JFileProperties properties = new JFileProperties();
        properties.setDesktopEnabled(true);
        properties.setOpenBrowser(false);
        Database db = new Database(tempDir.resolve("data"));
        try {
            DesktopService service = new DesktopService(properties, db, new ShortcutService(), null);
            // 无头 CI 里托盘安装应静默跳过，不抛异常
            service.onReady(null);
            assertEquals("http://localhost:8080", service.localUrl());
        } finally {
            db.close();
        }
    }
}
