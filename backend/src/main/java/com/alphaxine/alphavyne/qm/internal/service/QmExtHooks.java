package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Hooks of the wave 9b quality documents (sample-size tables, dynamic modification rule sets, supplier claims). */
public final class QmExtHooks {
    private QmExtHooks() {}

    @Component
    public static class SampleTableHook implements DocHook {
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.SAMPLETABLE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { InspectionRules.validateTable(d); return d; }
    }

    @Component
    public static class DynModHook implements DocHook {
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.DYNMOD; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { InspectionRules.validateDynMod(d); return d; }
    }

    @Component
    public static class SupClaimHook implements DocHook {
        private final SupplierClaimService s;
        public SupClaimHook(SupplierClaimService s) { this.s = s; }
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.SUPCLAIM; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by.username()); }
    }
}
