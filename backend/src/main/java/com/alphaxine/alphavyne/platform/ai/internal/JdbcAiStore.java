package com.alphaxine.alphavyne.platform.ai.internal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcAiStore implements AiStore {
    static final String COLS = "id, kind, enabled, endpoint, model, credential_ref, data_classes, region, project, api_version, "
            + "timeout_seconds, max_retries, calls_per_minute, tokens_per_day";
    static final String Q_PROVIDERS = "SELECT " + COLS + " FROM ai.provider ORDER BY id";
    static final String Q_PROVIDER = "SELECT " + COLS + " FROM ai.provider WHERE id = ?";
    static final String Q_SAVE = "INSERT INTO ai.provider (" + COLS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
            + "ON CONFLICT (id) DO UPDATE SET kind = EXCLUDED.kind, enabled = EXCLUDED.enabled, endpoint = EXCLUDED.endpoint, model = EXCLUDED.model, "
            + "credential_ref = EXCLUDED.credential_ref, data_classes = EXCLUDED.data_classes, region = EXCLUDED.region, project = EXCLUDED.project, "
            + "api_version = EXCLUDED.api_version, timeout_seconds = EXCLUDED.timeout_seconds, max_retries = EXCLUDED.max_retries, "
            + "calls_per_minute = EXCLUDED.calls_per_minute, tokens_per_day = EXCLUDED.tokens_per_day";
    static final String Q_ROUTES = "SELECT use_case, provider_id FROM ai.route";
    static final String Q_SET_ROUTE = "INSERT INTO ai.route (use_case, provider_id) VALUES (?, ?) ON CONFLICT (use_case) DO UPDATE SET provider_id = EXCLUDED.provider_id";
    static final String Q_DEL_ROUTE = "DELETE FROM ai.route WHERE use_case = ?";
    static final String Q_SETTING = "SELECT value FROM ai.setting WHERE key = ?";
    static final String Q_SET_SETTING = "INSERT INTO ai.setting (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value";
    static final String Q_LOG = "INSERT INTO ai.usage (at, provider_id, use_case, username, status, tokens_in, tokens_out, millis, redactions, detail) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
    static final String Q_USAGE = "SELECT at, provider_id, use_case, username, status, tokens_in, tokens_out, millis, redactions, detail FROM ai.usage ORDER BY id DESC LIMIT ?";
    static final String Q_TOKENS = "SELECT COALESCE(sum(tokens_in + tokens_out), 0) FROM ai.usage WHERE provider_id = ? AND at >= ? AND status = 'OK'";
    static final String Q_CALLS = "SELECT count(*) FROM ai.usage WHERE provider_id = ? AND at >= ? AND status IN ('OK','ERROR')";

    private final JdbcTemplate jdbc;

    JdbcAiStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static Provider map(ResultSet rs, int i) throws SQLException {
        String dc = rs.getString("data_classes");
        Set<String> classes = dc == null || dc.isBlank() ? Set.of() : new TreeSet<>(Arrays.asList(dc.split(",")));
        return new Provider(rs.getString("id"), rs.getString("kind"), rs.getBoolean("enabled"), rs.getString("endpoint"), rs.getString("model"),
                rs.getString("credential_ref"), classes, rs.getString("region"), rs.getString("project"), rs.getString("api_version"),
                rs.getInt("timeout_seconds"), rs.getInt("max_retries"), rs.getInt("calls_per_minute"), rs.getLong("tokens_per_day"));
    }

    @Override public List<Provider> providers() { return jdbc.query(Q_PROVIDERS, JdbcAiStore::map); }

    @Override public Optional<Provider> provider(String id) { return jdbc.query(Q_PROVIDER, JdbcAiStore::map, id).stream().findFirst(); }

    @Override
    public void saveProvider(Provider p) {
        jdbc.update(Q_SAVE, p.id(), p.kind(), p.enabled(), p.endpoint(), p.model(), p.credentialRef(), String.join(",", new TreeSet<>(p.dataClasses())),
                p.region(), p.project(), p.apiVersion(), p.timeoutSeconds(), p.maxRetries(), p.callsPerMinute(), p.tokensPerDay());
    }

    @Override
    public Map<String, String> routes() {
        Map<String, String> m = new LinkedHashMap<>();
        jdbc.query(Q_ROUTES, (rs, i) -> m.put(rs.getString(1), rs.getString(2)));
        return m;
    }

    @Override
    public void setRoute(String useCase, String providerId) {
        if (providerId == null) jdbc.update(Q_DEL_ROUTE, useCase); else jdbc.update(Q_SET_ROUTE, useCase, providerId);
    }

    @Override public Optional<String> setting(String key) { return jdbc.query(Q_SETTING, (rs, i) -> rs.getString(1), key).stream().findFirst(); }

    @Override public void setSetting(String key, String value) { jdbc.update(Q_SET_SETTING, key, value); }

    @Override
    public void log(Usage u) {
        jdbc.update(Q_LOG, Timestamp.from(u.at()), u.providerId(), u.useCase(), u.username(), u.status(), u.tokensIn(), u.tokensOut(), u.millis(), u.redactions(), u.detail());
    }

    @Override
    public List<Usage> usage(int limit) {
        return jdbc.query(Q_USAGE, (rs, i) -> new Usage(rs.getTimestamp("at").toInstant(), rs.getString("provider_id"), rs.getString("use_case"),
                rs.getString("username"), rs.getString("status"), rs.getLong("tokens_in"), rs.getLong("tokens_out"), rs.getLong("millis"),
                rs.getInt("redactions"), rs.getString("detail")), limit);
    }

    @Override
    public long tokensSince(String providerId, Instant since) {
        Long n = jdbc.queryForObject(Q_TOKENS, Long.class, providerId, Timestamp.from(since));
        return n == null ? 0 : n;
    }

    @Override
    public long callsSince(String providerId, Instant since) {
        Long n = jdbc.queryForObject(Q_CALLS, Long.class, providerId, Timestamp.from(since));
        return n == null ? 0 : n;
    }
}
