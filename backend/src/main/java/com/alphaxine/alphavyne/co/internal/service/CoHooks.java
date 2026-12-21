package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

public final class CoHooks {
    private CoHooks() {}

    @Component
    public static class ActualHook implements DocHook {
        private final CostingService s;
        private final InternalOrderService orders;
        private final CoReportsB1Service access;
        public ActualHook(CostingService s, InternalOrderService orders) { this(s, orders, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public ActualHook(CostingService s, InternalOrderService orders, CoReportsB1Service access) { this.s = s; this.orders = orders; this.access = access; }
        @Override public boolean visible(Doc d, Principal by) { return access == null || access.visible(d, by); }   // B1 CO-007: access by responsibility (off by default)
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoDocTypes.ACTUAL; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { Doc r = s.actualBeforeSave(d, creating); if (creating) orders.checkActual(r); return r; }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.reverseActual(d, p); }
    }

    @Component
    public static class CycleHook implements DocHook {
        private final CostingService s;
        public CycleHook(CostingService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoDocTypes.CYCLE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.cycleBeforeSave(d); }
    }

    @Component
    public static class RunHook implements DocHook {
        private final CostingService s;
        private final AllocationExtService ext;
        private final CoApprovals approvals;
        public RunHook(CostingService s) { this(s, null, null); }
        public RunHook(CostingService s, AllocationExtService ext) { this(s, ext, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public RunHook(CostingService s, AllocationExtService ext, CoApprovals approvals) { this.s = s; this.ext = ext; this.approvals = approvals; }
        @Override public boolean routeThroughApproval(Doc d, String a, Principal by) { return approvals != null && approvals.required(CoDocTypes.RUN, a, d.companyCode()); }   // B2 CO-075, off by default
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoDocTypes.RUN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.runBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if (!"execute".equals(a)) return s.reverseRun(d, by.username());
            return ext != null && ext.applies(ext.cycleOf(d)) ? ext.execute(d, by.username()) : s.executeRun(d, by.username());
        }
    }

    @Component
    public static class EstimateHook implements DocHook {
        private final CostingService s;
        private final CoApprovals approvals;
        public EstimateHook(CostingService s) { this(s, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public EstimateHook(CostingService s, CoApprovals approvals) { this.s = s; this.approvals = approvals; }
        @Override public boolean routeThroughApproval(Doc d, String a, Principal by) { return approvals != null && approvals.required(CoDocTypes.ESTIMATE, a, d.companyCode()); }   // B2 CO-075
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoDocTypes.ESTIMATE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.estimateBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "calculate".equals(a) ? s.calculate(d) : s.releaseEstimate(d, by.username()); }
    }

    @Component
    public static class OrderHook implements DocHook {
        private final InternalOrderService s;
        private final CoApprovals approvals;
        public OrderHook(InternalOrderService s) { this(s, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public OrderHook(InternalOrderService s, CoApprovals approvals) { this.s = s; this.approvals = approvals; }
        @Override public boolean routeThroughApproval(Doc d, String a, Principal by) { return approvals != null && approvals.required(CoDocTypes.INTORDER, a, d.companyCode()); }   // B2 CO-075
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoDocTypes.INTORDER; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.orderBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.orderTransition(d, a, p, by); }
    }

    @Component
    public static class PlanHook implements DocHook {
        private final PlanningService s;
        public PlanHook(PlanningService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoDocTypes.PLAN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.planBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.planTransition(d, a); }
    }

    @Component
    public static class AbcHook implements DocHook {
        private final ActivityCostingService s;
        public AbcHook(ActivityCostingService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoDocTypes.ABCRUN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "execute".equals(a) ? s.execute(d, by.username()) : s.reverse(d, by.username()); }
    }

    @Component
    public static class HierarchyHook implements DocHook {
        private final HierarchyService s;
        public HierarchyHook(HierarchyService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoDocTypes.HIERARCHY; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
    }

    @Component
    public static class CostRunHook implements DocHook {
        private final CostingService s;
        public CostRunHook(CostingService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoDocTypes.COSTRUN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.estimateBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "release_estimates".equals(a) ? s.releaseRunEstimates(d, by.username()) : s.executeCostingRun(d, by.username()); }
    }

    @Component
    public static class RepostHook implements DocHook {
        private final RepostService s;
        public RepostHook(RepostService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return com.alphaxine.alphavyne.co.api.CoA1.REPOST; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if ("post".equals(a)) return s.post(d, by.username());
            Doc r = s.reverse(d, by.username());
            return r.put("reversalReason", com.alphaxine.alphavyne.platform.common.records.Data.str(p, "reason"));
        }
    }

    @Component
    public static class StatValuesHook implements DocHook {
        private final StatKeyService s;
        public StatValuesHook(StatKeyService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return com.alphaxine.alphavyne.co.api.CoA1.STAT_VALUES; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "post".equals(a) ? s.post(d) : d; }
    }
}
