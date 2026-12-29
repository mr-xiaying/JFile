package com.jfile.db;

import com.jfile.config.AppHome;
import com.jfile.config.JFileProperties;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * SQLite 数据库与数据目录的统一入口。
 *
 * <p>单机局域网场景下采用「单连接 + 全局锁」：所有元数据操作串行执行，
 * 彻底避开 SQLite 的 SQLITE_BUSY 写冲突；耗时的文件流传输不持有这把锁，
 * 只在最后写元数据的瞬间短暂占用，对吞吐没有影响。</p>
 *
 * <p>目录布局（数据目录与文件存放位置拆分，v2.1）：
 * <pre>
 * dataDir/                      默认程序旁 ./jfile-data
 * ├── blobs/aa/bb/&lt;sha256&gt;   默认文件存放位置（可在设置里迁移到别处）
 * ├── tmp/&lt;uploadId&gt;.part     上传临时文件
 * └── jfile.db                  SQLite 元数据（设置、设备权限都在这里）
 * </pre>
 */
@Component
public class Database {

    private static final Logger log = LoggerFactory.getLogger(Database.class);

    private final Path dataDir;
    private final Path defaultBlobsDir;
    private final Path tmpDir;
    private final Connection connection;
    private final Object lock = new Object();

    @FunctionalInterface
    public interface SqlRunnable {
        void run() throws SQLException;
    }

    @FunctionalInterface
    public interface SqlSupplier<T> {
        T get() throws SQLException;
    }

    /**
     * Spring 注入入口。本类有两个构造器，必须用 @Autowired 明确指定，
     * 否则 Spring 会退回去找无参构造器并抛 NoSuchMethodException。
     */
    @Autowired
    public Database(JFileProperties properties) {
        this(properties.getDataDir());
    }

    /** 供单元测试直接指定临时数据目录。 */
    public Database(Path dataDir) {
        try {
            // 相对路径按程序（JAR）所在目录解析，不按当前工作目录，避免启动目录不同数据乱落
            this.dataDir = AppHome.resolve(dataDir);
            this.defaultBlobsDir = this.dataDir.resolve("blobs");
            this.tmpDir = this.dataDir.resolve("tmp");
            Files.createDirectories(defaultBlobsDir);
            Files.createDirectories(tmpDir);
            Path dbFile = this.dataDir.resolve("jfile.db");
            this.connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
            initSchema();
            log.info("JFile data directory ready: {}", this.dataDir);
        } catch (IOException | SQLException e) {
            throw new IllegalStateException("初始化 JFile 数据目录失败，请检查目录权限后重试", e);
        }
    }

    private void initSchema() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA journal_mode=WAL");
            st.execute("PRAGMA busy_timeout=5000");
            st.execute("PRAGMA foreign_keys=ON");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS blobs (
                        sha256     TEXT PRIMARY KEY,
                        size       INTEGER NOT NULL,
                        ref_count  INTEGER NOT NULL DEFAULT 0,
                        created_at INTEGER NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS files (
                        id           TEXT PRIMARY KEY,
                        name         TEXT NOT NULL,
                        sha256       TEXT NOT NULL REFERENCES blobs(sha256),
                        size         INTEGER NOT NULL,
                        content_type TEXT NOT NULL,
                        uploader     TEXT,
                        created_at   INTEGER NOT NULL,
                        expires_at   INTEGER
                    )""");
            st.execute("CREATE INDEX IF NOT EXISTS idx_files_expires ON files(expires_at)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_files_created ON files(created_at DESC)");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS clipboard (
                        id         TEXT PRIMARY KEY,
                        type       TEXT NOT NULL,
                        content    TEXT,
                        file_id    TEXT,
                        sender     TEXT,
                        created_at INTEGER NOT NULL,
                        expires_at INTEGER
                    )""");
            st.execute("CREATE INDEX IF NOT EXISTS idx_clipboard_created ON clipboard(created_at DESC)");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS sessions (
                        token_hash  TEXT PRIMARY KEY,
                        device_name TEXT,
                        created_at  INTEGER NOT NULL,
                        expires_at  INTEGER NOT NULL,
                        last_seen_at INTEGER NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS devices (
                        device_id      TEXT PRIMARY KEY,
                        secret_hash    TEXT NOT NULL UNIQUE,
                        device_name    TEXT,
                        user_agent     TEXT,
                        created_at     INTEGER NOT NULL,
                        last_seen_at   INTEGER NOT NULL,
                        can_delete_all INTEGER NOT NULL DEFAULT 0,
                        can_configure  INTEGER NOT NULL DEFAULT 0
                    )""");
            // v2.1 增量迁移：旧库补列，新库建表时没有这些列也走同一条路
            addColumnIfMissing(st, "sessions", "device_id", "TEXT");
            addColumnIfMissing(st, "files", "owner_device_id", "TEXT");
            addColumnIfMissing(st, "clipboard", "owner_device_id", "TEXT");
            st.execute("CREATE INDEX IF NOT EXISTS idx_sessions_device ON sessions(device_id)");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS settings (
                        key   TEXT PRIMARY KEY,
                        value TEXT NOT NULL
                    )""");
        }
    }

    /** 给旧表补列（SQLite 无 ADD COLUMN IF NOT EXISTS，先查 table_info）。 */
    private void addColumnIfMissing(Statement st, String table, String column, String type)
            throws SQLException {
        try (var rs = st.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                if (column.equals(rs.getString("name"))) {
                    return;
                }
            }
        }
        st.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + type);
    }

    public Path dataDir() {
        return dataDir;
    }

    /** 默认文件存放位置（dataDir/blobs）；当前生效位置见 StorageService。 */
    public Path defaultBlobsDir() {
        return defaultBlobsDir;
    }

    public Path tmpDir() {
        return tmpDir;
    }

    /** 全局元数据锁：仓储层所有操作都应在它上面同步。 */
    public Object lock() {
        return lock;
    }

    /** 仅供仓储层在持有 {@link #lock()} 时使用。 */
    public Connection connection() {
        return connection;
    }

    /** 在事务中执行；调用方必须已持有 {@link #lock()}，且不可嵌套调用。 */
    public void inTransaction(SqlRunnable body) throws SQLException {
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            body.run();
            connection.commit();
        } catch (SQLException | RuntimeException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
    }

    @PreDestroy
    public void close() {
        synchronized (lock) {
            try {
                connection.close();
            } catch (SQLException e) {
                log.warn("关闭 SQLite 连接失败", e);
            }
        }
    }
}
