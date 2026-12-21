package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * PLATFORM-139 (decision A-740, option a plus b): there is no break-glass account; the recovery path is a second administrator. This indicator shows how many active administrators
 * there are, and how many of them have no confirmed MFA, so that a single locked-out administrator is seen before it happens. The minimum is configuration (iam.admins.minimum).
 */
@Component
public class IamAdminIndicator implements SystemIndicator {
    public static final String MINIMUM = "iam.admins.minimum";
    private final IamStore store;
    private final SecurityStore security;
    private final ConfigApi config;

    public IamAdminIndicator(IamStore store, SecurityStore security, ConfigApi config) { this.store = store; this.security = security; this.config = config; }

    @Override public List<Indicator> indicators() {
        long active = 0, noMfa = 0;
        for (IamStore.User u : store.users()) {
            if (!u.active() || !store.userRoles(u.id()).contains("ADMIN")) continue;
            active++;
            if (security.mfa(u.id()).filter(m -> m.confirmed()).isEmpty()) noMfa++;
        }
        long min = config.number(MINIMUM, "*");
        Severity sev = min > 0 && active < min ? Severity.WARNING : Severity.OK;
        return List.of(new Indicator("iam.admins.active", "Active administrators (recovery path is a second administrator, A-740)", active, sev, "Add a second administrator with MFA and recovery codes held by a different person; the documented fallback is a DBA reset under change control (DEPLOYMENT.md)."),
                new Indicator("iam.admins.no_mfa", "Active administrators without confirmed MFA", noMfa, noMfa > 0 ? Severity.WARNING : Severity.OK, "Every administrator enrols MFA and keeps the recovery codes offline."));
    }
}
