package com.alphaxine.alphavyne.platform.iam.internal;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcSecurityStore implements SecurityStore {
    static final String Q_POLICY = "SELECT key, value FROM iam.security_policy";
    static final String Q_SET_POLICY = "INSERT INTO iam.security_policy (key, value, updated_by, updated_at) VALUES (?, ?, ?, ?) "
            + "ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_by = EXCLUDED.updated_by, updated_at = EXCLUDED.updated_at";
    static final String Q_MFA = "SELECT user_id::text AS user_id, secret_enc, confirmed, last_step, enrolled_at FROM iam.user_mfa WHERE user_id = ?::uuid";
    static final String Q_SAVE_MFA = "INSERT INTO iam.user_mfa (user_id, secret_enc, confirmed, last_step, enrolled_at) VALUES (?::uuid, ?, ?, ?, ?) "
            + "ON CONFLICT (user_id) DO UPDATE SET secret_enc = EXCLUDED.secret_enc, confirmed = EXCLUDED.confirmed, "
            + "last_step = EXCLUDED.last_step, enrolled_at = EXCLUDED.enrolled_at";
    static final String Q_ADVANCE = "UPDATE iam.user_mfa SET last_step = ? WHERE user_id = ?::uuid AND last_step < ?";
    static final String Q_DEL_MFA = "DELETE FROM iam.user_mfa WHERE user_id = ?::uuid";
    static final String Q_DEL_CODES = "DELETE FROM iam.mfa_recovery_code WHERE user_id = ?::uuid";
    static final String Q_INS_CODE = "INSERT INTO iam.mfa_recovery_code (user_id, code_hash) VALUES (?::uuid, ?)";
    static final String Q_USE_CODE = "UPDATE iam.mfa_recovery_code SET used_at = ? WHERE user_id = ?::uuid AND code_hash = ? AND used_at IS NULL";
    static final String Q_CODES_LEFT = "SELECT count(*) FROM iam.mfa_recovery_code WHERE user_id = ?::uuid AND used_at IS NULL";
    static final String Q_HISTORY = "SELECT password_hash FROM iam.password_history WHERE user_id = ?::uuid ORDER BY id DESC LIMIT ?";
    static final String Q_ADD_HISTORY = "INSERT INTO iam.password_history (user_id, password_hash, changed_at) VALUES (?::uuid, ?, ?)";

    static final String Q_MUST_CHANGE = "SELECT password_must_change FROM iam.app_user WHERE id = ?::uuid";
    static final String Q_SET_MUST_CHANGE = "UPDATE iam.app_user SET password_must_change = ? WHERE id = ?::uuid";
    static final String Q_LAST_CHANGE = "SELECT max(changed_at) FROM iam.password_history WHERE user_id = ?::uuid";

    private final JdbcTemplate jdbc;

    JdbcSecurityStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public Map<String, String> policy() {
        Map<String, String> m = new LinkedHashMap<>();
        jdbc.query(Q_POLICY, rs -> { m.put(rs.getString("key"), rs.getString("value")); });
        return m;
    }

    @Override
    public void setPolicy(String key, String value, String actor, Instant at) { jdbc.update(Q_SET_POLICY, key, value, actor, Timestamp.from(at)); }

    @Override
    public Optional<Mfa> mfa(String userId) {
        return jdbc.query(Q_MFA, (rs, i) -> new Mfa(rs.getString("user_id"), rs.getString("secret_enc"), rs.getBoolean("confirmed"),
                rs.getLong("last_step"), rs.getTimestamp("enrolled_at").toInstant()), userId).stream().findFirst();
    }

    @Override
    public void saveMfa(Mfa m) {
        jdbc.update(Q_DEL_CODES, m.userId());
        jdbc.update(Q_SAVE_MFA, m.userId(), m.secretEnc(), m.confirmed(), m.lastStep(), Timestamp.from(m.enrolledAt()));
    }

    @Override
    public boolean advanceMfaStep(String userId, long step) { return jdbc.update(Q_ADVANCE, step, userId, step) == 1; }

    @Override
    public void deleteMfa(String userId) {
        jdbc.update(Q_DEL_CODES, userId);
        jdbc.update(Q_DEL_MFA, userId);
    }

    @Override
    public void replaceRecoveryCodes(String userId, List<String> hashes) {
        jdbc.update(Q_DEL_CODES, userId);
        for (String h : hashes) jdbc.update(Q_INS_CODE, userId, h);
    }

    @Override
    public boolean consumeRecoveryCode(String userId, String hash, Instant at) { return jdbc.update(Q_USE_CODE, Timestamp.from(at), userId, hash) == 1; }

    @Override
    public int recoveryCodesLeft(String userId) {
        Integer n = jdbc.queryForObject(Q_CODES_LEFT, Integer.class, userId);
        return n == null ? 0 : n;
    }

    @Override
    public List<String> passwordHistory(String userId, int limit) { return jdbc.query(Q_HISTORY, (rs, i) -> rs.getString(1), userId, limit); }

    @Override
    public void addPasswordHistory(String userId, String hash, Instant at) { jdbc.update(Q_ADD_HISTORY, userId, hash, Timestamp.from(at)); }

    @Override
    public boolean passwordMustChange(String userId) {
        return jdbc.query(Q_MUST_CHANGE, (rs, i) -> rs.getBoolean(1), userId).stream().findFirst().orElse(false);
    }

    @Override
    public void setPasswordMustChange(String userId, boolean value) { jdbc.update(Q_SET_MUST_CHANGE, value, userId); }

    @Override
    public Optional<Instant> lastPasswordChange(String userId) {
        return jdbc.query(Q_LAST_CHANGE, (rs, i) -> rs.getTimestamp(1) == null ? null : rs.getTimestamp(1).toInstant(), userId).stream().filter(java.util.Objects::nonNull).findFirst();
    }
}
