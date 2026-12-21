package com.alphaxine.alphavyne.platform.privacy.internal;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Daily retention run. Opt in through alphavyne.jobs.names (privacy-retention); it deletes only while privacy.retention.enabled is on, otherwise it does nothing. */
@Component
public class RetentionJob implements ScheduledJob {
    private final RetentionService service;
    public RetentionJob(RetentionService service) { this.service = service; }
    @Override public String name() { return "privacy-retention"; }
    @Override public Duration interval() { return Duration.ofDays(1); }
    @Override public void run() { if (service.enabled()) service.run("system"); }
}
