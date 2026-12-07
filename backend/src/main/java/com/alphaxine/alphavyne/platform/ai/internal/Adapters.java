package com.alphaxine.alphavyne.platform.ai.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.net.URI;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The wire formats of the supported providers. None of them was ever called against the real service (see docs/STATUS.md). */
public final class Adapters {
    private Adapters() {}

    public static AiProvider create(AiStore.Provider cfg, HttpTransport t, SecretResolver s, Clock clock) {
        return switch (cfg.kind()) {
            case "OPENAI_COMPATIBLE" -> new OpenAiCompatible(cfg, t, s, false);
            case "AZURE_OPENAI" -> new OpenAiCompatible(cfg, t, s, true);
            case "ANTHROPIC" -> new Anthropic(cfg, t, s);
            case "AWS_BEDROCK" -> new Bedrock(cfg, t, s, clock);
            case "GOOGLE_VERTEX" -> new Vertex(cfg, t, s);
            default -> throw new PlatformException(409, "Unknown provider kind " + cfg.kind());
        };
    }

    // ---- OpenAI chat-completions (generic endpoint and Azure OpenAI) ----------------------------------------------------

    public static final class OpenAiCompatible extends HttpAiProvider {
        private final boolean azure;
        OpenAiCompatible(AiStore.Provider cfg, HttpTransport t, SecretResolver s, boolean azure) { super(cfg, t, s); this.azure = azure; }

        @Override protected String url(String body) {
            if (azure) return base("") + "/openai/deployments/" + cfg.model() + "/chat/completions?api-version=" + (cfg.apiVersion() == null ? "2024-06-01" : cfg.apiVersion());
            return base("") + "/chat/completions";
        }

        @Override protected Map<String, String> headers(String body) {
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Content-Type", "application/json");
            if (!cfg.credentialRef().isBlank()) {
                String key = need(cfg.credentialRef().split(",")[0].trim(), "API key");
                if (azure) h.put("api-key", key); else h.put("Authorization", "Bearer " + key);
            }
            return h;
        }

        @Override protected String body(Request r) {
            List<Object> msgs = new ArrayList<>();
            msgs.add(Map.of("role", "system", "content", r.systemPrompt()));
            for (String[] t : turns(r)) msgs.add(Map.of("role", t[0], "content", t[1]));
            Map<String, Object> b = new LinkedHashMap<>();
            if (!azure) b.put("model", cfg.model());
            b.put("messages", msgs);
            if (!r.tools().isEmpty()) {
                List<Object> tools = new ArrayList<>();
                for (ToolSpec t : r.tools()) tools.add(Map.of("type", "function", "function", Map.of("name", wire(t.name()), "description", t.description(), "parameters", schema(t))));
                b.put("tools", tools);
            }
            return Json.write(b);
        }

        @Override protected Result parse(Map<String, Object> reply) {
            Map<String, Object> usage = obj(reply.get("usage"));
            Map<String, Object> msg = obj(obj(list(reply.get("choices")).get(0)).get("message"));
            List<Object> calls = list(msg.get("tool_calls"));
            Step step;
            if (!calls.isEmpty()) {
                Map<String, Object> fn = obj(obj(calls.get(0)).get("function"));
                Object a = fn.get("arguments");
                Map<String, Object> args = a instanceof String s && !s.isBlank() ? Json.parseObject(s) : Map.of();
                step = new ToolCall(unwire(String.valueOf(fn.get("name"))), args);
            } else {
                step = new Answer(String.valueOf(msg.getOrDefault("content", "")));
            }
            return new Result(step, num(usage.get("prompt_tokens")), num(usage.get("completion_tokens")));
        }
    }

    // ---- Anthropic Messages API -----------------------------------------------------------------------------------------

    public static final class Anthropic extends HttpAiProvider {
        Anthropic(AiStore.Provider cfg, HttpTransport t, SecretResolver s) { super(cfg, t, s); }

        @Override protected String url(String body) { return base("https://api.anthropic.com") + "/v1/messages"; }

        @Override protected Map<String, String> headers(String body) {
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Content-Type", "application/json");
            h.put("anthropic-version", cfg.apiVersion() == null || cfg.apiVersion().isBlank() ? "2023-06-01" : cfg.apiVersion());
            h.put("x-api-key", need(cfg.credentialRef().split(",")[0].trim(), "API key"));
            return h;
        }

        @Override protected String body(Request r) {
            List<Object> msgs = new ArrayList<>();
            for (String[] t : turns(r)) msgs.add(Map.of("role", t[0], "content", t[1]));
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("model", cfg.model());
            b.put("max_tokens", 1024);
            b.put("system", r.systemPrompt());
            b.put("messages", msgs);
            if (!r.tools().isEmpty()) {
                List<Object> tools = new ArrayList<>();
                for (ToolSpec t : r.tools()) tools.add(Map.of("name", wire(t.name()), "description", t.description(), "input_schema", schema(t)));
                b.put("tools", tools);
            }
            return Json.write(b);
        }

        @Override protected Result parse(Map<String, Object> reply) {
            Map<String, Object> usage = obj(reply.get("usage"));
            StringBuilder text = new StringBuilder();
            for (Object o : list(reply.get("content"))) {
                Map<String, Object> blk = obj(o);
                if ("tool_use".equals(blk.get("type"))) return new Result(new ToolCall(unwire(String.valueOf(blk.get("name"))), obj(blk.get("input"))),
                        num(usage.get("input_tokens")), num(usage.get("output_tokens")));
                if ("text".equals(blk.get("type"))) text.append(blk.get("text"));
            }
            return new Result(new Answer(text.toString()), num(usage.get("input_tokens")), num(usage.get("output_tokens")));
        }
    }

    // ---- AWS Bedrock Converse API (SigV4) ---------------------------------------------------------------------------------

    public static final class Bedrock extends HttpAiProvider {
        private final Clock clock;
        Bedrock(AiStore.Provider cfg, HttpTransport t, SecretResolver s, Clock clock) { super(cfg, t, s); this.clock = clock; }

        private String region() { return cfg.region() == null || cfg.region().isBlank() ? "us-east-1" : cfg.region(); }
        private String root() { return base("https://bedrock-runtime." + region() + ".amazonaws.com"); }

        @Override protected String url(String body) { return root() + "/model/" + cfg.model() + "/converse"; }

        @Override protected Map<String, String> headers(String body) {
            // credential_ref = "env:ACCESS_KEY_ID,env:SECRET_ACCESS_KEY[,env:SESSION_TOKEN]"
            String ak = need(refAt(0), "access key id"), sk = need(refAt(1), "secret access key");
            String st = refAt(2) == null ? null : secrets.resolve(refAt(2));
            URI u = URI.create(url(body));
            String host = u.getPort() > 0 ? u.getHost() + ":" + u.getPort() : u.getHost();
            Map<String, String> h = new LinkedHashMap<>(AwsSigV4.sign("POST", host, u.getRawPath(), "", body, region(), "bedrock", ak, sk, st, clock.instant()));
            h.put("Content-Type", "application/json");
            return h;
        }

        private String refAt(int i) { String[] p = cfg.credentialRef().split(","); return i < p.length ? p[i].trim() : null; }

        @Override protected String body(Request r) {
            List<Object> msgs = new ArrayList<>();
            for (String[] t : turns(r)) msgs.add(Map.of("role", t[0], "content", List.of(Map.of("text", t[1]))));
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("system", List.of(Map.of("text", r.systemPrompt())));
            b.put("messages", msgs);
            b.put("inferenceConfig", Map.of("maxTokens", 1024));
            if (!r.tools().isEmpty()) {
                List<Object> tools = new ArrayList<>();
                for (ToolSpec t : r.tools()) tools.add(Map.of("toolSpec", Map.of("name", wire(t.name()), "description", t.description(), "inputSchema", Map.of("json", schema(t)))));
                b.put("toolConfig", Map.of("tools", tools));
            }
            return Json.write(b);
        }

        @Override protected Result parse(Map<String, Object> reply) {
            Map<String, Object> usage = obj(reply.get("usage"));
            long in = num(usage.get("inputTokens")), out = num(usage.get("outputTokens"));
            StringBuilder text = new StringBuilder();
            for (Object o : list(obj(obj(reply.get("output")).get("message")).get("content"))) {
                Map<String, Object> blk = obj(o);
                if (blk.get("toolUse") != null) {
                    Map<String, Object> tu = obj(blk.get("toolUse"));
                    return new Result(new ToolCall(unwire(String.valueOf(tu.get("name"))), obj(tu.get("input"))), in, out);
                }
                if (blk.get("text") != null) text.append(blk.get("text"));
            }
            return new Result(new Answer(text.toString()), in, out);
        }
    }

    // ---- Google Vertex AI generateContent ----------------------------------------------------------------------------------

    public static final class Vertex extends HttpAiProvider {
        Vertex(AiStore.Provider cfg, HttpTransport t, SecretResolver s) { super(cfg, t, s); }

        private String region() { return cfg.region() == null || cfg.region().isBlank() ? "us-central1" : cfg.region(); }

        @Override protected String url(String body) {
            return base("https://" + region() + "-aiplatform.googleapis.com") + "/v1/projects/" + cfg.project() + "/locations/" + region()
                    + "/publishers/google/models/" + cfg.model() + ":generateContent";
        }

        /** The OAuth2 access token comes from the environment (for example refreshed by the platform from a workload identity); no key file is read. */
        @Override protected Map<String, String> headers(String body) {
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Content-Type", "application/json");
            h.put("Authorization", "Bearer " + need(cfg.credentialRef().split(",")[0].trim(), "access token"));
            return h;
        }

        @Override protected String body(Request r) {
            List<Object> contents = new ArrayList<>();
            for (String[] t : turns(r)) contents.add(Map.of("role", "assistant".equals(t[0]) ? "model" : "user", "parts", List.of(Map.of("text", t[1]))));
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("systemInstruction", Map.of("parts", List.of(Map.of("text", r.systemPrompt()))));
            b.put("contents", contents);
            if (!r.tools().isEmpty()) {
                List<Object> decl = new ArrayList<>();
                for (ToolSpec t : r.tools()) decl.add(Map.of("name", wire(t.name()), "description", t.description(), "parameters", schemaUpper(t)));
                b.put("tools", List.of(Map.of("functionDeclarations", decl)));
            }
            return Json.write(b);
        }

        private static Map<String, Object> schemaUpper(ToolSpec t) {
            Map<String, Object> props = new LinkedHashMap<>();
            for (String p : t.parameters()) props.put(p, Map.of("type", "STRING"));
            return Map.of("type", "OBJECT", "properties", props);
        }

        @Override protected Result parse(Map<String, Object> reply) {
            Map<String, Object> usage = obj(reply.get("usageMetadata"));
            long in = num(usage.get("promptTokenCount")), out = num(usage.get("candidatesTokenCount"));
            StringBuilder text = new StringBuilder();
            Map<String, Object> cand = obj(list(reply.get("candidates")).get(0));
            for (Object o : list(obj(cand.get("content")).get("parts"))) {
                Map<String, Object> part = obj(o);
                if (part.get("functionCall") != null) {
                    Map<String, Object> fc = obj(part.get("functionCall"));
                    return new Result(new ToolCall(unwire(String.valueOf(fc.get("name"))), obj(fc.get("args"))), in, out);
                }
                if (part.get("text") != null) text.append(part.get("text"));
            }
            return new Result(new Answer(text.toString()), in, out);
        }
    }
}
