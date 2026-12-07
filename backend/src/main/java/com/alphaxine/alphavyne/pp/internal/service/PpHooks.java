package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import java.util.Map;
import org.springframework.stereotype.Component;

public final class PpHooks {
    private PpHooks() {}

    @Component
    public static class OrderHook implements DocHook {
        private final ProductionService s;
        public OrderHook(ProductionService s) { this.s = s; }
        @Override public String module() { return "pp"; }
        @Override public String kind() { return PpDocTypes.PRODORDER; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.transition(d, a, p, by.username()); }
    }
}
