package com.jfile.repository;

import com.jfile.db.Database;
import com.jfile.model.StoredFile;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 文件元数据与 blob 引用计数。所有方法在 Database 全局锁内执行，
 * 引用计数的增减与条目增删在同一事务里完成，不会出现计数漂移。
 */
@Repository
public class FileRepository {

    private final Database db;

    public FileRepository(Database db) {
        this.db = db;
    }

    /** 删除结果：条目是否存在；若物理 blob 引用归零，给出待删除的 sha256。 */
    public record DeleteResult(boolean found, String blobShaToDelete) {
    }

    /** 新增文件条目，并把对应 blob 的引用计数 +1（不存在则建行）。 */
    public void insert(StoredFile file) {
        synchronized (db.lock()) {
            try {
                db.inTransaction(() -> {
                    try (PreparedStatement ps = db.connection().prepareStatement("""
                            INSERT INTO blobs(sha256, size, ref_count, created_at) VALUES (?, ?, 1, ?)
                            ON CONFLICT(sha256) DO UPDATE SET ref_count = ref_count + 1""")) {
                        ps.setString(1, file.sha256());
                        ps.setLong(2, file.size());
                        ps.setLong(3, file.createdAt().toEpochMilli());
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = db.connection().prepareStatement("""
                            INSERT INTO files(id, name, sha256, size, content_type, uploader, owner_device_id, created_at, expires_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
                        ps.setString(1, file.id());
                        ps.setString(2, file.name());
                        ps.setString(3, file.sha256());
                        ps.setLong(4, file.size());
                        ps.setString(5, file.contentType());
                        ps.setString(6, file.uploader());
                        if (file.ownerDeviceId() == null) {
                            ps.setNull(7, Types.VARCHAR);
                        } else {
                            ps.setString(7, file.ownerDeviceId());
                        }
                        ps.setLong(8, file.createdAt().toEpochMilli());
                        if (file.expiresAt() == null) {
                            ps.setNull(9, Types.INTEGER);
                        } else {
                            ps.setLong(9, file.expiresAt().toEpochMilli());
                        }
                        ps.executeUpdate();
                    }
                });
            } catch (SQLException e) {
                throw new IllegalStateException("写入文件元数据失败", e);
            }
        }
    }

    public Optional<StoredFile> findById(String id) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT * FROM files WHERE id = ?")) {
                ps.setString(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
                }
            } catch (SQLException e) {
                throw new IllegalStateException("查询文件元数据失败", e);
            }
        }
    }

    /** 按创建时间倒序分页列出；query 非空时按文件名模糊匹配。 */
    public List<StoredFile> list(int limit, int offset, String query) {
        synchronized (db.lock()) {
            boolean hasQuery = query != null && !query.isBlank();
            String sql = hasQuery
                    ? "SELECT * FROM files WHERE (expires_at IS NULL OR expires_at > ?) "
                            + "AND name LIKE ? ESCAPE '\\' ORDER BY created_at DESC, rowid DESC LIMIT ? OFFSET ?"
                    : "SELECT * FROM files WHERE (expires_at IS NULL OR expires_at > ?) "
                            + "ORDER BY created_at DESC, rowid DESC LIMIT ? OFFSET ?";
            try (PreparedStatement ps = db.connection().prepareStatement(sql)) {
                int idx = 1;
                ps.setLong(idx++, Instant.now().toEpochMilli());
                if (hasQuery) {
                    ps.setString(idx++, "%" + escapeLike(query.trim()) + "%");
                }
                ps.setInt(idx++, limit);
                ps.setInt(idx, offset);
                List<StoredFile> result = new ArrayList<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        result.add(mapRow(rs));
                    }
                }
                return result;
            } catch (SQLException e) {
                throw new IllegalStateException("列出文件失败", e);
            }
        }
    }

    public long count() {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT COUNT(*) FROM files WHERE expires_at IS NULL OR expires_at > ?")) {
                ps.setLong(1, Instant.now().toEpochMilli());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getLong(1) : 0L;
                }
            } catch (SQLException e) {
                throw new IllegalStateException("统计文件数失败", e);
            }
        }
    }

    /** 物理占用：去重后全部 blob 的大小之和（配额按这个算）。 */
    public long totalBlobBytes() {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT COALESCE(SUM(size), 0) FROM blobs");
                 ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            } catch (SQLException e) {
                throw new IllegalStateException("统计存储占用失败", e);
            }
        }
    }

    /**
     * 删除条目并递减引用计数；计数归零时同时删 blobs 行，
     * 调用方负责随后删除物理文件（删失败会有孤儿清扫兜底）。
     */
    public DeleteResult delete(String id) {
        synchronized (db.lock()) {
            try {
                String[] shaHolder = new String[1];
                boolean[] foundHolder = new boolean[1];
                db.inTransaction(() -> {
                    String sha = null;
                    try (PreparedStatement ps = db.connection().prepareStatement(
                            "SELECT sha256 FROM files WHERE id = ?")) {
                        ps.setString(1, id);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                sha = rs.getString(1);
                            }
                        }
                    }
                    if (sha == null) {
                        return;
                    }
                    foundHolder[0] = true;
                    try (PreparedStatement ps = db.connection().prepareStatement(
                            "DELETE FROM files WHERE id = ?")) {
                        ps.setString(1, id);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = db.connection().prepareStatement(
                            "UPDATE blobs SET ref_count = ref_count - 1 WHERE sha256 = ?")) {
                        ps.setString(1, sha);
                        ps.executeUpdate();
                    }
                    int refCount = -1;
                    try (PreparedStatement ps = db.connection().prepareStatement(
                            "SELECT ref_count FROM blobs WHERE sha256 = ?")) {
                        ps.setString(1, sha);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                refCount = rs.getInt(1);
                            }
                        }
                    }
                    if (refCount <= 0) {
                        try (PreparedStatement ps = db.connection().prepareStatement(
                                "DELETE FROM blobs WHERE sha256 = ?")) {
                            ps.setString(1, sha);
                            ps.executeUpdate();
                        }
                        shaHolder[0] = sha;
                    }
                });
                return new DeleteResult(foundHolder[0], shaHolder[0]);
            } catch (SQLException e) {
                throw new IllegalStateException("删除文件元数据失败", e);
            }
        }
    }

    /** 已过期条目的 id（供定时清理逐个走正常删除流程）。 */
    public List<String> findExpiredIds(Instant now, int limit) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT id FROM files WHERE expires_at IS NOT NULL AND expires_at <= ? LIMIT ?")) {
                ps.setLong(1, now.toEpochMilli());
                ps.setInt(2, limit);
                List<String> ids = new ArrayList<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        ids.add(rs.getString(1));
                    }
                }
                return ids;
            } catch (SQLException e) {
                throw new IllegalStateException("查询过期文件失败", e);
            }
        }
    }

    /** 数据库里登记的全部 blob 哈希（供孤儿物理文件清扫比对）。 */
    public Set<String> allBlobShas() {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement("SELECT sha256 FROM blobs");
                 ResultSet rs = ps.executeQuery()) {
                Set<String> shas = new HashSet<>();
                while (rs.next()) {
                    shas.add(rs.getString(1));
                }
                return shas;
            } catch (SQLException e) {
                throw new IllegalStateException("查询 blob 索引失败", e);
            }
        }
    }

    private StoredFile mapRow(ResultSet rs) throws SQLException {
        long expires = rs.getLong("expires_at");
        Instant expiresAt = rs.wasNull() ? null : Instant.ofEpochMilli(expires);
        return new StoredFile(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("sha256"),
                rs.getLong("size"),
                rs.getString("content_type"),
                rs.getString("uploader"),
                rs.getString("owner_device_id"),
                Instant.ofEpochMilli(rs.getLong("created_at")),
                expiresAt);
    }

    private String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
