package com.alphaxine.alphavyne.platform.masterdata.internal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPartnerChangeStore implements PartnerChangeStore {
    static final String COLS = "id, partner_number, requested_by, requested_at, payload::text AS payload, status, decided_by, decided_at, comment";
    static final String Q_INS = "INSERT INTO masterdata.partner_change (partner_number, requested_by, requested_at, payload) VALUES (?, ?, ?, ?::jsonb) RETURNING id";
    static final String Q_FIND = "SELECT " + COLS + " FROM masterdata.partner_change WHERE id = ?";
    static final String Q_LIST = "SELECT " + COLS + " FROM masterdata.partner_change ORDER BY id DESC LIMIT ?";
    static final String Q_LIST_STATUS = "SELECT " + COLS + " FROM masterdata.partner_change WHERE status = ? ORDER BY id DESC LIMIT ?";
    static final String Q_DECIDE = "UPDATE masterdata.partner_change SET status = ?, decided_by = ?, decided_at = ?, comment = ? WHERE id = ? AND status = 'PENDING'";

    private final JdbcTemplate jdbc;

    JdbcPartnerChangeStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static Instant at(ResultSet rs, String col) throws SQLException { Timestamp t = rs.getTimestamp(col); return t == null ? null : t.toInstant(); }

    private static Change map(ResultSet rs, int n) throws SQLException {
        return new Change(rs.getLong("id"), rs.getString("partner_number"), rs.getString("requested_by"), at(rs, "requested_at"), rs.getString("payload"), rs.getString("status"), rs.getString("decided_by"), at(rs, "decided_at"), rs.getString("comment"));
    }

    @Override
    public Change insert(String partnerNumber, String requestedBy, Instant when, String payloadJson) {
        Long id = jdbc.queryForObject(Q_INS, Long.class, partnerNumber, requestedBy, Timestamp.from(when), payloadJson);
        return new Change(id == null ? 0 : id, partnerNumber, requestedBy, when, payloadJson, "PENDING", null, null, null);
    }

    @Override public Optional<Change> find(long id) { return jdbc.query(Q_FIND, JdbcPartnerChangeStore::map, id).stream().findFirst(); }

    @Override
    public List<Change> list(String status, int limit) {
        return status == null ? jdbc.query(Q_LIST, JdbcPartnerChangeStore::map, limit) : jdbc.query(Q_LIST_STATUS, JdbcPartnerChangeStore::map, status, limit);
    }

    @Override public boolean decide(long id, String status, String by, Instant when, String comment) { return jdbc.update(Q_DECIDE, status, by, Timestamp.from(when), comment, id) == 1; }
}
