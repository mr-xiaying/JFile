package com.jfile.repository;

import com.jfile.db.Database;
import com.jfile.model.Device;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 已配对设备的持久化：公开 device_id + 保密令牌哈希 + 主机授予的权限。
 * 权限存在这里而不是会话里，所以会话过期重新配对后仍能认回并记住权限。
 */
@Repository
public class DeviceRepository {

    private final Database db;

    public DeviceRepository(Database db) {
        this.db = db;
    }

    public void insert(Device device, String secretHash) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement("""
                    INSERT INTO devices(device_id, secret_hash, device_name, user_agent,
                                        created_at, last_seen_at, can_delete_all, can_configure)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")) {
                ps.setString(1, device.id());
                ps.setString(2, secretHash);
                ps.setString(3, device.name());
                if (device.userAgent() == null) {
                    ps.setNull(4, Types.VARCHAR);
                } else {
                    ps.setString(4, device.userAgent());
                }
                ps.setLong(5, device.createdAt().toEpochMilli());
                ps.setLong(6, device.lastSeenAt().toEpochMilli());
                ps.setInt(7, device.canDeleteAll() ? 1 : 0);
                ps.setInt(8, device.canConfigure() ? 1 : 0);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("写入设备失败", e);
            }
        }
    }

    public Optional<Device> findById(String deviceId) {
        return queryOne("SELECT * FROM devices WHERE device_id = ?", deviceId);
    }

    /** 用保密令牌哈希认回设备；令牌不对就查不到，公开 ID 本身不是凭证。 */
    public Optional<Device> findByIdAndSecretHash(String deviceId, String secretHash) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT * FROM devices WHERE device_id = ? AND secret_hash = ?")) {
                ps.setString(1, deviceId);
                ps.setString(2, secretHash);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
                }
            } catch (SQLException e) {
                throw new IllegalStateException("查询设备失败", e);
            }
        }
    }

    private Optional<Device> queryOne(String sql, String param) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(sql)) {
                ps.setString(1, param);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
                }
            } catch (SQLException e) {
                throw new IllegalStateException("查询设备失败", e);
            }
        }
    }

    public List<Device> listAll() {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT * FROM devices ORDER BY last_seen_at DESC");
                 ResultSet rs = ps.executeQuery()) {
                List<Device> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(mapRow(rs));
                }
                return result;
            } catch (SQLException e) {
                throw new IllegalStateException("列出设备失败", e);
            }
        }
    }

    /** 配对时刷新设备名 / UA / 最近活跃；权限不动。 */
    public void touch(String deviceId, String name, String userAgent, Instant now) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement("""
                    UPDATE devices SET device_name = ?, user_agent = ?, last_seen_at = ?
                    WHERE device_id = ?""")) {
                ps.setString(1, name);
                if (userAgent == null) {
                    ps.setNull(2, Types.VARCHAR);
                } else {
                    ps.setString(2, userAgent);
                }
                ps.setLong(3, now.toEpochMilli());
                ps.setString(4, deviceId);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("更新设备失败", e);
            }
        }
    }

    public void touchLastSeen(String deviceId, Instant now) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "UPDATE devices SET last_seen_at = ? WHERE device_id = ?")) {
                ps.setLong(1, now.toEpochMilli());
                ps.setString(2, deviceId);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("更新设备活跃时间失败", e);
            }
        }
    }

    public boolean updatePermissions(String deviceId, boolean canDeleteAll, boolean canConfigure) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "UPDATE devices SET can_delete_all = ?, can_configure = ? WHERE device_id = ?")) {
                ps.setInt(1, canDeleteAll ? 1 : 0);
                ps.setInt(2, canConfigure ? 1 : 0);
                ps.setString(3, deviceId);
                return ps.executeUpdate() > 0;
            } catch (SQLException e) {
                throw new IllegalStateException("更新设备权限失败", e);
            }
        }
    }

    public boolean rename(String deviceId, String name) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "UPDATE devices SET device_name = ? WHERE device_id = ?")) {
                ps.setString(1, name);
                ps.setString(2, deviceId);
                return ps.executeUpdate() > 0;
            } catch (SQLException e) {
                throw new IllegalStateException("重命名设备失败", e);
            }
        }
    }

    public boolean delete(String deviceId) {
        synchronized (db.lock()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "DELETE FROM devices WHERE device_id = ?")) {
                ps.setString(1, deviceId);
                return ps.executeUpdate() > 0;
            } catch (SQLException e) {
                throw new IllegalStateException("删除设备失败", e);
            }
        }
    }

    private Device mapRow(ResultSet rs) throws SQLException {
        return new Device(
                rs.getString("device_id"),
                rs.getString("device_name"),
                rs.getString("user_agent"),
                Instant.ofEpochMilli(rs.getLong("created_at")),
                Instant.ofEpochMilli(rs.getLong("last_seen_at")),
                rs.getInt("can_delete_all") != 0,
                rs.getInt("can_configure") != 0);
    }
}
