package com.alphaxine.alphavyne.platform.privacy.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyRetention;
import com.alphaxine.alphavyne.platform.common.privacy.RetentionTarget;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The retention run (DPDP, docs/PRIVACY_RETENTION.md): for every {@link RetentionTarget} the number of rows older than the configured retention period, and, when privacy.retention.enabled
 * is on, their deletion. Only log-type data of the platform is a target; the audit trail, business documents and configuration are not. A retention of 0 days means "keep for ever".
 */
@Service
public class RetentionService {
    private final List<RetentionTarget> targets;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;

    private com.alphaxine.alphavyne.platform.privacy.api.LegalHolds holds;

    public RetentionService(List<RetentionTarget> targets, ConfigApi config, AuditLog audit, Clock clock) { this.targets = targets; this.config = config; this.audit = audit; this.clock = clock; }

    /** Legal holds (PLATFORM-072): a hold on everyone stops the whole run; absent in tests that build the service by hand. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setHolds(com.alphaxine.alphavyne.platform.privacy.api.LegalHolds h) { this.holds = h; }

    public record Line(String code, String description, String configKey, long days, String cutoff, long eligible, long purged) {}

    public boolean enabled() { return config.bool(PrivacyRetention.RETENTION_ENABLED, "*"); }

    private Instant cutoff(long days) { return Instant.now(clock).minus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MICROS); }

    /** What is due now; deletes nothing. */
    @Transactional(readOnly = true)
    public List<Line> preview() {
        List<Line> out = new ArrayList<>();
        for (RetentionTarget t : targets) {
            long days = config.number(t.configKey(), "*");
            out.add(days <= 0 ? new Line(t.code(), t.description(), t.configKey(), 0, null, 0, 0) : new Line(t.code(), t.description(), t.configKey(), days, cutoff(days).toString(), t.eligible(cutoff(days)), 0));
        }
        return out;
    }

    /** Purges what is due. Refused while privacy.retention.enabled is off. The run is audited with the counts, never with the content. */
    @Transactional
    public List<Line> run(String actor) {
        if (!enabled()) throw new PlatformException.Conflict("The retention run is switched off (privacy.retention.enabled); nothing was deleted.");
        String held = holds == null ? null : holds.refusal("*");
        if (held != null) throw new PlatformException.Conflict("The retention run is stopped: " + held);
        List<Line> out = new ArrayList<>();
        long total = 0;
        String only = com.alphaxine.alphavyne.platform.common.jobs.JobParameters.get("target", null);   // job variant (PLATFORM-062): one data class only
        if (only != null && !only.isBlank() && targets.stream().noneMatch(x -> x.code().equals(only.trim()))) throw new IllegalArgumentException("Job parameter target names " + only + ", which is not a retention data class.");
        for (RetentionTarget t : targets) {
            if (only != null && !only.isBlank() && !t.code().equals(only.trim())) continue;
            long days = config.number(t.configKey(), "*");
            if (days <= 0) { out.add(new Line(t.code(), t.description(), t.configKey(), 0, null, 0, 0)); continue; }
            Instant c = cutoff(days);
            long due = t.eligible(c);
            long purged = due == 0 ? 0 : t.purge(c);
            total += purged;
            out.add(new Line(t.code(), t.description(), t.configKey(), days, c.toString(), due, purged));
        }
        audit.record(AuditEvent.of(actor, "privacy", "RETENTION_RUN", "retention", "all").withDetail(total + " rows purged in " + targets.size() + " data classes"));
        return out;
    }

    public static String actorOf(Principal p) { return p == null ? "system" : p.username(); }
}
