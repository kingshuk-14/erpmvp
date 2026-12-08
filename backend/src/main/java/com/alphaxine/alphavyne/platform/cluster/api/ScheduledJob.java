package com.alphaxine.alphavyne.platform.cluster.api;

import java.time.Duration;

/**
 * A background job that must run on exactly one replica at a time. Modules publish a bean; the platform scheduler runs it through {@link ClusterLock}.
 * A job runs only if alphavyne.jobs.enabled=true AND its name is listed in alphavyne.jobs.names (default: outbox-dispatch). Jobs must be idempotent.
 */
public interface ScheduledJob {
    String name();

    Duration interval();

    void run();

    /**
     * Why this job must not be scheduled with the current configuration, or null. The scheduler refuses to start (fail closed) when a job that is both
     * enabled and listed in alphavyne.jobs.names reports a problem, instead of discovering it at the first run in the night.
     */
    default String startupProblem() { return null; }
}
