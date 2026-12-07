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
}
