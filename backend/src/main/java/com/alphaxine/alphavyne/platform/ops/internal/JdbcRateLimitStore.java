package com.alphaxine.alphavyne.platform.ops.internal;

import com.alphaxine.alphavyne.platform.common.ratelimit.RateLimitStore;
import com.alphaxine.alphavyne.platform.common.ratelimit.SlidingWindow;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Shared sliding-window counter in ops.rate_hit. One advisory lock per key makes the count-then-insert atomic across nodes. */
@Repository
public class JdbcRateLimitStore implements RateLimitStore {
    static final String Q_LOCK = "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))";
    static final String Q_PRUNE = "DELETE FROM ops.rate_hit WHERE bucket = ? AND hit_key = ? AND at_ms <= ?";
    static final String Q_COUNT = "SELECT count(*) FROM ops.rate_hit WHERE bucket = ? AND hit_key = ?";
    static final String Q_INSERT = "INSERT INTO ops.rate_hit (bucket, hit_key, at_ms) VALUES (?, ?, ?)";
    static final String Q_SWEEP = "DELETE FROM ops.rate_hit WHERE at_ms <= ?";
    private final JdbcTemplate jdbc;
    private final ConfigApi config;

    public JdbcRateLimitStore(JdbcTemplate jdbc, ConfigApi config) { this.jdbc = jdbc; this.config = config; SlidingWindow.useShared(this); }

    @Override @Transactional
    public Boolean hit(String bucket, String key, long limit, long windowMs, long nowMs) {
        if (!config.bool(OpsConfigKeys.RATE_SHARED, null)) return null;
        jdbc.queryForObject(Q_LOCK, Object.class, bucket + "|" + key);
        jdbc.update(Q_PRUNE, bucket, key, nowMs - windowMs);
        Long n = jdbc.queryForObject(Q_COUNT, Long.class, bucket, key);
        if (n != null && n >= limit) return false;
        jdbc.update(Q_INSERT, bucket, key, nowMs);
        return true;
    }

    /** Housekeeping for keys that are never seen again: drop every hit older than {@code olderThanMs}. */
    public int sweep(long olderThanMs) { return jdbc.update(Q_SWEEP, olderThanMs); }
}
