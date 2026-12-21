package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Daily probation reminders (HCM-123). Opt-in through alphavyne.jobs.names like every HR job; the reminder reaches people only through a notification rule on hcm.employee.probation_due. */
@Component
public class HcmA1Jobs implements ScheduledJob {
    private final A1Reports reports;

    public HcmA1Jobs(A1Reports reports) { this.reports = reports; }

    @Override public String name() { return "hcm-probation-reminders"; }

    @Override public Duration interval() { return Duration.ofHours(24); }

    @Override public void run() { reports.probationSweep("system"); }
}
