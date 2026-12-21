package com.alphaxine.alphavyne.platform.iam.internal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcSettingsStore implements SettingsStore {
    static final String COLS = "id, user_id::text AS user_id, kind, name, data::text AS data, shared, updated_at";
    static final String Q_VISIBLE = "SELECT " + COLS + " FROM iam.user_setting WHERE kind = ? AND (user_id = ?::uuid OR shared) ORDER BY name, id";
    static final String Q_FIND = "SELECT " + COLS + " FROM iam.user_setting WHERE user_id = ?::uuid AND kind = ? AND name = ?";
    static final String Q_BY_ID = "SELECT " + COLS + " FROM iam.user_setting WHERE id = ?";
    static final String Q_SAVE = "INSERT INTO iam.user_setting (user_id, kind, name, data, shared, updated_at) VALUES (?::uuid, ?, ?, ?::jsonb, ?, ?) "
            + "ON CONFLICT (user_id, kind, name) DO UPDATE SET data = EXCLUDED.data, shared = EXCLUDED.shared, updated_at = EXCLUDED.updated_at";
    static final String Q_DELETE = "DELETE FROM iam.user_setting WHERE id = ?";

    private final JdbcTemplate jdbc;

    JdbcSettingsStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static Setting map(ResultSet rs, int n) throws SQLException {
        Timestamp t = rs.getTimestamp("updated_at");
        return new Setting(rs.getLong("id"), rs.getString("user_id"), rs.getString("kind"), rs.getString("name"), rs.getString("data"), rs.getBoolean("shared"), t == null ? null : t.toInstant());
    }

    @Override public List<Setting> visible(String userId, String kind) { return jdbc.query(Q_VISIBLE, JdbcSettingsStore::map, kind, userId); }

    @Override public Optional<Setting> find(String userId, String kind, String name) { return jdbc.query(Q_FIND, JdbcSettingsStore::map, userId, kind, name).stream().findFirst(); }

    @Override public Optional<Setting> findById(long id) { return jdbc.query(Q_BY_ID, JdbcSettingsStore::map, id).stream().findFirst(); }

    @Override public Setting save(String userId, String kind, String name, String dataJson, boolean shared, Instant at) {
        jdbc.update(Q_SAVE, userId, kind, name, dataJson, shared, Timestamp.from(at));
        return find(userId, kind, name).orElseThrow();
    }

    @Override public boolean delete(long id) { return jdbc.update(Q_DELETE, id) == 1; }
}
