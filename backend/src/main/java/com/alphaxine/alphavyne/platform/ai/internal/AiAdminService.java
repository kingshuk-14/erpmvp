package com.alphaxine.alphavyne.platform.ai.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Admin Console backend for AI settings. Every change is audited. Credentials are only ever references to environment variables. */
@Service
public class AiAdminService {
    static final Pattern ID = Pattern.compile("[a-z][a-z0-9_-]{1,39}");
    static final Pattern USE_CASE = Pattern.compile("[a-z][a-z0-9_.-]{1,39}");
    static final Pattern CRED = Pattern.compile("(env:[A-Z][A-Z0-9_]*(,env:[A-Z][A-Z0-9_]*)*)?");
    static final Set<String> KINDS = Set.of("OPENAI_COMPATIBLE", "AZURE_OPENAI", "ANTHROPIC", "AWS_BEDROCK", "GOOGLE_VERTEX");
    public static final List<String> USE_CASES = List.of("copilot");
    static final String RULES_KEY = "redaction.rules";

    public record ProviderInput(String kind, String endpoint, String model, String credentialRef, List<String> dataClasses, String region, String project,
                                String apiVersion, Integer timeoutSeconds, Integer maxRetries, Integer callsPerMinute, Long tokensPerDay) {}

    public record ProviderView(String id, String kind, boolean enabled, String endpoint, String model, String credentialRef, boolean credentialAvailable,
                               List<String> dataClasses, String region, String project, String apiVersion, int timeoutSeconds, int maxRetries,
                               int callsPerMinute, long tokensPerDay) {}

    /** What the deployment's egress policy allows (read-only here: it is environment configuration), for the Admin Console. */
    public record EgressPolicyView(List<String> allowedDataClasses, List<String> blockedDataClasses, boolean overrideActive, List<String> overrideDataClasses, boolean singleExternalProvider,
                                   String redactionLabel) {}

    public record SettingsView(boolean defaultDeny, List<String> kinds, List<String> dataClasses, List<String> useCases, List<ProviderView> providers,
                               Map<String, String> routes, List<Redactor.Rule> redactionRules, boolean redactionIsDefault, EgressPolicyView egressPolicy) {}

    private final AiStore store;
    private final AuditLog audit;
    private final SecretResolver secrets;
    private final AiEgressPolicy policy;

    public AiAdminService(AiStore store, AuditLog audit, SecretResolver secrets, AiEgressPolicy policy) {
        this.store = store;
        this.audit = audit;
        this.secrets = secrets;
        this.policy = policy;
    }

    public AiEgressPolicy policy() { return policy; }

    public SettingsView view() {
        boolean custom = store.setting(RULES_KEY).isPresent();
        return new SettingsView(true, new ArrayList<>(new TreeSet<>(KINDS)), AiEgress.DATA_CLASSES, USE_CASES,
                store.providers().stream().map(this::view).toList(), store.routes(), rules(), !custom,
                new EgressPolicyView(new ArrayList<>(policy.allowedClasses()), policy.blockedClassesView(), policy.overrideActive(), new ArrayList<>(policy.overrideClasses()), true, AiEgressPolicy.REDACTION_LABEL));
    }

    private ProviderView view(AiStore.Provider p) {
        boolean cred = p.credentialRef().isBlank() ? p.kind().equals("OPENAI_COMPATIBLE")
                : java.util.Arrays.stream(p.credentialRef().split(",")).allMatch(r -> secrets.resolve(r.trim()) != null || (p.kind().equals("AWS_BEDROCK") && r.equals(p.credentialRef().split(",")[Math.min(2, p.credentialRef().split(",").length - 1)]) && p.credentialRef().split(",").length > 2));
        return new ProviderView(p.id(), p.kind(), p.enabled(), p.endpoint(), p.model(), p.credentialRef(), cred, new ArrayList<>(new TreeSet<>(p.dataClasses())),
                p.region(), p.project(), p.apiVersion(), p.timeoutSeconds(), p.maxRetries(), p.callsPerMinute(), p.tokensPerDay());
    }

    @Transactional
    public ProviderView saveProvider(String id, ProviderInput in, String actor) {
        List<String> errors = new ArrayList<>();
        if (id == null || !ID.matcher(id).matches()) errors.add("Provider id must be 2-40 characters: lower-case letters, digits, - and _.");
        if (in == null || in.kind() == null || !KINDS.contains(in.kind())) errors.add("Unknown provider kind.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        String kind = in.kind();
        String endpoint = blank(in.endpoint());
        if (in.model() == null || in.model().isBlank()) errors.add("Model (or deployment) name is required.");
        String cred = in.credentialRef() == null ? "" : in.credentialRef().replace(" ", "");
        if (!CRED.matcher(cred).matches()) errors.add("Credentials are never entered here: give environment variable references such as env:OPENAI_API_KEY (comma separated for several).");
        if (endpoint != null) {
            String why = policy.endpointProblem(endpoint);
            if (why != null) errors.add(why);
            else if (!kind.equals("OPENAI_COMPATIBLE") && !endpoint.toLowerCase().startsWith("https://")) errors.add("Endpoint must start with https://.");
        }
        if ((kind.equals("OPENAI_COMPATIBLE") || kind.equals("AZURE_OPENAI")) && endpoint == null) errors.add("Endpoint is required for this provider kind.");
        if (!kind.equals("OPENAI_COMPATIBLE") && cred.isBlank()) errors.add("A credential reference is required for this provider kind.");
        if (kind.equals("AWS_BEDROCK") && cred.split(",").length < 2) errors.add("Bedrock needs env references for the access key id and the secret access key (and optionally a session token).");
        if (kind.equals("GOOGLE_VERTEX") && blank(in.project()) == null) errors.add("Google project id is required for Vertex AI.");
        Set<String> classes = new TreeSet<>();
        if (in.dataClasses() != null) for (String c : in.dataClasses()) {
            if (!AiEgress.DATA_CLASSES.contains(c)) errors.add("Unknown data class: " + c);
            else if (!policy.allows(c)) errors.add(c + " is blocked by the AI egress policy (only BUSINESS_DATA may leave the network). It can only be allowed by the deployment setting AI_EGRESS_OVERRIDE_DATA_CLASSES, which is logged.");
            else classes.add(c);
        }
        int timeout = range(errors, "Timeout (seconds)", in.timeoutSeconds(), 30, 1, 300);
        int retries = range(errors, "Retries", in.maxRetries(), 2, 0, 5);
        int cpm = range(errors, "Calls per minute", in.callsPerMinute(), 30, 1, 10_000);
        long tpd = in.tokensPerDay() == null ? 200_000 : in.tokensPerDay();
        if (tpd < 1 || tpd > 1_000_000_000L) errors.add("Tokens per day must be between 1 and 1,000,000,000.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);

        AiStore.Provider old = store.provider(id).orElse(null);
        boolean enabled = old != null && old.enabled();
        boolean reapprove = old != null && old.enabled() && (!old.kind().equals(kind) || !java.util.Objects.equals(old.endpoint(), endpoint)
                || !old.model().equals(in.model().trim()) || !old.credentialRef().equals(cred));
        if (reapprove) enabled = false;       // a changed destination or credential must be re-enabled on purpose
        if (classes.isEmpty()) enabled = false;
        AiStore.Provider n = new AiStore.Provider(id, kind, enabled, endpoint, in.model().trim(), cred, classes, blank(in.region()), blank(in.project()),
                blank(in.apiVersion()), timeout, retries, cpm, tpd);
        store.saveProvider(n);
        Set<String> viaOverride = policy.reliesOnOverride(classes);
        audit.record(AuditEvent.of(actor, "ai", old == null ? "PROVIDER_CREATED" : "PROVIDER_CHANGED", "ai_provider", id).withBefore(old == null ? null : snap(old)).withAfter(snap(n))
                .withDetail((reapprove ? "destination or credential changed: provider switched off, enable it again" : "") + (viaOverride.isEmpty() ? "" : "; POLICY OVERRIDE: " + String.join(",", viaOverride) + " allowed only by AI_EGRESS_OVERRIDE_DATA_CLASSES")));
        return view(n);
    }

    @Transactional
    public ProviderView setEnabled(String id, boolean enabled, String actor) {
        AiStore.Provider p = store.provider(id).orElseThrow(() -> new PlatformException.NotFound("Provider not found."));
        if (enabled && p.dataClasses().isEmpty()) throw new PlatformException.Invalid("Choose at least one data class this provider may receive before enabling it.");
        if (enabled) {
            Set<String> blocked = policy.blocked(p.dataClasses());
            if (!blocked.isEmpty()) throw new PlatformException.Invalid("Provider '" + id + "' is configured for " + String.join(", ", blocked) + ", which the AI egress policy blocks. Remove the class before enabling.");
            String why = policy.endpointProblem(p.endpoint());
            if (why != null) throw new PlatformException.Invalid(why);
            for (AiStore.Provider other : store.providers()) {
                if (!other.id().equals(id) && other.enabled()) throw new PlatformException.Invalid("Only one external AI provider may be enabled (policy: BUSINESS_DATA goes to one provider only); '" + other.id() + "' is enabled. Disable it first.");
            }
        }
        AiStore.Provider n = new AiStore.Provider(p.id(), p.kind(), enabled, p.endpoint(), p.model(), p.credentialRef(), p.dataClasses(), p.region(), p.project(),
                p.apiVersion(), p.timeoutSeconds(), p.maxRetries(), p.callsPerMinute(), p.tokensPerDay());
        store.saveProvider(n);
        audit.record(AuditEvent.of(actor, "ai", enabled ? "PROVIDER_ENABLED" : "PROVIDER_DISABLED", "ai_provider", id).withDetail("data classes=" + String.join(",", p.dataClasses())));
        return view(n);
    }

    @Transactional
    public void setRoute(String useCase, String providerId, String actor) {
        if (useCase == null || !USE_CASE.matcher(useCase).matches() || !USE_CASES.contains(useCase)) throw new PlatformException.Invalid("Unknown use case.");
        if (providerId != null && !providerId.isBlank() && !providerId.equals("stub") && store.provider(providerId).isEmpty()) throw new PlatformException.Invalid("Unknown provider.");
        boolean clear = providerId == null || providerId.isBlank();
        store.setRoute(useCase, clear ? null : providerId);
        audit.record(AuditEvent.of(actor, "ai", "ROUTE_CHANGED", "ai_route", useCase).withDetail(clear ? "back to the configured default" : "provider=" + providerId));
    }

    // ---- redaction ----------------------------------------------------------------------------------------------------

    public List<Redactor.Rule> rules() {
        return store.setting(RULES_KEY).map(j -> {
            List<Redactor.Rule> out = new ArrayList<>();
            for (Object o : (List<?>) Json.parse(j)) {
                Map<?, ?> m = (Map<?, ?>) o;
                out.add(new Redactor.Rule(String.valueOf(m.get("name")), String.valueOf(m.get("pattern")), String.valueOf(m.get("replacement")), !Boolean.FALSE.equals(m.get("enabled"))));
            }
            return out;
        }).orElse(Redactor.DEFAULTS);
    }

    public Redactor redactor() { return new Redactor(rules()); }

    @Transactional
    public List<Redactor.Rule> setRules(List<Redactor.Rule> rules, String actor) {
        List<String> errors = new ArrayList<>();
        Set<String> names = new TreeSet<>();
        if (rules == null || rules.size() > 50) throw new PlatformException.Invalid("Between 0 and 50 redaction rules.");
        for (Redactor.Rule r : rules) {
            String e = Redactor.validate(r);
            if (e != null) errors.add(e);
            else if (!names.add(r.name())) errors.add("Duplicate rule name " + r.name() + ".");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        List<Object> json = new ArrayList<>();
        for (Redactor.Rule r : rules) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", r.name()); m.put("pattern", r.pattern()); m.put("replacement", r.replacement()); m.put("enabled", r.enabled());
            json.add(m);
        }
        store.setSetting(RULES_KEY, Json.write(json));
        audit.record(AuditEvent.of(actor, "ai", "REDACTION_RULES_CHANGED", "ai_setting", RULES_KEY).withDetail(rules.size() + " rules, " + rules.stream().filter(Redactor.Rule::enabled).count() + " enabled"));
        return rules;
    }

    public List<AiStore.Usage> usage(int limit) { return store.usage(Math.max(1, Math.min(limit, 500))); }

    private static Map<String, Object> snap(AiStore.Provider p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", p.kind()); m.put("enabled", p.enabled()); m.put("endpoint", p.endpoint()); m.put("model", p.model());
        m.put("credentialRef", p.credentialRef()); m.put("dataClasses", new ArrayList<>(new TreeSet<>(p.dataClasses())));
        m.put("callsPerMinute", (long) p.callsPerMinute()); m.put("tokensPerDay", p.tokensPerDay());
        return m;
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static int range(List<String> errors, String label, Integer v, int def, int lo, int hi) {
        int x = v == null ? def : v;
        if (x < lo || x > hi) errors.add(label + " must be between " + lo + " and " + hi + ".");
        return x;
    }
}
