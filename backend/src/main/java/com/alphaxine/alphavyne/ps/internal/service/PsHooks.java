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
        public ProjectHook(ProjectService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.PROJECT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.projectBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.projectTransition(d, a); }
    }

    @Component
    public static class CostHook implements DocHook {
        private final ProjectService s;
        public CostHook(ProjectService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.COST; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (!creating) return d;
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
        public ProgressHook(EvmService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.PROGRESS; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.progressBeforeSave(d); }
    }

    @Component
    public static class BillPlanHook implements DocHook {
        private final BillingPlanService s;
        public BillPlanHook(BillingPlanService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.BILLPLAN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }

    @Component
    public static class ChangeOrderHook implements DocHook {
        private final ChangeOrderService s;
        public ChangeOrderHook(ChangeOrderService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.CHANGE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by.username()); }
    }

    @Component
    public static class GateReviewHook implements DocHook {
        private final StageGateService s;
        public GateReviewHook(StageGateService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.GATEREVIEW; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by.username()); }
    }

    @Component
    public static class NetworkHook implements DocHook {
        private final NetworkService s;
        public NetworkHook(NetworkService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.NETWORK; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
    }

    @Component
    public static class TemplateHook implements DocHook {
        private final TemplateRules s;
        public TemplateHook(TemplateRules s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.TEMPLATE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
    }
}
