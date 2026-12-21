package com.alphaxine.alphavyne.platform.iam.internal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcAccessStore implements AccessStore {
    static final String Q_LOGIN = "INSERT INTO iam.user_activity (user_id, last_login_at, login_count) VALUES (?::uuid, ?, 1) "
            + "ON CONFLICT (user_id) DO UPDATE SET last_login_at = EXCLUDED.last_login_at, login_count = iam.user_activity.login_count + 1";
    static final String Q_FAIL = "INSERT INTO iam.user_activity (user_id, last_failed_at, login_count) VALUES (?::uuid, ?, 0) "
            + "ON CONFLICT (user_id) DO UPDATE SET last_failed_at = EXCLUDED.last_failed_at";
    static final String Q_ACTIVITY = "SELECT user_id::text AS user_id, last_login_at, last_failed_at, login_count FROM iam.user_activity";
    static final String SCOLS = "id, user_id::text AS user_id, created_at, last_seen_at, expires_at, revoked_at, revoked_by, revoke_reason";
    static final String Q_INS_SESSION = "INSERT INTO iam.app_session (id, user_id, created_at, last_seen_at, expires_at) VALUES (?, ?::uuid, ?, ?, ?)";
    static final String Q_SESSION = "SELECT " + SCOLS + " FROM iam.app_session WHERE id = ?";
    static final String Q_TOUCH = "UPDATE iam.app_session SET last_seen_at = ? WHERE id = ? AND revoked_at IS NULL";
    static final String Q_REVOKE = "UPDATE iam.app_session SET revoked_at = ?, revoked_by = ?, revoke_reason = ? WHERE id = ? AND revoked_at IS NULL";
    static final String Q_REVOKE_USER = "UPDATE iam.app_session SET revoked_at = ?, revoked_by = ?, revoke_reason = ? WHERE user_id = ?::uuid AND revoked_at IS NULL AND expires_at > ?";
    static final String Q_SESSIONS = "SELECT " + SCOLS + " FROM iam.app_session ORDER BY created_at DESC LIMIT ?";
    static final String Q_SESSIONS_OPEN = "SELECT " + SCOLS + " FROM iam.app_session WHERE revoked_at IS NULL AND expires_at > ? ORDER BY created_at DESC LIMIT ?";
    static final String Q_DEL_SESSIONS = "DELETE FROM iam.app_session WHERE (revoked_at IS NOT NULL AND revoked_at < ?) OR expires_at < ?";
    static final String Q_GROUPS = "SELECT group_name, role_code FROM iam.group_role";
    static final String Q_DEL_GROUP = "DELETE FROM iam.group_role WHERE group_name = ?";
    static final String Q_INS_GROUP = "INSERT INTO iam.group_role (group_name, role_code) VALUES (?, ?)";
    static final String CCOLS = "id, name, status, due_date, created_by, created_at, closed_by, closed_at";
    static final String Q_INS_CAMPAIGN = "INSERT INTO iam.recert_campaign (name, status, due_date, created_by, created_at) VALUES (?, ?, ?, ?, ?) RETURNING id";
    static final String Q_CAMPAIGN = "SELECT " + CCOLS + " FROM iam.recert_campaign WHERE id = ?";
    static final String Q_CAMPAIGNS = "SELECT " + CCOLS + " FROM iam.recert_campaign ORDER BY id DESC";
    static final String Q_CLOSE = "UPDATE iam.recert_campaign SET status = 'CLOSED', closed_by = ?, closed_at = ? WHERE id = ? AND status = 'OPEN'";
    static final String ICOLS = "id, campaign_id, user_id::text AS user_id, username, reviewer, snapshot, decision, decided_by, decided_at, comment";
    static final String Q_INS_ITEM = "INSERT INTO iam.recert_item (campaign_id, user_id, username, reviewer, snapshot) VALUES (?, ?::uuid, ?, ?, ?)";
    static final String Q_ITEMS = "SELECT " + ICOLS + " FROM iam.recert_item WHERE campaign_id = ? ORDER BY username";
    static final String Q_ITEM = "SELECT " + ICOLS + " FROM iam.recert_item WHERE id = ?";
    static final String Q_DECIDE = "UPDATE iam.recert_item SET decision = ?, decided_by = ?, decided_at = ?, comment = ? WHERE id = ? AND decision = 'PENDING'";

    private final JdbcTemplate jdbc;

    JdbcAccessStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static Instant at(ResultSet rs, String col) throws SQLException { Timestamp t = rs.getTimestamp(col); return t == null ? null : t.toInstant(); }

    private static Timestamp ts(Instant i) { return i == null ? null : Timestamp.from(i); }

    @Override public void recordLogin(String userId, Instant at) { jdbc.update(Q_LOGIN, userId, ts(at)); }

    @Override public void recordFailure(String userId, Instant at) { jdbc.update(Q_FAIL, userId, ts(at)); }

    @Override public Map<String, Activity> activity() {
        Map<String, Activity> m = new LinkedHashMap<>();
        for (Activity a : jdbc.query(Q_ACTIVITY, (rs, n) -> new Activity(rs.getString("user_id"), at(rs, "last_login_at"), at(rs, "last_failed_at"), rs.getLong("login_count")))) m.put(a.userId(), a);
        return m;
    }

    private static Session session(ResultSet rs, int n) throws SQLException {
        return new Session(rs.getString("id"), rs.getString("user_id"), at(rs, "created_at"), at(rs, "last_seen_at"), at(rs, "expires_at"), at(rs, "revoked_at"), rs.getString("revoked_by"), rs.getString("revoke_reason"));
    }

    @Override public void insertSession(Session s) { jdbc.update(Q_INS_SESSION, s.id(), s.userId(), ts(s.createdAt()), ts(s.lastSeenAt()), ts(s.expiresAt())); }

    @Override public Optional<Session> session(String id) { return jdbc.query(Q_SESSION, JdbcAccessStore::session, id).stream().findFirst(); }

    @Override public void touchSession(String id, Instant at) { jdbc.update(Q_TOUCH, ts(at), id); }

    @Override public boolean revokeSession(String id, String by, Instant at, String reason) { return jdbc.update(Q_REVOKE, ts(at), by, reason, id) == 1; }

    @Override public int revokeUserSessions(String userId, String by, Instant at, String reason) { return jdbc.update(Q_REVOKE_USER, ts(at), by, reason, userId, ts(at)); }

    @Override public List<Session> sessions(boolean openOnly, Instant now, int limit) {
        return openOnly ? jdbc.query(Q_SESSIONS_OPEN, JdbcAccessStore::session, ts(now), limit) : jdbc.query(Q_SESSIONS, JdbcAccessStore::session, limit);
    }

    @Override public int deleteSessionsEndedBefore(Instant cutoff) { return jdbc.update(Q_DEL_SESSIONS, ts(cutoff), ts(cutoff)); }

    @Override public int deleteCampaignsClosedBefore(Instant cutoff) { return jdbc.update("DELETE FROM iam.recert_campaign WHERE status = 'CLOSED' AND closed_at < ?", ts(cutoff)); }

    @Override public int countSessionsEndedBefore(Instant cutoff) { Integer n = jdbc.queryForObject("SELECT count(*)::int FROM iam.app_session WHERE (revoked_at IS NOT NULL AND revoked_at < ?) OR expires_at < ?", Integer.class, ts(cutoff), ts(cutoff)); return n == null ? 0 : n; }

    @Override public int countCampaignsClosedBefore(Instant cutoff) { Integer n = jdbc.queryForObject("SELECT count(*)::int FROM iam.recert_campaign WHERE status = 'CLOSED' AND closed_at < ?", Integer.class, ts(cutoff)); return n == null ? 0 : n; }

    @Override public Map<String, Set<String>> groupRoles() {
        Map<String, Set<String>> m = new TreeMap<>();
        jdbc.query(Q_GROUPS, rs -> { m.computeIfAbsent(rs.getString("group_name"), k -> new LinkedHashSet<>()).add(rs.getString("role_code")); });
        return m;
    }

    @Override public void setGroupRoles(String group, Set<String> roles) {
        jdbc.update(Q_DEL_GROUP, group);
        for (String r : roles) jdbc.update(Q_INS_GROUP, group, r);
    }

    private static Campaign campaign(ResultSet rs, int n) throws SQLException {
        java.sql.Date d = rs.getDate("due_date");
        return new Campaign(rs.getLong("id"), rs.getString("name"), rs.getString("status"), d == null ? null : d.toLocalDate(), rs.getString("created_by"), at(rs, "created_at"), rs.getString("closed_by"), at(rs, "closed_at"));
    }

    @Override public Campaign insertCampaign(Campaign c) {
        Long id = jdbc.queryForObject(Q_INS_CAMPAIGN, Long.class, c.name(), c.status(), c.dueDate(), c.createdBy(), ts(c.createdAt()));
        return new Campaign(id == null ? 0 : id, c.name(), c.status(), c.dueDate(), c.createdBy(), c.createdAt(), null, null);
    }

    @Override public Optional<Campaign> campaign(long id) { return jdbc.query(Q_CAMPAIGN, JdbcAccessStore::campaign, id).stream().findFirst(); }

    @Override public List<Campaign> campaigns() { return jdbc.query(Q_CAMPAIGNS, JdbcAccessStore::campaign); }

    @Override public void closeCampaign(long id, String by, Instant at) { jdbc.update(Q_CLOSE, by, ts(at), id); }

    @Override public void insertItems(List<Item> items) { for (Item i : items) jdbc.update(Q_INS_ITEM, i.campaignId(), i.userId(), i.username(), i.reviewer(), i.snapshot()); }

    private static Item item(ResultSet rs, int n) throws SQLException {
        return new Item(rs.getLong("id"), rs.getLong("campaign_id"), rs.getString("user_id"), rs.getString("username"), rs.getString("reviewer"), rs.getString("snapshot"), rs.getString("decision"),
                rs.getString("decided_by"), at(rs, "decided_at"), rs.getString("comment"));
    }

    @Override public List<Item> items(long campaignId) { return jdbc.query(Q_ITEMS, JdbcAccessStore::item, campaignId); }

    @Override public Optional<Item> item(long id) { return jdbc.query(Q_ITEM, JdbcAccessStore::item, id).stream().findFirst(); }

    @Override public boolean decide(long itemId, String decision, String by, Instant at, String comment) { return jdbc.update(Q_DECIDE, decision, by, ts(at), comment, itemId) == 1; }
}
