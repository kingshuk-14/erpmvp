package com.alphaxine.alphavyne.platform.ai.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Base of the cloud / remote adapters. Subclasses only know their provider's wire format: {@link #url}, {@link #headers} and
 * {@link #body}, and how to read the reply. Tool names are sent with "." replaced by "__" (providers restrict the characters) and mapped back.
 * Earlier tool exchanges are replayed as plain text turns, so no provider-specific tool-call ids are needed.
 */
public abstract class HttpAiProvider implements AiProvider {
    protected final AiStore.Provider cfg;
    protected final HttpTransport transport;
    protected final SecretResolver secrets;

    protected HttpAiProvider(AiStore.Provider cfg, HttpTransport transport, SecretResolver secrets) {
        this.cfg = cfg;
        this.transport = transport;
        this.secrets = secrets;
    }

    @Override public String id() { return cfg.id(); }
    @Override public boolean external() { return true; }
    @Override public Step next(Request request) { return nextWithUsage(request).step(); }

    protected abstract String url(String body);
    protected abstract Map<String, String> headers(String body);
    protected abstract String body(Request r);
    protected abstract Result parse(Map<String, Object> reply);

    @Override
    public Result nextWithUsage(Request request) {
        String body = body(request);
        String url = url(body);
        HttpTransport.Response resp;
        try {
            resp = transport.post(url, headers(body), body, cfg.timeoutSeconds(), cfg.maxRetries());
        } catch (HttpTransport.ProviderException e) {
            throw new PlatformException(502, "AI provider '" + cfg.id() + "' failed: " + e.getMessage());
        }
        try {
            return parse(Json.parseObject(resp.body()));
        } catch (RuntimeException e) {
            if (e instanceof PlatformException) throw e;
            throw new PlatformException(502, "AI provider '" + cfg.id() + "' returned a reply that could not be understood.");
        }
    }

    // ---- helpers shared by the adapters --------------------------------------------------------------------------

    protected static String wire(String tool) { return tool.replace(".", "__"); }
    protected static String unwire(String name) { return name.replace("__", "."); }

    /** Alternating user/assistant turns (consecutive same-role turns merged). */
    protected static List<String[]> turns(Request r) {
        List<String[]> out = new ArrayList<>();
        for (Message m : r.messages()) {
            String role = "ASSISTANT".equals(m.role()) ? "assistant" : "user";
            String text = "TOOL".equals(m.role()) ? "Result of tool " + m.toolName() + ":\n" + m.content() : m.content();
            if (!out.isEmpty() && out.get(out.size() - 1)[0].equals(role)) out.get(out.size() - 1)[1] += "\n\n" + text;
            else out.add(new String[] {role, text});
        }
        return out;
    }

    protected static Map<String, Object> schema(ToolSpec t) {
        Map<String, Object> props = new LinkedHashMap<>();
        for (String p : t.parameters()) props.put(p, Map.of("type", "string"));
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("type", "object");
        s.put("properties", props);
        return s;
    }

    @SuppressWarnings("unchecked")
    protected static Map<String, Object> obj(Object o) { return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of(); }

    @SuppressWarnings("unchecked")
    protected static List<Object> list(Object o) { return o instanceof List<?> l ? (List<Object>) l : List.of(); }

    protected static long num(Object o) { return o instanceof Number n ? n.longValue() : 0; }

    protected String need(String ref, String what) {
        String v = secrets.resolve(ref);
        if (v == null) throw new PlatformException(409, "AI provider '" + cfg.id() + "': the " + what + " is not available in the environment (credential reference " + ref + "). Nothing was sent.");
        return v;
    }

    protected String base(String fallback) {
        String e = cfg.endpoint() == null || cfg.endpoint().isBlank() ? fallback : cfg.endpoint();
        return e.endsWith("/") ? e.substring(0, e.length() - 1) : e;
    }
}
