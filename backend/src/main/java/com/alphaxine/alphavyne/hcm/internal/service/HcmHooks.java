package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

public final class HcmHooks {
    private HcmHooks() {}

    /** One hook for every HCM document kind: configured HR rules first, then the service that owns the kind. */
    @Component
    public static class Router implements DocHook {
        private final List<KindService> services;
        private final RulesService rules;

        public Router(List<KindService> services, RulesService rules) { this.services = services; this.rules = rules; }

        @Override public String module() { return "hcm"; }
        @Override public String kind() { return "*"; }
        @Override public boolean handles(String k) { return true; }

        private KindService owner(String kind) { return services.stream().filter(s -> s.kinds().contains(kind)).findFirst().orElse(null); }

        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            KindService s = owner(d.kind());
            Doc out = s == null ? d : s.save(d, by, creating);
            for (KindService a : services) if (a instanceof KindAddOn x && x.addOnKinds().contains(d.kind())) out = x.afterSave(out, by, creating);
            return rules.onSave(out, by);
        }

        @Override public boolean routeThroughApproval(Doc d, String action, Principal by) { return rules.approvalChainsFor(d.kind(), action); }

        @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
            KindService s = owner(d.kind());
            Doc checked = rules.onAction(d, action, by);
            for (KindService a : services) if (a instanceof KindAddOn x && x.addOnKinds().contains(d.kind())) { Doc taken = x.takeAction(checked, action, params, by); if (taken != null) return taken; }
            Doc out = s == null ? checked : s.act(checked, action, params, by);
            for (KindService a : services) if (a instanceof KindAddOn x && x.addOnKinds().contains(d.kind())) out = x.afterAction(out, action, params, by);
            return out;
        }
    }
}
