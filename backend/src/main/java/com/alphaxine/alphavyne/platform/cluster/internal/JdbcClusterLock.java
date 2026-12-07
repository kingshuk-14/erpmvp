package com.alphaxine.alphavyne.platform.cluster.internal;

import com.alphaxine.alphavyne.platform.cluster.api.ClusterLock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Transaction-scoped PostgreSQL advisory lock: pg_try_advisory_xact_lock(hashtextextended(name, 0)). Released at commit/rollback or when the connection dies. */
@Component
public class JdbcClusterLock implements ClusterLock {
    private final JdbcTemplate jdbc;

    public JdbcClusterLock(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    @Transactional
    public boolean runExclusive(String name, Runnable job) {
        Boolean got = jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(hashtextextended(?, 0))", Boolean.class, "alphavyne.job." + name);
        if (!Boolean.TRUE.equals(got)) return false;
        job.run();
        return true;
    }
}
