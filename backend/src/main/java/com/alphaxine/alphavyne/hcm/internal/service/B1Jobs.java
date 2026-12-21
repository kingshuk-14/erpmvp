package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Daily jobs of the gap waves B1/B2 (opt-in through alphavyne.jobs.names like every HR job). */
public final class B1Jobs {
    private B1Jobs() {}

    /** Applies the scheduled employee changes whose effective date has come (HCM-002). Does nothing while hcm.effective_dating.enabled is off. */
    @Component
    public static class ApplyScheduledChanges implements ScheduledJob {
        private final B1OrgService org;
        private final HcmCore core;

        public ApplyScheduledChanges(B1OrgService org, HcmCore core) { this.org = org; this.core = core; }

        @Override public String name() { return "hcm-scheduled-changes"; }

        @Override public Duration interval() { return Duration.ofHours(24); }

        @Override public void run() { if (core.config().bool(com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config.EFFECTIVE, null)) org.applyDue("system"); }
    }

    /** Asks for policy acknowledgement again after hcm.policy.reack_days (HCM-109). */
    @Component
    public static class PolicyReack implements ScheduledJob {
        private final B1ServiceService svc;

        public PolicyReack(B1ServiceService svc) { this.svc = svc; }

        @Override public String name() { return "hcm-policy-reack"; }

        @Override public Duration interval() { return Duration.ofHours(24); }

        @Override public void run() { svc.reack("system"); }
    }

    /** HCM gap wave 3 daily jobs: comp-off expiry (HCM-040) and nurturing campaign steps (HCM-062). Each does nothing while its switch is off. */
    @Component
    public static class CompOffExpiry implements ScheduledJob {
        private final HcmW3Service svc;
        private final HcmCore core;

        public CompOffExpiry(HcmW3Service svc, HcmCore core) { this.svc = svc; this.core = core; }

        @Override public String name() { return "hcm-compoff-expiry"; }

        @Override public Duration interval() { return Duration.ofHours(24); }

        @Override public void run() { if (core.config().bool(com.alphaxine.alphavyne.hcm.internal.config.HcmW3Config.COMPOFF_EXPIRE, null)) svc.expireCompOff("system", "true".equalsIgnoreCase(com.alphaxine.alphavyne.platform.common.jobs.JobParameters.get("dry_run", "false"))); }   // variant dry_run=true: count only
    }

    @Component
    public static class NurtureCampaigns implements ScheduledJob {
        private final HcmW3Service svc;
        private final HcmCore core;

        public NurtureCampaigns(HcmW3Service svc, HcmCore core) { this.svc = svc; this.core = core; }

        @Override public String name() { return "hcm-nurture-campaigns"; }

        @Override public Duration interval() { return Duration.ofHours(24); }

        @Override public void run() { if (core.config().bool(com.alphaxine.alphavyne.hcm.internal.config.HcmW3Config.NURTURE_CAMPAIGNS, null)) svc.runCampaigns("system"); }
    }
}
