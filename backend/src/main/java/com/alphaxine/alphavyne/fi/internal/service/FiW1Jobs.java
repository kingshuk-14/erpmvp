package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave 1 scheduled Finance job: e-mail of the scheduled reports (FI-140, CO-064). Opt-in: the name "fi-report-schedule" in alphavyne.jobs.names, fi.reports.schedule_enabled for the company and mail.enabled. */
@Component
public class FiW1Jobs implements ScheduledJob {
    private final ScheduledReportService reports;
    private final Clock clock;

    public FiW1Jobs(ScheduledReportService reports, Clock clock) { this.reports = reports; this.clock = clock; }

    @Override public String name() { return "fi-report-schedule"; }

    @Override public Duration interval() { return Duration.ofHours(6); }

    @Override public void run() { runOnce(); }

    public List<String> runOnce() { return reports.runDue(LocalDate.now(clock)); }
}
