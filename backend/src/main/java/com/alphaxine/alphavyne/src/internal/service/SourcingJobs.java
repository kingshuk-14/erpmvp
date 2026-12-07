package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/** Background runs of the supplier risk refresh and the monthly scorecards (previous calendar month). Opt-in: alphavyne.jobs.names must list them. */
@Component
public class SourcingJobs {
    private final SupplierPerformanceService perf;
    private final Clock clock;

    public SourcingJobs(SupplierPerformanceService perf, Clock clock) { this.perf = perf; this.clock = clock; }

    @Component
    public static class RiskRefresh implements ScheduledJob {
        private final SourcingJobs j;
        public RiskRefresh(SourcingJobs j) { this.j = j; }
        @Override public String name() { return "src-risk-refresh"; }
        @Override public Duration interval() { return Duration.ofHours(24); }
        @Override public void run() { j.perf.refreshRisk("system"); }
    }

    @Component
    public static class Scorecards implements ScheduledJob {
        private final SourcingJobs j;
        public Scorecards(SourcingJobs j) { this.j = j; }
        @Override public String name() { return "src-scorecards"; }
        @Override public Duration interval() { return Duration.ofHours(24); }
        /** Reruns the previous month; earlier scorecards of a vendor become SUPERSEDED, so repeating it daily is harmless. */
        @Override public void run() {
            LocalDate first = LocalDate.now(j.clock).withDayOfMonth(1).minusMonths(1);
            j.perf.runScorecards(first, first.withDayOfMonth(first.lengthOfMonth()), null, "system");
        }
    }
}
