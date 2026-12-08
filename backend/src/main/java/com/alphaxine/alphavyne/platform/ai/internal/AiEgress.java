package com.alphaxine.alphavyne.platform.ai.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

/**
 * Everything that happens between the gateway and an EXTERNAL provider: data-class check, rate and token budgets, redaction, the call, usage log
 * and audit. A failure at any step before the call means nothing was sent.
 */
@Component
public class AiEgress {
    public static final String BUSINESS = "BUSINESS_DATA", FINANCIAL = "FINANCIAL_DATA", PERSONAL = "PERSONAL_DATA";
    public static final List<String> DATA_CLASSES = List.of(BUSINESS, FINANCIAL, PERSONAL);

    private final AiAdminService admin;
    private final AiEgressPolicy policy;
    private final AiStore store;
    private final AuditLog audit;
    private final Clock clock;

    public AiEgress(AiAdminService admin, AiStore store, AuditLog audit, Clock clock) {
        this.admin = admin;
        this.policy = admin.policy();
        this.store = store;
        this.audit = audit;
        this.clock = clock;
    }

    /** The prompt is business data; tool results are classed by the module that owns the tool (hcm = personal, fi/co = financial). */
    static Set<String> classify(AiProvider.Request r) {
        Set<String> c = new TreeSet<>();
        c.add(BUSINESS);
        for (AiProvider.Message m : r.messages()) {
            if (!"TOOL".equals(m.role()) || m.toolName() == null) continue;
            String mod = m.toolName().contains(".") ? m.toolName().substring(0, m.toolName().indexOf('.')) : "";
            if (mod.equals("hcm")) c.add(PERSONAL);
            else if (mod.equals("fi") || mod.equals("co")) c.add(FINANCIAL);
        }
        return c;
    }

    public AiProvider.Step call(AiRouter.Resolved r, String useCase, Principal who, AiProvider.Request req) {
        AiStore.Provider cfg = r.cfg();
        Set<String> classes = classify(req);
        Set<String> blockedByPolicy = policy.blocked(classes);
        if (!blockedByPolicy.isEmpty()) {   // the deployment policy comes first: a provider row that enables a blocked class (older data, direct database edit) changes nothing
            log(cfg, useCase, who, "DENIED", 0, 0, 0, 0, "blocked by egress policy: " + String.join(",", blockedByPolicy));
            audit.record(AuditEvent.of(who.username(), "ai", "EXTERNAL_CALL_DENIED", "ai_provider", cfg.id())
                    .withDetail("use case=" + useCase + "; data class(es) blocked by the AI egress policy: " + String.join(",", blockedByPolicy) + "; nothing was sent"));
            throw new PlatformException.Forbidden("This request involves " + String.join(", ", blockedByPolicy) + ", which the AI egress policy does not allow to leave the network. Nothing was sent.");
        }
        List<String> missing = new ArrayList<>(classes.stream().filter(x -> !cfg.dataClasses().contains(x)).toList());
        if (!missing.isEmpty()) {
            log(cfg, useCase, who, "DENIED", 0, 0, 0, 0, "data class not enabled: " + String.join(",", missing));
            audit.record(AuditEvent.of(who.username(), "ai", "EXTERNAL_CALL_DENIED", "ai_provider", cfg.id())
                    .withDetail("use case=" + useCase + "; data class(es) not enabled for this provider: " + String.join(",", missing) + "; nothing was sent"));
            throw new PlatformException.Forbidden("This request involves " + String.join(", ", missing) + " which is not enabled for AI provider '" + cfg.id() + "'. Nothing was sent.");
        }
        Instant now = clock.instant();
        if (store.callsSince(cfg.id(), now.minus(Duration.ofMinutes(1))) >= cfg.callsPerMinute()
                || store.tokensSince(cfg.id(), now.minus(Duration.ofDays(1))) >= cfg.tokensPerDay()) {
            log(cfg, useCase, who, "DENIED", 0, 0, 0, 0, "rate or token budget exhausted");
            audit.record(AuditEvent.of(who.username(), "ai", "EXTERNAL_CALL_DENIED", "ai_provider", cfg.id()).withDetail("use case=" + useCase + "; budget exhausted; nothing was sent"));
            throw new PlatformException(429, "The AI budget for provider '" + cfg.id() + "' is used up for now.");
        }
        Redactor red = admin.redactor();
        int[] n = {0};
        java.util.function.UnaryOperator<String> clean = s -> { Redactor.Result x = red.apply(s); n[0] += x.count(); return x.text(); };
        List<AiProvider.Message> msgs = req.messages().stream().map(m -> new AiProvider.Message(m.role(), clean.apply(m.content()), m.toolName())).toList();
        AiProvider.Request safe = new AiProvider.Request(clean.apply(req.systemPrompt()), msgs, req.tools());
        long t0 = System.nanoTime();
        try {
            AiProvider.Result res = r.provider().nextWithUsage(safe);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            log(cfg, useCase, who, "OK", res.tokensIn(), res.tokensOut(), ms, n[0], "classes=" + String.join(",", classes));
            audit.record(AuditEvent.of(who.username(), "ai", "EXTERNAL_CALL", "ai_provider", cfg.id()).withDetail("kind=" + cfg.kind() + "; model=" + cfg.model()
                    + "; use case=" + useCase + "; data classes=" + String.join(",", classes) + (policy.reliesOnOverride(classes).isEmpty() ? "" : "; POLICY OVERRIDE: " + String.join(",", policy.reliesOnOverride(classes))) + "; redactions=" + n[0] + "; tokens in/out=" + res.tokensIn() + "/" + res.tokensOut() + "; " + ms + " ms"));
            return res.step();
        } catch (RuntimeException e) {
            long ms = (System.nanoTime() - t0) / 1_000_000;
            log(cfg, useCase, who, "ERROR", 0, 0, ms, n[0], e.getMessage());
            audit.record(AuditEvent.of(who.username(), "ai", "EXTERNAL_CALL_FAILED", "ai_provider", cfg.id()).withDetail("use case=" + useCase + "; redactions=" + n[0] + "; " + e.getMessage()));
            throw e;
        }
    }

    private void log(AiStore.Provider cfg, String useCase, Principal who, String status, long in, long out, long ms, int redactions, String detail) {
        store.log(new AiStore.Usage(clock.instant(), cfg.id(), useCase, who.username(), status, in, out, ms, redactions, detail));
    }
}
