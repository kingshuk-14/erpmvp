package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiB2;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

public final class FiB2Hooks {
    private FiB2Hooks() {}

    /** Cheques (FI-098). */
    @Component
    public static class ChequeHook implements DocHook {
        private final FiB2Service s;
        public ChequeHook(FiB2Service s) { this.s = s; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiB2.CHEQUE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return creating || "ISSUED".equals(d.status()) ? s.chequeBeforeSave(d, creating) : d; }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
            if ("present".equals(action)) return d.put("presentedOn", params == null || params.get("on") == null ? java.time.LocalDate.now().toString() : params.get("on"));
            if ("void".equals(action) || "stale".equals(action)) return d.put("voidReason", params == null ? null : params.get("reason")).put("voidedBy", by.username());
            return d;
        }
    }

    /** Journal templates (FI-032). */
    @Component
    public static class TemplateHook implements DocHook {
        private final FiB2Service s;
        public TemplateHook(FiB2Service s) { this.s = s; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiB2.JOURNAL_TEMPLATE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.templateBeforeSave(d); }
    }
}
