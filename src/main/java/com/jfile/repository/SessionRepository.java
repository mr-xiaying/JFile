package com.jfile.repository;

import com.jfile.db.Database;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;

/**
 * 配对会话的持久化。数据库里只存会话令牌的 SHA-256 哈希，
 * 即使 jfile.db 泄露也无法反推出可用的 Cookie。
 */
@Repository
public class SessionRepository {

    private final Database db;

    public SessionRepository(Database db) {
        this.db = db;
    }

    public void insert(String tokenHash, String deviceName, Instant createdAt, Instant expiresAt) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement("""
                    INSERT INTO sessions(token_hash, device_name, created_at, expires_at, last_seen_at)
                    VALUES (?, ?, ?, ?, ?)""")) {
                ps.setString(1, tokenHash);
                ps.setString(2, deviceName);
                ps.setLong(3, createdAt.toEpochMilli());
                ps.setLong(4, expiresAt.toEpochMilli());
                ps.setLong(5, createdAt.toEpochMilli());
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("写入会话失败", e);
            }
        }
    }

    /** 令牌有效且未过期时返回设备名。 */
    public Optional<String> findDeviceName(String tokenHash, Instant now) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT device_name FROM sessions WHERE token_hash = ? AND expires_at > ?")) {
                ps.setString(1, tokenHash);
                ps.setLong(2, now.toEpochMilli());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    String name = rs.getString(1);
                    return Optional.of(name == null ? "" : name);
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
