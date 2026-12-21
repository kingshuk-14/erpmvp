package com.alphaxine.alphavyne.platform.events.internal;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Sends the webhook deliveries that are due. Opt in through alphavyne.jobs.names (webhook-deliver); does nothing while events.webhooks.enabled is off. */
@Component
public class WebhookJob implements ScheduledJob {
    private final WebhookService hooks;
    public WebhookJob(WebhookService hooks) { this.hooks = hooks; }
    @Override public String name() { return "webhook-deliver"; }
    @Override public Duration interval() { return Duration.ofMinutes(1); }
    @Override public void run() { hooks.deliverDue(com.alphaxine.alphavyne.platform.common.jobs.JobParameters.bounded("batch", 200, 1, 2000)); }
}
