package com.alphaxine.alphavyne.platform.audit.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcAuditStore implements AuditStore {
    static final String Q_INSERT = "INSERT INTO audit.event (at, actor, module, action, object_type, object_id, "
            + "before_state, after_state, detail) VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?)";
    static final String Q_QUERY = "SELECT id, at, actor, module, action, object_type, object_id, "
            + "before_state::text AS before_state, after_state::text AS after_state, detail FROM audit.event "
            + "WHERE (?::text IS NULL OR module = ?) AND (?::text IS NULL OR actor = ?) "
            + "AND (?::text IS NULL OR object_type = ?) AND (?::text IS NULL OR object_id = ?) "
            + "AND (?::text IS NULL OR action LIKE ? || '%') AND (?::timestamptz IS NULL OR at >= ?) AND (?::timestamptz IS NULL OR at < ?) "
            + "ORDER BY id DESC LIMIT ?";
    static final String Q_PURGE = "SELECT audit.purge_before(?)";
    static final String Q_COUNT_BEFORE = "SELECT count(*) FROM audit.event WHERE at < ?";

    private final JdbcTemplate jdbc;

    JdbcAuditStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public void insert(Row r) {
        jdbc.update(Q_INSERT, Timestamp.from(r.at()), r.actor(), r.module(), r.action(), r.objectType(), r.objectId(),
                r.before() == null ? null : Json.write(r.before()),
                r.after() == null ? null : Json.write(r.after()), r.detail());
    }

    @Override
    public List<Row> query(Filter f) {
        return jdbc.query(Q_QUERY, (rs, n) -> new Row(rs.getLong("id"), rs.getTimestamp("at").toInstant(),
                        rs.getString("actor"), rs.getString("module"), rs.getString("action"),
                        rs.getString("object_type"), rs.getString("object_id"),
                        obj(rs.getString("before_state")), obj(rs.getString("after_state")), rs.getString("detail")),
                f.module(), f.module(), f.actor(), f.actor(), f.objectType(), f.objectType(),
                f.objectId(), f.objectId(), f.actionPrefix(), f.actionPrefix(), ts(f.from()), ts(f.from()), ts(f.to()), ts(f.to()), f.limit());
    }

    private static Timestamp ts(Instant i) { return i == null ? null : Timestamp.from(i); }

    @Override
    public long purgeBefore(Instant cutoff) { Long n = jdbc.queryForObject(Q_PURGE, Long.class, Timestamp.from(cutoff)); return n == null ? 0 : n; }

    @Override
    public long countBefore(Instant cutoff) { Long n = jdbc.queryForObject(Q_COUNT_BEFORE, Long.class, Timestamp.from(cutoff)); return n == null ? 0 : n; }

    private static Map<String, Object> obj(String json) { return json == null ? null : Json.parseObject(json); }
}
