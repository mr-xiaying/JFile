package com.jfile.repository;

import com.jfile.db.Database;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.Optional;

/**
 * 配对会话的持久化。数据库里只存会话令牌的 SHA-256 哈希，
 * 即使 jfile.db 泄露也无法反推出可用的 Cookie。
 * 会话绑定 device_id，权限从 devices 表实时读取，主机收回后立即生效。
 */
@Repository
public class SessionRepository {

    private final Database db;

    public SessionRepository(Database db) {
        this.db = db;
    }

    /** 一次鉴权的结果：设备身份 + 当前权限（旧会话无 device_id 时权限全关）。 */
    public record SessionInfo(String deviceId, String deviceName,
                              boolean canDeleteAll, boolean canConfigure,
                              Instant lastSeenAt) {
    }

    public void insert(String tokenHash, String deviceId, String deviceName,
                       Instant createdAt, Instant expiresAt) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement("""
                    INSERT INTO sessions(token_hash, device_id, device_name, created_at, expires_at, last_seen_at)
                    VALUES (?, ?, ?, ?, ?, ?)""")) {
                ps.setString(1, tokenHash);
                if (deviceId == null) {
                    ps.setNull(2, Types.VARCHAR);
                } else {
                    ps.setString(2, deviceId);
                }
                ps.setString(3, deviceName);
                ps.setLong(4, createdAt.toEpochMilli());
                ps.setLong(5, expiresAt.toEpochMilli());
                ps.setLong(6, createdAt.toEpochMilli());
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("写入会话失败", e);
            }
        }
    }

    /** 令牌有效且未过期时返回设备身份与当前权限。 */
    public Optional<SessionInfo> findSession(String tokenHash, Instant now) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement("""
                    SELECT s.device_id, s.device_name, s.last_seen_at,
                           d.can_delete_all, d.can_configure
                    FROM sessions s LEFT JOIN devices d ON d.device_id = s.device_id
                    WHERE s.token_hash = ? AND s.expires_at > ?""")) {
                ps.setString(1, tokenHash);
                ps.setLong(2, now.toEpochMilli());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    String name = rs.getString("device_name");
                    return Optional.of(new SessionInfo(
                            rs.getString("device_id"),
                            name == null ? "" : name,
                            rs.getInt("can_delete_all") != 0,
                            rs.getInt("can_configure") != 0,
                            Instant.ofEpochMilli(rs.getLong("last_seen_at"))));
                }
            } catch (SQLException e) {
                throw new IllegalStateException("校验会话失败", e);
            }
        }
    }

    public void touch(String tokenHash, Instant now) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "UPDATE sessions SET last_seen_at = ? WHERE token_hash = ?")) {
                ps.setLong(1, now.toEpochMilli());
                ps.setString(2, tokenHash);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("更新会话活跃时间失败", e);
            }
        }
    }

    public void delete(String tokenHash) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "DELETE FROM sessions WHERE token_hash = ?")) {
                ps.setString(1, tokenHash);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("删除会话失败", e);
            }
        }
    }

    /** 踢下线 / 忘记设备：删掉该设备全部会话。 */
    public int deleteByDeviceId(String deviceId) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "DELETE FROM sessions WHERE device_id = ?")) {
                ps.setString(1, deviceId);
                return ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("删除设备会话失败", e);
            }
        }
    }

    public int deleteExpired(Instant now) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "DELETE FROM sessions WHERE expires_at <= ?")) {
                ps.setLong(1, now.toEpochMilli());
                return ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("清理过期会话失败", e);
            }
        }
    }
}
