package com.alphaxine.alphavyne.platform.mail.internal;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Clears message bodies and attachments older than mail.body_retention_days. Opt-in ("mail-retention" in alphavyne.jobs.names); sending also purges at most hourly, so retention does not depend on this job. */
@Component
public class MailRetentionJob implements ScheduledJob {
    private final MailService service;

    public MailRetentionJob(MailService service) { this.service = service; }

    @Override public String name() { return "mail-retention"; }

    @Override public Duration interval() { return Duration.ofHours(6); }

    @Override public void run() { service.purge(); }
}
