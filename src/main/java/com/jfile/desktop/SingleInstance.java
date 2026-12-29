package com.jfile.desktop;

import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;

/**
 * 单实例：端口探测（区分 JFile 已运行 / 被别的程序占用 / 空闲）
 * + 数据目录文件锁（换端口也开不出第二个实例共用一份数据）
 * + jfile.port 记录实际绑定端口（动态端口时被锁拦住的实例能找到现有实例）。
 */
public final class SingleInstance {

    public enum PortState {FREE, JFILE, OTHER}

    private SingleInstance() {
    }

    /** 短超时探测：校验 /auth/me 的专属标识字段 app=JFile，避免把别的服务误认成自己。 */
    public static PortState probe(int port) {
        if (port <= 0) {
            return PortState.FREE;
        }
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) URI.create(
                    "http://127.0.0.1:" + port + "/api/v2/auth/me").toURL().openConnection();
            connection.setConnectTimeout(700);
            connection.setReadTimeout(700);
            connection.setRequestProperty("X-JFile-Request", "1");
            int status = connection.getResponseCode();
            String body = readBody(connection);
            if (status == 200 && body.contains("\"app\":\"JFile\"")) {
                return PortState.JFILE;
            }
            return PortState.OTHER;
        } catch (ConnectException e) {
            return PortState.FREE;
        } catch (IOException e) {
            // 超时/重置说明有东西在监听但不是（健康的）JFile
            return PortState.OTHER;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readBody(HttpURLConnection connection) {
        try (InputStream in = connection.getInputStream()) {
            return new String(in.readNBytes(4096), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    public static Optional<InstanceLock> tryAcquire(Path dataDir) throws IOException {
        Files.createDirectories(dataDir);
        FileChannel channel = FileChannel.open(dataDir.resolve("jfile.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            FileLock lock = channel.tryLock();
            if (lock == null) {
                channel.close();
                return Optional.empty();
            }
            return Optional.of(new InstanceLock(channel, lock));
        } catch (OverlappingFileLockException e) {
            channel.close();
            return Optional.empty();
        }
    }

    public static void writePortFile(Path dataDir, int port) {
        try {
            Files.createDirectories(dataDir);
            Files.writeString(dataDir.resolve("jfile.port"), Integer.toString(port));
        } catch (IOException ignored) {
            // 端口文件只是给第二个实例指路，写失败不影响服务
        }
    }

    public static Optional<Integer> readPortFile(Path dataDir) {
        try {
            String text = Files.readString(dataDir.resolve("jfile.port")).trim();
            int port = Integer.parseInt(text);
            return port > 0 && port <= 65535 ? Optional.of(port) : Optional.empty();
        } catch (IOException | NumberFormatException e) {
            return Optional.empty();
        }
    }

    public static void deletePortFile(Path dataDir) {
        try {
            Files.deleteIfExists(dataDir.resolve("jfile.port"));
        } catch (IOException ignored) {
        }
    }

    /** 持有期间进程即唯一实例；进程退出（正常或崩溃）锁自动释放。 */
    public static final class InstanceLock implements AutoCloseable {
        private final FileChannel channel;
        private final FileLock lock;

        InstanceLock(FileChannel channel, FileLock lock) {
            this.channel = channel;
            this.lock = lock;
        }

        @Override
        public void close() {
            try {
                lock.release();
            } catch (IOException ignored) {
            }
            try {
                channel.close();
            } catch (IOException ignored) {
            }
        }
    }
}
