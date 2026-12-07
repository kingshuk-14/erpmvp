package com.alphaxine.alphavyne.platform.config.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcConfigStore implements ConfigStore {
    static final String COLS = "key, scope, version, status, value::text AS value, comment, created_by, created_at, activated_by, activated_at";
    static final String Q_HISTORY = "SELECT " + COLS + " FROM config.config_item WHERE key = ? AND scope = ? ORDER BY version DESC";
    static final String Q_CURRENT = "SELECT " + COLS + " FROM config.config_item WHERE status IN ('ACTIVE','DRAFT') ORDER BY key, scope";
    static final String Q_BY_STATUS = "SELECT " + COLS + " FROM config.config_item WHERE key = ? AND scope = ? AND status = ?";
    static final String Q_MAX = "SELECT COALESCE(MAX(version), 0) FROM config.config_item WHERE key = ? AND scope = ?";
    static final String Q_INSERT = "INSERT INTO config.config_item (key, scope, version, status, value, comment, created_by, created_at) "
            + "VALUES (?, ?, ?, ?, ?::jsonb, ?, ?, ?)";
    static final String Q_STATUS = "UPDATE config.config_item SET status = ?, activated_by = ?, activated_at = ? "
            + "WHERE key = ? AND scope = ? AND version = ?";

    private final JdbcTemplate jdbc;

    JdbcConfigStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static ConfigItem map(ResultSet rs, int n) throws SQLException {
        Timestamp aa = rs.getTimestamp("activated_at");
        return new ConfigItem(rs.getString("key"), rs.getString("scope"), rs.getInt("version"), rs.getString("status"),
                Json.parse(rs.getString("value")), rs.getString("comment"), rs.getString("created_by"),
                rs.getTimestamp("created_at").toInstant(), rs.getString("activated_by"), aa == null ? null : aa.toInstant());
    }

    @Override public List<ConfigItem> history(String key, String scope) { return jdbc.query(Q_HISTORY, JdbcConfigStore::map, key, scope); }

    @Override public List<ConfigItem> current() { return jdbc.query(Q_CURRENT, JdbcConfigStore::map); }

    @Override public Optional<ConfigItem> active(String key, String scope) {
        return jdbc.query(Q_BY_STATUS, JdbcConfigStore::map, key, scope, ConfigItem.ACTIVE).stream().findFirst();
    }

    @Override public Optional<ConfigItem> draft(String key, String scope) {
        return jdbc.query(Q_BY_STATUS, JdbcConfigStore::map, key, scope, ConfigItem.DRAFT).stream().findFirst();
    }

    @Override public int maxVersion(String key, String scope) {
        Integer v = jdbc.queryForObject(Q_MAX, Integer.class, key, scope);
        return v == null ? 0 : v;
    }

    @Override public void insert(ConfigItem i) {
        jdbc.update(Q_INSERT, i.key(), i.scope(), i.version(), i.status(), Json.write(i.value()), i.comment(), i.createdBy(),
                Timestamp.from(i.createdAt()));
    }

    @Override public void setStatus(String key, String scope, int version, String status, String activatedBy, Instant activatedAt) {
        jdbc.update(Q_STATUS, status, activatedBy, activatedAt == null ? null : Timestamp.from(activatedAt), key, scope, version);
    }
}
