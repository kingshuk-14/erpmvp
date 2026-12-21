package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Document hooks of the gap wave 3 fixed-asset and lease documents (FI-105 to FI-117); the rules live in the services. */
public final class FiW3AssetHooks {
    private FiW3AssetHooks() {}

    @Component
    public static class AreaRunHook implements DocHook {
        private final FiAssetAreaService areas;
        public AreaRunHook(FiAssetAreaService areas) { this.areas = areas; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Assets.AREA_RUN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { FiAssetAreaService.ym(Data.str(d.data(), "period")); return d; }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) { return "post".equals(action) ? areas.post(d, by) : d; }
    }

    @Component
    public static class AucHook implements DocHook {
        private final FiAucService auc;
        public AucHook(FiAucService auc) { this.auc = auc; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Assets.AUC; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return auc.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) { return "cancel".equals(action) ? d : auc.onTransition(d, action, params, by); }
    }

    @Component
    public static class RetireHook implements DocHook {
        private final FiAssetLifecycleService svc;
        public RetireHook(FiAssetLifecycleService svc) { this.svc = svc; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Assets.RETIRE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return svc.beforeSaveRetire(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) { return "post".equals(action) ? svc.retire(d, by) : d; }
    }

    @Component
    public static class ImpairHook implements DocHook {
        private final FiAssetLifecycleService svc;
        public ImpairHook(FiAssetLifecycleService svc) { this.svc = svc; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Assets.IMPAIR; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return svc.beforeSaveImpair(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) { return "post".equals(action) ? svc.adjust(d, by) : d; }
    }

    @Component
    public static class LeaseHook implements DocHook {
        private final FiLeaseService svc;
        public LeaseHook(FiLeaseService svc) { this.svc = svc; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Assets.LEASE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return svc.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
            if ("cancel".equals(action)) return d;
            if (!java.util.List.of("commence", "pay", "remeasure", "end").contains(action)) throw new PlatformException.Invalid("Unknown action " + action);
            return svc.onTransition(d, action, params, by);
        }
    }

    @Component
    public static class LedgerAdjHook implements DocHook {
        private final NonLeadingLedgerService svc;
        public LedgerAdjHook(NonLeadingLedgerService svc) { this.svc = svc; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return com.alphaxine.alphavyne.fi.api.FiW3Ledgers.LEDGER_ADJ; }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) { return "post".equals(action) ? svc.postAdjustment(d, by) : d; }
    }

    @Component
    public static class AdvanceHook implements DocHook {
        private final FiW3ArService svc;
        public AdvanceHook(FiW3ArService svc) { this.svc = svc; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return com.alphaxine.alphavyne.fi.api.FiW3Ar.ADVANCE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return svc.beforeSaveAdvance(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) { return "cancel".equals(action) ? d : svc.onAdvance(d, action, params, by); }
    }

    @Component
    public static class PayrollHook implements DocHook {
        private final FiW3ArService svc;
        public PayrollHook(FiW3ArService svc) { this.svc = svc; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return com.alphaxine.alphavyne.fi.api.FiW3Ar.PAYROLL; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return svc.beforeSavePayroll(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) { return "post".equals(action) ? svc.postPayroll(d, by) : d; }
    }

    @Component
    public static class CrossCompanyHook implements DocHook {
        private final FiCrossCompanyService svc;
        public CrossCompanyHook(FiCrossCompanyService svc) { this.svc = svc; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return com.alphaxine.alphavyne.fi.api.FiW3Group.CC_JOURNAL; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return svc.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) { return "post".equals(action) ? svc.post(d, by) : d; }
    }

    @Component
    public static class NettingHook implements DocHook {
        private final FiW3ArService svc;
        public NettingHook(FiW3ArService svc) { this.svc = svc; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return com.alphaxine.alphavyne.fi.api.FiW3Ar.NETTING; }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) { return "post".equals(action) ? svc.postNetting(d, by) : d; }
    }
}
