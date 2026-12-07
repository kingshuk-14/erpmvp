package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Sends CAPA reminders once a day. Opt-in ("qm-capa-reminders" in alphavyne.jobs.names); idempotent because a reminder is remembered on the report. */
@Component
public class CapaReminderJob implements ScheduledJob {
    private final CapaService capa;

    public CapaReminderJob(CapaService capa) { this.capa = capa; }

    @Override public String name() { return "qm-capa-reminders"; }

    @Override public Duration interval() { return Duration.ofHours(24); }

    @Override public void run() { capa.remind(null, "system"); }
}
