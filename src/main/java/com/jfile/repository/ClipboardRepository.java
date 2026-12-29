package com.jfile.repository;

import com.jfile.db.Database;
import com.jfile.model.ClipboardItem;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** 跨端剪贴板历史的持久化。 */
@Repository
public class ClipboardRepository {

    private final Database db;

    public ClipboardRepository(Database db) {
        this.db = db;
    }

    public void insert(ClipboardItem item) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement("""
                    INSERT INTO clipboard(id, type, content, file_id, sender, owner_device_id, created_at, expires_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")) {
                ps.setString(1, item.id());
                ps.setString(2, item.type());
                ps.setString(3, item.content());
                ps.setString(4, item.fileId());
                ps.setString(5, item.sender());
                if (item.ownerDeviceId() == null) {
                    ps.setNull(6, Types.VARCHAR);
                } else {
                    ps.setString(6, item.ownerDeviceId());
                }
                ps.setLong(7, item.createdAt().toEpochMilli());
                if (item.expiresAt() == null) {
                    ps.setNull(8, Types.INTEGER);
                } else {
                    ps.setLong(8, item.expiresAt().toEpochMilli());
                }
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("写入剪贴板记录失败", e);
            }
        }
    }

    public Optional<ClipboardItem> findById(String id) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT * FROM clipboard WHERE id = ?")) {
                ps.setString(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
                }
            } catch (SQLException e) {
                throw new IllegalStateException("查询剪贴板记录失败", e);
            }
        }
    }

    /** 最近 limit 条，未过期的，按时间倒序。 */
    public List<ClipboardItem> listRecent(int limit, Instant now) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement("""
                    SELECT * FROM clipboard
                    WHERE expires_at IS NULL OR expires_at > ?
                    ORDER BY created_at DESC, rowid DESC LIMIT ?""")) {
                ps.setLong(1, now.toEpochMilli());
                ps.setInt(2, limit);
                List<ClipboardItem> result = new ArrayList<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        result.add(mapRow(rs));
                    }
                }
                return result;
            } catch (SQLException e) {
                throw new IllegalStateException("查询剪贴板记录失败", e);
            }
        }
    }

    public boolean deleteById(String id) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "DELETE FROM clipboard WHERE id = ?")) {
                ps.setString(1, id);
                return ps.executeUpdate() > 0;
            } catch (SQLException e) {
                throw new IllegalStateException("删除剪贴板记录失败", e);
            }
        }
    }

    public int clearAll() {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement("DELETE FROM clipboard")) {
                return ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("清空剪贴板记录失败", e);
            }
        }
    }

    public int deleteExpired(Instant now) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "DELETE FROM clipboard WHERE expires_at IS NOT NULL AND expires_at <= ?")) {
                ps.setLong(1, now.toEpochMilli());
                return ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("清理过期剪贴板记录失败", e);
            }
        }
    }

    private ClipboardItem mapRow(ResultSet rs) throws SQLException {
        long expires = rs.getLong("expires_at");
        Instant expiresAt = rs.wasNull() ? null : Instant.ofEpochMilli(expires);
        return new ClipboardItem(
                rs.getString("id"),
                rs.getString("type"),
                rs.getString("content"),
                rs.getString("file_id"),
                rs.getString("sender"),
                rs.getString("owner_device_id"),
                Instant.ofEpochMilli(rs.getLong("created_at")),
                expiresAt);
    }
}
