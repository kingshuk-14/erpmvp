package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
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

    /** Firming a planned order is behind pp.mrp.firming_enabled (default off): until it is on the action is refused and MRP behaves as before. */
    @Component
    public static class PlannedOrderHook implements DocHook {
        private final ConfigApi config;
        public PlannedOrderHook(ConfigApi config) { this.config = config; }
        @Override public String module() { return "pp"; }
        @Override public String kind() { return PpDocTypes.PLANORDER; }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if ("firm".equals(a) && !config.bool(com.alphaxine.alphavyne.pp.internal.config.PpModuleConfig.Keys.FIRMING_ENABLED, d.companyCode()))
                throw new PlatformException.Invalid("Firming planned orders is switched off (configuration " + com.alphaxine.alphavyne.pp.internal.config.PpModuleConfig.Keys.FIRMING_ENABLED + ").");
            return d;
        }
    }
}
