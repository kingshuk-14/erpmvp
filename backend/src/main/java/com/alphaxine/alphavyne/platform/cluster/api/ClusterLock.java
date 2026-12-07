package com.alphaxine.alphavyne.platform.cluster.api;

/** Mutual exclusion across application replicas (PostgreSQL advisory lock in production). */
public interface ClusterLock {
    /**
     * Runs {@code job} only if no other replica currently holds the lock {@code name}; the lock is held for the duration of the run
     * and released automatically if this replica dies. The job runs inside one database transaction (so are the jobs' own @Transactional calls).
     * @return true if the job ran, false if another replica is running it
     */
    boolean runExclusive(String name, Runnable job);
}
