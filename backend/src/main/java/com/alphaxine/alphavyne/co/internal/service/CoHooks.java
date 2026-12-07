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
        public ActualHook(CostingService s, InternalOrderService orders) { this.s = s; this.orders = orders; }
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
        public RunHook(CostingService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoDocTypes.RUN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.runBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "execute".equals(a) ? s.executeRun(d, by.username()) : s.reverseRun(d, by.username()); }
    }

    @Component
    public static class EstimateHook implements DocHook {
        private final CostingService s;
        public EstimateHook(CostingService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoDocTypes.ESTIMATE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.estimateBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "calculate".equals(a) ? s.calculate(d) : s.releaseEstimate(d, by.username()); }
    }

    @Component
    public static class OrderHook implements DocHook {
        private final InternalOrderService s;
        public OrderHook(InternalOrderService s) { this.s = s; }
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
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.executeCostingRun(d, by.username()); }
    }
}
