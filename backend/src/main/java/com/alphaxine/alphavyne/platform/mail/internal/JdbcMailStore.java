package com.alphaxine.alphavyne.platform.mail.internal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcMailStore implements MailStore {
    static final String COLS = "id, doc_type, recipients, subject, status, reason, retryable, provider, provider_message_id, sender, reply_to, origin, related_kind, related_number, "
            + "idempotency_key, requested_by, created_at, last_attempt_at, attempts, body, attachment_name, attachment_type, attachment, body_purged_at";
    static final String Q_INS = "INSERT INTO mail.delivery (doc_type, recipients, subject, status, reason, retryable, provider, provider_message_id, sender, reply_to, origin, related_kind, "
            + "related_number, idempotency_key, requested_by, created_at, last_attempt_at, attempts, body, attachment_name, attachment_type, attachment, body_purged_at) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id";
    static final String Q_UPD = "UPDATE mail.delivery SET status = ?, reason = ?, retryable = ?, provider = ?, provider_message_id = ?, sender = ?, reply_to = ?, requested_by = ?, last_attempt_at = ?, attempts = ? WHERE id = ?";
    static final String Q_CLAIM = "UPDATE mail.delivery SET attempts = attempts + 1, last_attempt_at = ? WHERE id = ? AND attempts = ? AND status IN ('FAILED','SUPPRESSED')";
    static final String Q_FIND = "SELECT " + COLS + " FROM mail.delivery WHERE id = ?";
    static final String Q_LIST = "SELECT " + COLS + " FROM mail.delivery WHERE (?::text IS NULL OR status = ?) AND (?::text IS NULL OR doc_type = ?) ORDER BY id DESC LIMIT ?";
    static final String Q_KEY = "SELECT " + COLS + " FROM mail.delivery WHERE idempotency_key = ? AND status = 'SENT' ORDER BY id LIMIT 1";
    static final String Q_SENT_BETWEEN = "SELECT count(*) FROM mail.delivery WHERE status = 'SENT' AND last_attempt_at >= ? AND last_attempt_at < ?";
    static final String Q_PURGE = "UPDATE mail.delivery SET body = NULL, attachment = NULL, body_purged_at = ? WHERE created_at < ? AND (body IS NOT NULL OR attachment IS NOT NULL)";

    private final JdbcTemplate jdbc;

    JdbcMailStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static Timestamp ts(Instant i) { return i == null ? null : Timestamp.from(i); }

    private static Instant inst(Timestamp t) { return t == null ? null : t.toInstant(); }

    private static String enc(byte[] b) { return b == null ? null : java.util.Base64.getEncoder().encodeToString(b); }

    private static byte[] dec(String s) { return s == null ? null : java.util.Base64.getDecoder().decode(s); }

    private static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        for (String p : s.split(",")) if (!p.isBlank()) out.add(p.trim());
        return out;
    }

    private static Row row(ResultSet rs, int n) throws SQLException {
        return new Row(rs.getLong("id"), rs.getString("doc_type"), split(rs.getString("recipients")), rs.getString("subject"), rs.getString("status"), rs.getString("reason"), rs.getBoolean("retryable"),
                rs.getString("provider"), rs.getString("provider_message_id"), rs.getString("sender"), rs.getString("reply_to"), rs.getString("origin"), rs.getString("related_kind"),
                rs.getString("related_number"), rs.getString("idempotency_key"), rs.getString("requested_by"), inst(rs.getTimestamp("created_at")), inst(rs.getTimestamp("last_attempt_at")),
                rs.getInt("attempts"), rs.getString("body"), rs.getString("attachment_name"), rs.getString("attachment_type"), dec(rs.getString("attachment")), inst(rs.getTimestamp("body_purged_at")));
    }

    @Override
    public long insert(Row r) {
        Long id = jdbc.queryForObject(Q_INS, Long.class, r.docType(), String.join(", ", r.to()), r.subject(), r.status(), r.reason(), r.retryable(), r.provider(), r.providerMessageId(), r.sender(),
                r.replyTo(), r.origin(), r.relatedKind(), r.relatedNumber(), r.idempotencyKey(), r.requestedBy(), ts(r.createdAt()), ts(r.lastAttemptAt()), r.attempts(), r.body(),
                r.attachmentName(), r.attachmentType(), enc(r.attachment()), ts(r.bodyPurgedAt()));
        return id == null ? 0L : id;
    }

    @Override
    public void update(Row r) {
        jdbc.update(Q_UPD, r.status(), r.reason(), r.retryable(), r.provider(), r.providerMessageId(), r.sender(), r.replyTo(), r.requestedBy(), ts(r.lastAttemptAt()), r.attempts(), r.id());
    }

    @Override public boolean claimRetry(long id, int expectedAttempts, Instant at) { return jdbc.update(Q_CLAIM, ts(at), id, expectedAttempts) == 1; }

    @Override public Optional<Row> find(long id) { return jdbc.query(Q_FIND, JdbcMailStore::row, id).stream().findFirst(); }

    @Override
    public List<Row> list(String status, String docType, int limit) {
        String s = status == null || status.isBlank() ? null : status, t = docType == null || docType.isBlank() ? null : docType;
        return jdbc.query(Q_LIST, JdbcMailStore::row, s, s, t, t, limit);
    }

    @Override public Optional<Row> sentByKey(String key) { return key == null || key.isBlank() ? Optional.empty() : jdbc.query(Q_KEY, JdbcMailStore::row, key).stream().findFirst(); }

    @Override
    public long sentBetween(Instant from, Instant to) {
        Long n = jdbc.queryForObject(Q_SENT_BETWEEN, Long.class, ts(from), ts(to));
        return n == null ? 0 : n;
    }

    @Override public int purgeBodies(Instant before, Instant now) { return jdbc.update(Q_PURGE, ts(now), ts(before)); }
}
