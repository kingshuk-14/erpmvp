package com.alphaxine.alphavyne.platform.events.internal;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Delivers pending outbox events (at least once). Runs on one replica at a time. */
@Component
public class OutboxDispatchJob implements ScheduledJob {
    private final OutboxService outbox;

    public OutboxDispatchJob(OutboxService outbox) { this.outbox = outbox; }

    @Override public String name() { return "outbox-dispatch"; }

    @Override public Duration interval() { return Duration.ofSeconds(5); }

    @Override public void run() { outbox.dispatch(com.alphaxine.alphavyne.platform.common.jobs.JobParameters.bounded("batch", 200, 1, 5000)); }
}
