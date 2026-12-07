package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.cluster.api.ClusterLock;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Single-JVM stand-in for the PostgreSQL advisory lock (the harness excludes JdbcClusterLock). */
public class InMemoryClusterLock implements ClusterLock {
    private final Set<String> held = ConcurrentHashMap.newKeySet();

    @Override
    public boolean runExclusive(String name, Runnable job) {
        if (!held.add(name)) return false;
        try { job.run(); return true; } finally { held.remove(name); }
    }
}
