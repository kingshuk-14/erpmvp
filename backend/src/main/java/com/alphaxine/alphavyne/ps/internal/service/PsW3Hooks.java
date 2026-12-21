package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsW3;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Document hooks of the gap wave W3 Project System documents. */
public final class PsW3Hooks {
    private PsW3Hooks() {}

    @Component
    public static class SettlementHook implements DocHook {
        private final PsSettlementService s;
        public SettlementHook(PsSettlementService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsW3.SETTLEMENT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }

    @Component
    public static class OverheadHook implements DocHook {
        private final PsOverheadService s;
        public OverheadHook(PsOverheadService s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsW3.OVERHEAD; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }
}
