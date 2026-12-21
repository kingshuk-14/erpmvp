package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.util.Map;
import org.springframework.stereotype.Component;

public final class PsHooks {
    private PsHooks() {}

    @Component
    public static class ProjectHook implements DocHook {
        private final ProjectService s;
        private final ProjectAccess access;
        public ProjectHook(ProjectService s) { this(s, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public ProjectHook(ProjectService s, ProjectAccess access) { this.s = s; this.access = access; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.PROJECT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.projectBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { if (access != null) access.requireWrite(d, by); return s.projectTransition(d, a, p, by); }
        @Override public boolean visible(Doc d, Principal by) { return access == null || access.visible(d, by); }
    }

    @Component
    public static class CostHook implements DocHook {
        private final ProjectService s;
        private final ProjectAccess access;
        public CostHook(ProjectService s) { this(s, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public CostHook(ProjectService s, ProjectAccess access) { this.s = s; this.access = access; }
        @Override public boolean visible(Doc d, Principal by) { return access == null || access.visible(d, by); }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.COST; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (!creating) return d;
            s.requireWrite(com.alphaxine.alphavyne.platform.common.records.Data.str(d.data(), "project"), by);
            Doc out = s.costBeforeSave(d, by);
            if ("POSTED".equals(out.status())) s.costPosted(out, by.username());
            return out;
        }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if ("reverse".equals(a)) return s.costReversed(d, by.username());
            if ("release_overrun".equals(a)) { s.costPosted(d, by.username()); return d.put("overrunAllowedBy", by.username()); }
            return d;
        }
    }

    @Component
    public static class ProgressHook implements DocHook {
        private final EvmService s;
        private final ProjectAccess access;
        public ProgressHook(EvmService s) { this(s, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public ProgressHook(EvmService s, ProjectAccess access) { this.s = s; this.access = access; }
        @Override public boolean visible(Doc d, Principal by) { return access == null || access.visible(d, by); }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.PROGRESS; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.progressBeforeSave(d); }
    }

    @Component
    public static class BillPlanHook implements DocHook {
        private final BillingPlanService s;
        private final ProjectAccess access;
        private final MilestoneService milestones;
        private final PsBillingCorrectionService corrections;
        public BillPlanHook(BillingPlanService s) { this(s, null, null, null); }
        public BillPlanHook(BillingPlanService s, ProjectAccess access, MilestoneService milestones) { this(s, access, milestones, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public BillPlanHook(BillingPlanService s, ProjectAccess access, MilestoneService milestones, PsBillingCorrectionService corrections) { this.s = s; this.access = access; this.milestones = milestones; this.corrections = corrections; }
        @Override public boolean visible(Doc d, Principal by) { return access == null || access.visible(d, by); }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.BILLPLAN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public boolean routeThroughApproval(Doc d, String action, Principal by) { return "activate".equals(action) && s.approvalOnActivation(d); }   // B1 PS-041, off by default
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if (corrections != null && PsBillingCorrectionService.handles(a)) return corrections.onTransition(d, a, p, by);
            if ("reforecast".equals(a) && milestones != null) return milestones.reforecast(d, p, by);
            Doc out = s.onTransition(d, a, p, by);
            if ("achieve".equals(a) && milestones != null) milestones.afterAchieve(out, p);
            return out;
        }
    }

    @Component
    public static class ChangeOrderHook implements DocHook {
        private final ChangeOrderService s;
        private final ProjectAccess access;
        public ChangeOrderHook(ChangeOrderService s) { this(s, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public ChangeOrderHook(ChangeOrderService s, ProjectAccess access) { this.s = s; this.access = access; }
        @Override public boolean visible(Doc d, Principal by) { return access == null || access.visible(d, by); }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.CHANGE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by.username()); }
    }

    @Component
    public static class GateReviewHook implements DocHook {
        private final StageGateService s;
        private final ProjectAccess access;
        public GateReviewHook(StageGateService s) { this(s, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public GateReviewHook(StageGateService s, ProjectAccess access) { this.s = s; this.access = access; }
        @Override public boolean visible(Doc d, Principal by) { return access == null || access.visible(d, by); }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.GATEREVIEW; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by.username()); }
    }

    @Component
    public static class NetworkHook implements DocHook {
        private final NetworkService s;
        private final ProjectAccess access;
        private final com.alphaxine.alphavyne.platform.config.api.ConfigApi config;
        public NetworkHook(NetworkService s) { this(s, null, null); }
        public NetworkHook(NetworkService s, ProjectAccess access) { this(s, access, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public NetworkHook(NetworkService s, ProjectAccess access, com.alphaxine.alphavyne.platform.config.api.ConfigApi config) { this.s = s; this.access = access; this.config = config; }
        @Override public boolean visible(Doc d, Principal by) { return access == null || access.visible(d, by); }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.NETWORK; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (config != null && config.bool(com.alphaxine.alphavyne.ps.api.PsW2.CFG_ACTIVITY_TYPE_REQUIRED, d.companyCode())) PsW2Validators.activityTypes(d);   // PS-006
            return s.beforeSave(d);
        }
    }

    @Component
    public static class TemplateHook implements DocHook {
        private final TemplateRules s;
        public TemplateHook(TemplateRules s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.TEMPLATE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
    }

    @Component
    public static class ServicePlanHook implements DocHook {
        private final ServicePlanService s;
        public ServicePlanHook(ServicePlanService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return com.alphaxine.alphavyne.ps.api.PsRevenue.SVCPLAN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }

    @Component
    public static class BillingRunHook implements DocHook {
        private final BillingRunService s;
        private final com.alphaxine.alphavyne.platform.config.api.ConfigApi config;
        public BillingRunHook(BillingRunService s, com.alphaxine.alphavyne.platform.config.api.ConfigApi config) { this.s = s; this.config = config; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return com.alphaxine.alphavyne.ps.api.PsRevenue.BILLRUN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (!config.bool(com.alphaxine.alphavyne.ps.api.PsRevenue.CFG_BILLING_RUN, d.companyCode())) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Conflict("Billing runs are switched off (configuration " + com.alphaxine.alphavyne.ps.api.PsRevenue.CFG_BILLING_RUN + ").");
            return d;
        }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if (!"execute".equals(a)) return d;
            if (!config.bool(com.alphaxine.alphavyne.ps.api.PsRevenue.CFG_BILLING_RUN, d.companyCode())) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Conflict("Billing runs are switched off (configuration " + com.alphaxine.alphavyne.ps.api.PsRevenue.CFG_BILLING_RUN + ").");
            var h = d.data();
            Map<String, Object> r = s.execute(d.companyCode(), java.time.LocalDate.parse(com.alphaxine.alphavyne.platform.common.records.Data.str(h, "runDate")), java.time.LocalDate.parse(com.alphaxine.alphavyne.platform.common.records.Data.str(h, "periodFrom")),
                    java.time.LocalDate.parse(com.alphaxine.alphavyne.platform.common.records.Data.str(h, "periodTo")), com.alphaxine.alphavyne.platform.common.records.Data.str(h, "project"), by);
            return d.put("result", r).put("executedBy", by.username());
        }
    }

    @Component
    public static class RevenueContractHook implements DocHook {
        private final RevenueContractService s;
        public RevenueContractHook(RevenueContractService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return com.alphaxine.alphavyne.ps.api.PsRevenue.REVCONTRACT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }

    @Component
    public static class ResultsAnalysisHook implements DocHook {
        private final ResultsAnalysisService s;
        public ResultsAnalysisHook(ResultsAnalysisService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return com.alphaxine.alphavyne.ps.api.PsRevenue.RARUN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }

    // ---- Wave A1 ---------------------------------------------------------------------------------------------------------

    @Component
    public static class MemberHook implements DocHook {
        private final ProjectAccess access;
        private final com.alphaxine.alphavyne.platform.common.records.RecordStores stores;
        public MemberHook(ProjectAccess access, com.alphaxine.alphavyne.platform.common.records.RecordStores stores) { this.access = access; this.stores = stores; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return com.alphaxine.alphavyne.ps.api.PsA1Types.MEMBER; }
        @Override public boolean visible(Doc d, Principal by) { return access.visible(d, by); }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            com.alphaxine.alphavyne.platform.common.records.Data.str(d.data(), "user");
            String from = com.alphaxine.alphavyne.platform.common.records.Data.str(d.data(), "fromDate"), to = com.alphaxine.alphavyne.platform.common.records.Data.str(d.data(), "toDate");
            if (from != null && to != null && java.time.LocalDate.parse(to).isBefore(java.time.LocalDate.parse(from))) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("The membership ends before it starts.");
            Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, com.alphaxine.alphavyne.platform.common.records.Data.str(d.data(), "project")).orElseThrow(() -> new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Project does not exist."));
            String w = com.alphaxine.alphavyne.platform.common.records.Data.str(d.data(), "wbs");
            if (w != null && com.alphaxine.alphavyne.platform.common.records.Data.lines(prj.data()).stream().noneMatch(l -> w.equals(com.alphaxine.alphavyne.platform.common.records.Data.str(l, "wbs")))) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("WBS element " + w + " is not in project " + prj.number() + ".");
            if (creating) access.requireWrite(prj, by);
            return d;
        }
    }

    @Component
    public static class PlanHook implements DocHook {
        private final PlanService s;
        private final ProjectAccess access;
        public PlanHook(PlanService s, ProjectAccess access) { this.s = s; this.access = access; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return com.alphaxine.alphavyne.ps.api.PsA1Types.PLAN; }
        @Override public boolean visible(Doc d, Principal by) { return access.visible(d, by); }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "activate".equals(a) ? s.activate(d) : d; }
    }

    @Component
    public static class BudgetHook implements DocHook {
        private final BudgetService s;
        private final ProjectAccess access;
        public BudgetHook(BudgetService s, ProjectAccess access) { this.s = s; this.access = access; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return com.alphaxine.alphavyne.ps.api.PsA1Types.BUDGET; }
        @Override public boolean visible(Doc d, Principal by) { return access.visible(d, by); }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if ("reject".equals(a)) return d.put("rejectedReason", com.alphaxine.alphavyne.platform.common.records.Data.str(p, "reason"));
            return "apply".equals(a) ? s.apply(d, by) : d;
        }
    }

    @Component
    public static class ReconHook implements DocHook {
        private final LedgerReconciliationService recon;
        private final ProjectAccess access;
        public ReconHook(LedgerReconciliationService recon, ProjectAccess access) { this.recon = recon; this.access = access; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return com.alphaxine.alphavyne.ps.api.PsA1Types.RECON; }
        @Override public boolean visible(Doc d, Principal by) { return access.visible(d, by); }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (!creating) return d;
            Map<String, Object> r = recon.report(com.alphaxine.alphavyne.platform.common.records.Data.str(d.data(), "project"));
            Map<String, Object> snap = com.alphaxine.alphavyne.platform.common.records.Data.mapOf("psTotal", r.get("psTotal"), "ledgerTotal", r.get("ledgerTotal"), "variance", r.get("variance"), "reconciled", r.get("reconciled"), "split", r.get("split"),
                    "unpostedInFi", ((java.util.List<?>) r.get("unpostedInFi")).size(), "unpostedInCo", ((java.util.List<?>) r.get("unpostedInCo")).size(), "controllingOnlyTotal", r.get("controllingOnlyTotal"), "notAttributableTotal", r.get("notAttributableTotal"), "tiedCount", ((java.util.List<?>) r.get("tied")).size(),
                    "byElement", r.get("byElement"), "unpostedInFiItems", r.get("unpostedInFi"), "unpostedInCoItems", r.get("unpostedInCo"));
            return d.put("snapshot", snap).put("runBy", by.username());
        }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            var snap = d.data().get("snapshot") instanceof Map<?, ?> m ? m : Map.of();
            if ("explain".equals(a)) return d.put("note", com.alphaxine.alphavyne.platform.common.records.Data.str(p, "note"));
            if ("signoff".equals(a)) {
                boolean clean = Boolean.TRUE.equals(snap.get("reconciled"));
                if (!clean && com.alphaxine.alphavyne.platform.common.records.Data.str(d.data(), "note") == null) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("The run shows differences: record the explanation before it is signed off.");
                return d.put("signedOffBy", by.username()).put("signedOffOn", java.time.LocalDate.now().toString());
            }
            return d;
        }
    }

    @Component
    public static class ForecastHook implements DocHook {
        private final ForecastService s;
        public ForecastHook(ForecastService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return com.alphaxine.alphavyne.ps.api.PsB1.FORECAST; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "activate".equals(a) ? s.onActivate(d) : d; }
    }

    @Component
    public static class PartnerHook implements DocHook {
        private final com.alphaxine.alphavyne.platform.common.records.RecordStores stores;
        public PartnerHook(com.alphaxine.alphavyne.platform.common.records.RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return com.alphaxine.alphavyne.ps.api.PsB1.PARTNER; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, com.alphaxine.alphavyne.platform.common.records.Data.str(d.data(), "project")).orElseThrow(() -> new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Project does not exist."));
            String w = com.alphaxine.alphavyne.platform.common.records.Data.str(d.data(), "wbs");
            if (w != null && com.alphaxine.alphavyne.platform.common.records.Data.lines(prj.data()).stream().noneMatch(l -> w.equals(com.alphaxine.alphavyne.platform.common.records.Data.str(l, "wbs")))) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("WBS element " + w + " is not in project " + prj.number() + ".");
            return d;
        }
    }

    @Component
    public static class AllocHook implements DocHook {
        private final ActivityAllocationService s;
        public AllocHook(ActivityAllocationService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return com.alphaxine.alphavyne.ps.api.PsB1.ALLOC; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "execute".equals(a) ? s.execute(d, by) : "reverse".equals(a) ? s.reverse(d, by) : d; }
    }

    @Component
    public static class PeriodRunHook implements DocHook {
        private final ProjectPeriodService s;
        public PeriodRunHook(ProjectPeriodService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return com.alphaxine.alphavyne.ps.api.PsB1.PERIODRUN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (!com.alphaxine.alphavyne.platform.common.records.Data.str(d.data(), "period").matches("\\d{4}-(0[1-9]|1[0-2])")) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("The period looks like 2026-11.");
            return d;
        }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if (!"execute".equals(a)) return d;
            Map<String, Object> r = s.runLabour(d.companyCode(), com.alphaxine.alphavyne.platform.common.records.Data.str(d.data(), "period"), by);
            return d.put("result", "Booked " + r.get("bookedTotal") + " minor units of labour cost in " + ((java.util.List<?>) r.get("projects")).size() + " project(s).");
        }
    }
}
