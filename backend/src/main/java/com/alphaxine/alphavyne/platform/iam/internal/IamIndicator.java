package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Component;

/** Security signals on the System page (PLATFORM-121, 067): locked accounts and accounts with failed sign-ins. Thresholds are configuration (iam.alerts.*); the audit log holds every LOGIN_FAILED and role change for a SIEM feed. */
@Component
public class IamIndicator implements SystemIndicator {
    private final IamStore store;
    private final ConfigApi config;
    private final Clock clock;

    public IamIndicator(IamStore store, ConfigApi config, Clock clock) { this.store = store; this.config = config; this.clock = clock; }

    @Override public List<Indicator> indicators() {
        Instant now = Instant.now(clock);
        long locked = 0, failing = 0;
        for (IamStore.User u : store.users()) {
            if (!u.active()) continue;
            if (u.lockedUntil() != null && u.lockedUntil().isAfter(now)) locked++;
            else if (u.failedAttempts() > 0) failing++;
        }
        long warn = config.number(IamConfigKeys.LOCKED_WARN, "*"), crit = config.number(IamConfigKeys.LOCKED_CRITICAL, "*");
        Severity sev = crit > 0 && locked >= crit ? Severity.CRITICAL : warn > 0 && locked >= warn ? Severity.WARNING : Severity.OK;
        return List.of(new Indicator("iam.users.locked", "Login accounts locked after failed sign-ins", locked, sev, "Check the audit log (LOGIN_FAILED) for the account and source; unlock under Admin Console > Users after the owner is confirmed. Many at once can be a password-guessing attack."),
                new Indicator("iam.users.failing", "Active accounts with failed sign-ins since their last success", failing, Severity.OK, "Informational: counts reset on a successful sign-in."));
    }
}
