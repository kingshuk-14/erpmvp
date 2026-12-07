package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiExt;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

/** DocEngine hooks of the later finance documents. */
public final class FiExtHooks {
    private FiExtHooks() {}

    @Component
    public static class IcElimHook implements DocHook {
        private final IntercompanyService s;
        public IcElimHook(IntercompanyService s) { this.s = s; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiExt.ICELIM; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a); }
    }
}
