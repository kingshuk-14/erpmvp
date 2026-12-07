package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.ComplianceAlertChannel;
import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import java.time.Duration;
import java.util.List;
import org.springframework.stereotype.Component;

/** Background compliance sweep: assigns training by rule and raises expiry alerts for the people concerned. Opt-in through alphavyne.jobs.names (A-244). */
@Component
public class HcmJobs {
    private final LearningService learning;
    private final List<ComplianceAlertChannel> channels;

    public HcmJobs(LearningService learning, List<ComplianceAlertChannel> channels) { this.learning = learning; this.channels = channels; }

    /** Runs the sweep (also what the job does); safe to repeat. */
    public java.util.Map<String, Object> sweep(String actor) {
        java.util.Map<String, Object> a = learning.assignByRule(actor), b = learning.raiseExpiryAlerts(actor, channels);
        return com.alphaxine.alphavyne.platform.common.records.Data.mapOf("assigned", a, "alerts", b);
    }

    @Component
    public static class ComplianceSweep implements ScheduledJob {
        private final HcmJobs j;
        public ComplianceSweep(HcmJobs j) { this.j = j; }
        @Override public String name() { return "hcm-compliance-sweep"; }
        @Override public Duration interval() { return Duration.ofHours(24); }
        @Override public void run() { j.sweep("system"); }
    }
}
