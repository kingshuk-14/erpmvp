package com.alphaxine.alphavyne.platform.audit.internal;

import com.alphaxine.alphavyne.platform.common.privacy.RetentionTarget;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** PLATFORM-073: the audit trail as a retention target. Off while audit.retention_days is 0; the database function refuses a cutoff younger than 90 days (so does this class, before asking). */
@Component
public class AuditRetention implements RetentionTarget {
    static final long FLOOR_DAYS = 90;
    private final AuditStore store;

    public AuditRetention(AuditStore store) { this.store = store; }

    @Override public String code() { return "AUDIT_EVENT"; }
    @Override public String description() { return "Audit trail events (minimum age 90 days, enforced by the database)"; }
    @Override public String configKey() { return com.alphaxine.alphavyne.platform.audit.api.AuditRetentionKey.DAYS; }

    private static boolean tooYoung(Instant cutoff) { return cutoff.isAfter(Instant.now().minusSeconds(FLOOR_DAYS * 86400)); }

    @Override public long eligible(Instant cutoff) { return tooYoung(cutoff) ? 0 : store.countBefore(cutoff); }

    @Override public long purge(Instant cutoff) { return tooYoung(cutoff) ? 0 : store.purgeBefore(cutoff); }
}
