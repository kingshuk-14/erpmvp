package com.alphaxine.alphavyne.platform.ai.internal;

import java.net.URI;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The AI egress policy (WP-12, A-62; docs/security/AI_EGRESS_POLICY.md). It is deployment configuration, not Admin Console data, so an administrator of the
 * application cannot talk it away:
 * <ul>
 *   <li>BUSINESS_DATA may go to ONE external provider (at most one enabled at a time);</li>
 *   <li>PERSONAL_DATA and FINANCIAL_DATA are BLOCKED. The only way to allow either is the deployment setting
 *       {@code alphavyne.ai.egress.override-data-classes} (AI_EGRESS_OVERRIDE_DATA_CLASSES); it is logged at start-up and every call that relies on it carries
 *       "POLICY OVERRIDE" in its audit entry;</li>
 *   <li>plain {@code http://} only for a loopback or private-network endpoint: an IP literal in 127/8, ::1, 10/8, 172.16/12, 192.168/16 or fc00::/7, "localhost",
 *       or a host name listed in {@code alphavyne.ai.egress.private-http-hosts} (a name cannot be proven private without a lookup, so it is listed, not guessed).</li>
 * </ul>
 * Redaction (see {@link Redactor}) is a best-effort filter, NOT a control: it is never a reason to allow a blocked class.
 */
@Component
public class AiEgressPolicy {
    private static final Logger log = LoggerFactory.getLogger(AiEgressPolicy.class);
    public static final String REDACTION_LABEL = "Best effort, not a control: pattern matching misses names, free text and anything it has no rule for. It never makes a blocked data class safe to send.";

    private final Set<String> override;
    private final Set<String> privateHosts;

    public AiEgressPolicy(@Value("${alphavyne.ai.egress.override-data-classes:}") String overrideClasses,
                          @Value("${alphavyne.ai.egress.private-http-hosts:localhost}") String privateHttpHosts) {
        this.override = csv(overrideClasses, true);
        this.privateHosts = csv(privateHttpHosts, false);
        for (String c : override) if (!AiEgress.DATA_CLASSES.contains(c) || c.equals(AiEgress.BUSINESS)) throw new IllegalStateException("alphavyne.ai.egress.override-data-classes: '" + c + "' is not an overridable data class (use PERSONAL_DATA and/or FINANCIAL_DATA)");
        if (!override.isEmpty()) log.warn("AI EGRESS POLICY OVERRIDE ACTIVE: {} may be sent to an external AI provider (AI_EGRESS_OVERRIDE_DATA_CLASSES). Default policy blocks them; every call that uses the override is audited as POLICY OVERRIDE.", override);
    }

    /** The default policy: BUSINESS_DATA only, no override, http only for loopback / private literals and "localhost". */
    public static AiEgressPolicy defaults() { return new AiEgressPolicy("", "localhost"); }

    private static Set<String> csv(String s, boolean upper) {
        if (s == null) return Set.of();
        return Arrays.stream(s.split(",")).map(String::trim).filter(x -> !x.isEmpty()).map(x -> upper ? x.toUpperCase(Locale.ROOT) : x.toLowerCase(Locale.ROOT)).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** Classes that may leave the network: BUSINESS_DATA plus whatever the deployment explicitly overrode. */
    public Set<String> allowedClasses() {
        Set<String> a = new TreeSet<>(override);
        a.add(AiEgress.BUSINESS);
        return a;
    }

    public Set<String> overrideClasses() { return new TreeSet<>(override); }
    public boolean overrideActive() { return !override.isEmpty(); }
    public boolean allows(String dataClass) { return allowedClasses().contains(dataClass); }

    /** The subset of {@code classes} that is blocked by the policy. */
    public Set<String> blocked(Set<String> classes) {
        Set<String> b = new TreeSet<>();
        for (String c : classes) if (!allows(c)) b.add(c);
        return b;
    }

    /** The classes in {@code classes} that are allowed only because of the override. */
    public Set<String> reliesOnOverride(Set<String> classes) {
        Set<String> r = new TreeSet<>();
        for (String c : classes) if (override.contains(c)) r.add(c);
        return r;
    }

    /** Null if the endpoint is acceptable, else the reason. https is always acceptable; http only for a loopback / private-network host. */
    public String endpointProblem(String endpoint) {
        if (endpoint == null || endpoint.isBlank()) return null;
        String low = endpoint.trim().toLowerCase(Locale.ROOT);
        if (low.startsWith("https://")) return null;
        if (!low.startsWith("http://")) return "Endpoint must start with https:// (or http:// for a model server on your own network).";
        String host;
        try { host = URI.create(endpoint.trim()).getHost(); } catch (IllegalArgumentException e) { return "Endpoint is not a valid URL."; }
        if (host == null) return "Endpoint is not a valid URL.";
        host = host.toLowerCase(Locale.ROOT);
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
        if (isPrivateLiteral(host) || host.equals("localhost") || privateHosts.contains(host)) return null;
        return "Plain http:// is only allowed for a loopback or private-network endpoint (127.x, 10.x, 172.16-31.x, 192.168.x, ::1, localhost, or a host listed in AI_EGRESS_PRIVATE_HTTP_HOSTS); use https:// for '" + host + "'.";
    }

    static boolean isPrivateLiteral(String host) {
        if (host.equals("::1")) return true;
        if (host.contains(":")) return host.startsWith("fc") || host.startsWith("fd");   // fc00::/7 unique local
        String[] p = host.split("\\.");
        if (p.length != 4) return false;
        int[] o = new int[4];
        for (int i = 0; i < 4; i++) {
            try { o[i] = Integer.parseInt(p[i]); } catch (NumberFormatException e) { return false; }
            if (o[i] < 0 || o[i] > 255 || !String.valueOf(o[i]).equals(p[i])) return false;
        }
        return o[0] == 127 || o[0] == 10 || (o[0] == 172 && o[1] >= 16 && o[1] <= 31) || (o[0] == 192 && o[1] == 168);
    }

    public List<String> blockedClassesView() { return AiEgress.DATA_CLASSES.stream().filter(c -> !allows(c)).toList(); }
}
