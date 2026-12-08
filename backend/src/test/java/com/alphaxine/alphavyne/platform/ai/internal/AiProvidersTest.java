package com.alphaxine.alphavyne.platform.ai.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.platform.ai.api.AiPermissions;
import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryAiStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * Adapter wire formats against a LOCAL fake HTTP server (a JDK HttpServer on loopback) that answers in each provider's documented response
 * shape. The REAL endpoints (OpenAI-compatible, Azure OpenAI, Anthropic, AWS Bedrock, Google Vertex) were never called: no credentials, no network.
 */
class AiProvidersTest {
    record Seen(String method, String path, String query, Map<String, String> headers, String body) {}

    /** Fake provider endpoint: records each request and answers with the next scripted (status, body). */
    static final class Fake implements AutoCloseable {
        final HttpServer server;
        final List<Seen> seen = new CopyOnWriteArrayList<>();
        final List<Object[]> script = new ArrayList<>();
        int sleepMillis = 0;

        Fake() throws Exception {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", ex -> {
                Map<String, String> h = new LinkedHashMap<>();
                ex.getRequestHeaders().forEach((k, v) -> h.put(k.toLowerCase(), v.get(0)));
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                seen.add(new Seen(ex.getRequestMethod(), ex.getRequestURI().getRawPath(), ex.getRequestURI().getRawQuery(), h, body));
                if (sleepMillis > 0) { try { Thread.sleep(sleepMillis); } catch (InterruptedException ignored) { } }
                Object[] r = script.size() > 1 ? script.remove(0) : script.get(0);
                byte[] out = String.valueOf(r[1]).getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                try { ex.sendResponseHeaders((Integer) r[0], out.length); ex.getResponseBody().write(out); } catch (java.io.IOException ignored) { }
                ex.close();
            });
            server.start();
        }
        Fake reply(int status, String body) { script.add(new Object[] {status, body}); return this; }
        String url() { return "http://127.0.0.1:" + server.getAddress().getPort(); }
        Map<String, Object> bodyJson(int i) { return Json.parseObject(seen.get(i).body()); }
        @Override public void close() { server.stop(0); }
    }

    private static final Map<String, String> ENV = Map.of("OPENAI_KEY", "sk-test-openai", "AZ_KEY", "az-test", "ANTH_KEY", "an-test",
            "AWS_AK", "AKIDTEST", "AWS_SK", "secret-test", "AWS_TOKEN", "tok-test", "GCP_TOKEN", "ya29.test");
    private static final SecretResolver SECRETS = new SecretResolver() { @Override protected String getenv(String n) { return ENV.get(n); } };
    private final TestEnv env = new TestEnv();
    private final JdkHttpTransport transport = new JdkHttpTransport(5);

    private static AiStore.Provider cfg(String id, String kind, String endpoint, String model, String cred, Set<String> classes) {
        return new AiStore.Provider(id, kind, true, endpoint, model, cred, classes, "eu-west-1", "proj-1", null, 2, 2, 30, 200_000);
    }

    private static final AiProvider.Request REQ = new AiProvider.Request("system text",
            List.of(new AiProvider.Message("USER", "show trial balance", null), new AiProvider.Message("ASSISTANT", "call fi.get_trial_balance", "fi.get_trial_balance"),
                    new AiProvider.Message("TOOL", "<tool_result name=\"fi.get_trial_balance\">{\"ok\":1}</tool_result>", "fi.get_trial_balance")),
            List.of(new AiProvider.ToolSpec("fi.get_trial_balance", "Trial balance", List.of("framework"))));

    private AiProvider provider(AiStore.Provider c) { return Adapters.create(c, transport, SECRETS, env.clock); }

    // ---- OpenAI-compatible ------------------------------------------------------------------------------------------

    @Test void openAiCompatibleWireFormat() throws Exception {
        try (Fake f = new Fake()) {
            f.reply(200, "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"tool_calls\":[{\"id\":\"c1\",\"type\":\"function\",\"function\":{\"name\":\"fi__get_trial_balance\",\"arguments\":\"{\\\"framework\\\":\\\"IND_AS\\\"}\"}}]}}],\"usage\":{\"prompt_tokens\":11,\"completion_tokens\":3}}");
            AiProvider.Result r = provider(cfg("oa", "OPENAI_COMPATIBLE", f.url() + "/v1", "llama-3", "env:OPENAI_KEY", Set.of("BUSINESS_DATA"))).nextWithUsage(REQ);
            Seen s = f.seen.get(0);
            assertEquals("/v1/chat/completions", s.path());
            assertEquals("Bearer sk-test-openai", s.headers().get("authorization"));
            Map<String, Object> b = f.bodyJson(0);
            assertEquals("llama-3", b.get("model"));
            List<?> msgs = (List<?>) b.get("messages");
            assertEquals("system", ((Map<?, ?>) msgs.get(0)).get("role"));
            assertEquals(4, msgs.size());                                                // system, user, assistant, tool result replayed as a user text turn
            assertTrue(s.body().contains("fi__get_trial_balance") && !s.body().contains("\"fi.get_trial_balance\","));
            assertEquals(new AiProvider.ToolCall("fi.get_trial_balance", Map.of("framework", "IND_AS")), r.step());
            assertEquals(11, r.tokensIn());
            assertEquals(3, r.tokensOut());
        }
        try (Fake f = new Fake()) {
            f.reply(200, "{\"choices\":[{\"message\":{\"content\":\"All good.\"}}]}");
            assertEquals(new AiProvider.Answer("All good."), provider(cfg("oa", "OPENAI_COMPATIBLE", f.url(), "m", "", Set.of())).next(REQ));
            assertFalse(f.seen.get(0).headers().containsKey("authorization"), "keyless on-prem endpoint sends no auth header");
        }
    }

    @Test void azureOpenAiUsesDeploymentPathApiVersionAndApiKeyHeader() throws Exception {
        try (Fake f = new Fake()) {
            f.reply(200, "{\"choices\":[{\"message\":{\"content\":\"hi\"}}],\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":1}}");
            AiStore.Provider c = new AiStore.Provider("az", "AZURE_OPENAI", true, f.url(), "my-deployment", "env:AZ_KEY", Set.of("BUSINESS_DATA"), null, null, "2024-06-01", 2, 0, 30, 1000);
            provider(c).next(REQ);
            assertEquals("/openai/deployments/my-deployment/chat/completions", f.seen.get(0).path());
            assertEquals("api-version=2024-06-01", f.seen.get(0).query());
            assertEquals("az-test", f.seen.get(0).headers().get("api-key"));
            assertFalse(f.bodyJson(0).containsKey("model"));
        }
    }

    // ---- Anthropic ----------------------------------------------------------------------------------------------------

    @Test void anthropicMessagesWireFormat() throws Exception {
        try (Fake f = new Fake()) {
            f.reply(200, "{\"content\":[{\"type\":\"text\",\"text\":\"Checking.\"},{\"type\":\"tool_use\",\"id\":\"t1\",\"name\":\"fi__get_trial_balance\",\"input\":{\"framework\":\"US_GAAP\"}}],\"usage\":{\"input_tokens\":20,\"output_tokens\":7}}")
                    .reply(200, "{\"content\":[{\"type\":\"text\",\"text\":\"Balanced.\"}],\"usage\":{\"input_tokens\":2,\"output_tokens\":1}}");
            AiProvider p = provider(cfg("an", "ANTHROPIC", f.url(), "claude-x", "env:ANTH_KEY", Set.of("BUSINESS_DATA")));
            AiProvider.Result r = p.nextWithUsage(REQ);
            assertEquals("/v1/messages", f.seen.get(0).path());
            assertEquals("an-test", f.seen.get(0).headers().get("x-api-key"));
            assertEquals("2023-06-01", f.seen.get(0).headers().get("anthropic-version"));
            Map<String, Object> b = f.bodyJson(0);
            assertEquals("system text", b.get("system"));
            assertEquals("claude-x", b.get("model"));
            List<?> msgs = (List<?>) b.get("messages");
            assertEquals("user", ((Map<?, ?>) msgs.get(0)).get("role"));
            assertEquals("assistant", ((Map<?, ?>) msgs.get(1)).get("role"));
            assertEquals("user", ((Map<?, ?>) msgs.get(2)).get("role"));              // tool result replayed as a user turn: strict alternation
            assertEquals(new AiProvider.ToolCall("fi.get_trial_balance", Map.of("framework", "US_GAAP")), r.step());
            assertEquals(20, r.tokensIn());
            assertEquals(new AiProvider.Answer("Balanced."), p.next(REQ));
        }
    }

    // ---- AWS Bedrock ----------------------------------------------------------------------------------------------------

    @Test void bedrockConverseWireFormatAndSigV4Headers() throws Exception {
        try (Fake f = new Fake()) {
            f.reply(200, "{\"output\":{\"message\":{\"role\":\"assistant\",\"content\":[{\"toolUse\":{\"toolUseId\":\"x\",\"name\":\"fi__get_trial_balance\",\"input\":{\"framework\":\"IND_AS\"}}}]}},\"usage\":{\"inputTokens\":30,\"outputTokens\":5}}");
            AiProvider.Result r = provider(cfg("bd", "AWS_BEDROCK", f.url(), "anthropic.claude-3-haiku", "env:AWS_AK,env:AWS_SK,env:AWS_TOKEN", Set.of("BUSINESS_DATA"))).nextWithUsage(REQ);
            Seen s = f.seen.get(0);
            assertEquals("/model/anthropic.claude-3-haiku/converse", s.path());
            String auth = s.headers().get("authorization");
            assertTrue(auth.startsWith("AWS4-HMAC-SHA256 Credential=AKIDTEST/20261119/eu-west-1/bedrock/aws4_request, SignedHeaders=host;x-amz-date;x-amz-security-token, Signature="), auth);
            assertEquals("tok-test", s.headers().get("x-amz-security-token"));
            assertEquals("20261119T100000Z", s.headers().get("x-amz-date"));
            Map<String, Object> b = f.bodyJson(0);
            assertTrue(b.containsKey("toolConfig") && b.containsKey("inferenceConfig"));
            assertEquals("system text", ((Map<?, ?>) ((List<?>) b.get("system")).get(0)).get("text"));
            assertEquals(new AiProvider.ToolCall("fi.get_trial_balance", Map.of("framework", "IND_AS")), r.step());
            assertEquals(30, r.tokensIn());
        }
        try (Fake f = new Fake()) {
            f.reply(200, "{\"output\":{\"message\":{\"content\":[{\"text\":\"done\"}]}}}");
            assertEquals(new AiProvider.Answer("done"), provider(cfg("bd", "AWS_BEDROCK", f.url(), "m", "env:AWS_AK,env:AWS_SK", Set.of())).next(REQ));
            assertFalse(f.seen.get(0).headers().containsKey("x-amz-security-token"));
        }
    }

    @Test void sigV4MatchesTheAwsPublishedGetVanillaTestVector() {
        // AWS Signature V4 test suite "get-vanilla"; the signature below is the value published in that suite (recalled, see docs).
        Map<String, String> h = AwsSigV4.sign("GET", "example.amazonaws.com", "/", "", "", "us-east-1", "service", "AKIDEXAMPLE",
                "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY", null, Instant.parse("2015-08-30T12:36:00Z"));
        assertTrue(h.get("Authorization").endsWith("Signature=5fa00fa31553b73ebf1942676e86291e8372ff2a2260956d9b8aae1d763fbf31"), h.get("Authorization"));
    }

    // ---- Google Vertex ----------------------------------------------------------------------------------------------------

    @Test void vertexGenerateContentWireFormat() throws Exception {
        try (Fake f = new Fake()) {
            f.reply(200, "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"functionCall\":{\"name\":\"fi__get_trial_balance\",\"args\":{\"framework\":\"IND_AS\"}}}]}}],\"usageMetadata\":{\"promptTokenCount\":40,\"candidatesTokenCount\":9}}")
                    .reply(200, "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ok\"}]}}]}");
            AiProvider p = provider(cfg("vx", "GOOGLE_VERTEX", f.url(), "gemini-x", "env:GCP_TOKEN", Set.of("BUSINESS_DATA")));
            AiProvider.Result r = p.nextWithUsage(REQ);
            assertEquals("/v1/projects/proj-1/locations/eu-west-1/publishers/google/models/gemini-x:generateContent", f.seen.get(0).path());
            assertEquals("Bearer ya29.test", f.seen.get(0).headers().get("authorization"));
            Map<String, Object> b = f.bodyJson(0);
            assertEquals("model", ((Map<?, ?>) ((List<?>) b.get("contents")).get(1)).get("role"));
            assertTrue(f.seen.get(0).body().contains("functionDeclarations") && f.seen.get(0).body().contains("systemInstruction"));
            assertEquals(new AiProvider.ToolCall("fi.get_trial_balance", Map.of("framework", "IND_AS")), r.step());
            assertEquals(40, r.tokensIn());
            assertEquals(new AiProvider.Answer("ok"), p.next(REQ));
        }
    }

    // ---- transport: retries, timeouts, missing credentials ----------------------------------------------------------------

    @Test void retriesServerErrorsButNotClientErrorsAndHonoursTimeouts() throws Exception {
        try (Fake f = new Fake()) {
            f.reply(503, "{}").reply(429, "{}").reply(200, "{\"choices\":[{\"message\":{\"content\":\"finally\"}}]}");
            assertEquals(new AiProvider.Answer("finally"), provider(cfg("oa", "OPENAI_COMPATIBLE", f.url(), "m", "", Set.of())).next(REQ));
            assertEquals(3, f.seen.size());
        }
        try (Fake f = new Fake()) {
            f.reply(400, "{\"error\":\"bad\"}");
            PlatformException e = assertThrows(PlatformException.class, () -> provider(cfg("oa", "OPENAI_COMPATIBLE", f.url(), "m", "", Set.of())).next(REQ));
            assertEquals(502, e.status());
            assertEquals(1, f.seen.size(), "a 4xx is not retried");
        }
        try (Fake f = new Fake()) {
            f.sleepMillis = 2500;
            f.reply(200, "{}");
            AiStore.Provider c = new AiStore.Provider("oa", "OPENAI_COMPATIBLE", true, f.url(), "m", "", Set.of(), null, null, null, 1, 0, 30, 1000);
            assertEquals(502, assertThrows(PlatformException.class, () -> provider(c).next(REQ)).status());
        }
        assertEquals(502, assertThrows(PlatformException.class, () -> provider(cfg("oa", "OPENAI_COMPATIBLE", "http://127.0.0.1:1", "m", "", Set.of())).next(REQ)).status());
    }

    @Test void aMissingCredentialStopsTheCallBeforeAnythingIsSent() throws Exception {
        try (Fake f = new Fake()) {
            f.reply(200, "{}");
            PlatformException e = assertThrows(PlatformException.class, () -> provider(cfg("an", "ANTHROPIC", f.url(), "m", "env:NOT_SET", Set.of("BUSINESS_DATA"))).next(REQ));
            assertEquals(409, e.status());
            assertEquals(0, f.seen.size());
            assertFalse(e.getMessage().contains("sk-"));
        }
    }

    // ---- default-deny, data classes, redaction, budgets, audit (through the gateway) -----------------------------------------

    private record Rig(InMemoryAiStore store, AiAdminService admin, AiGateway gateway, AiGatewayTest.FakeTrialBalance tb) {}

    private Rig rig() {
        InMemoryAiStore store = new InMemoryAiStore();
        AiAdminService admin = new AiAdminService(store, env.audit, SECRETS, new AiEgressPolicy("PERSONAL_DATA,FINANCIAL_DATA", "localhost"));
        AiRouter router = new AiRouter(store, List.of(new StubProvider()), env.config, transport, SECRETS, env.clock);
        AiGatewayTest.FakeTrialBalance tb = new AiGatewayTest.FakeTrialBalance();
        return new Rig(store, admin, new AiGateway(List.of(tb), router, new AiEgress(admin, store, env.audit, env.clock), env.config, env.audit, env.clock), tb);
    }

    private static final Principal ACC = TestEnv.principal("acc", Set.of(AiPermissions.COPILOT_USE, FiPermissions.REPORT_READ), Map.of());

    private static AiAdminService.ProviderInput input(String kind, String endpoint, List<String> classes) {
        return new AiAdminService.ProviderInput(kind, endpoint, "model-1", "env:OPENAI_KEY", classes, null, null, null, 2, 0, 30, 100_000L);
    }

    @Test void nothingLeavesUntilAnAdministratorEnablesAProviderAndItsDataClasses() throws Exception {
        try (Fake f = new Fake()) {
            f.reply(200, "{\"choices\":[{\"message\":{\"content\":\"hello\"}}]}");
            Rig r = rig();
            // 1. default: the local stub answers, no HTTP at all
            assertEquals("stub", r.gateway().chat("hello", ACC).provider());
            // 2. a configured provider starts DISABLED and route to it is refused
            r.admin().saveProvider("cloud", input("OPENAI_COMPATIBLE", f.url() + "/v1", List.of("BUSINESS_DATA")), "admin");
            assertFalse(r.admin().view().providers().get(0).enabled());
            r.admin().setRoute("copilot", "cloud", "admin");
            assertEquals(409, assertThrows(PlatformException.class, () -> r.gateway().chat("hello", ACC)).status());
            assertEquals(0, f.seen.size(), "default-deny: nothing was sent");
            // 3. enabling without data classes is refused; with a class it works
            r.admin().saveProvider("cloud", input("OPENAI_COMPATIBLE", f.url() + "/v1", List.of()), "admin");
            assertThrows(PlatformException.Invalid.class, () -> r.admin().setEnabled("cloud", true, "admin"));
            r.admin().saveProvider("cloud", input("OPENAI_COMPATIBLE", f.url() + "/v1", List.of("BUSINESS_DATA")), "admin");
            r.admin().setEnabled("cloud", true, "admin");
            AiGateway.ChatResult res = r.gateway().chat("hello", ACC);
            assertEquals("hello", res.answer());
            assertEquals("cloud", res.provider());
            assertEquals(1, f.seen.size());
            // 4. switching it off again stops traffic
            r.admin().setEnabled("cloud", false, "admin");
            assertThrows(PlatformException.class, () -> r.gateway().chat("hello", ACC));
            assertEquals(1, f.seen.size());
            assertEquals(1, env.audit.count("EXTERNAL_CALL"));
            assertEquals(1, env.audit.count("PROVIDER_ENABLED") + env.audit.count("PROVIDER_DISABLED") - 1);
        }
    }

    @Test void dataClassesGateWhichToolResultsMayLeaveAndRedactionRunsBeforeSend() throws Exception {
        try (Fake f = new Fake()) {
            f.reply(200, "{\"choices\":[{\"message\":{\"tool_calls\":[{\"function\":{\"name\":\"fi__get_trial_balance\",\"arguments\":\"{}\"}}]}}],\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":2}}");
            Rig r = rig();
            r.admin().saveProvider("cloud", input("OPENAI_COMPATIBLE", f.url() + "/v1", List.of("BUSINESS_DATA")), "admin");
            r.admin().setEnabled("cloud", true, "admin");
            r.admin().setRoute("copilot", "cloud", "admin");
            String prompt = "mail john.doe@example.com phone +91 98765 43210 iban DE89370400440532013000 pan ABCDE1234F trial balance";
            // first call is fine (business data only, redacted); the model asks for a FINANCIAL tool; the second call is refused: class not enabled
            PlatformException e = assertThrows(PlatformException.Forbidden.class, () -> r.gateway().chat(prompt, ACC));
            assertTrue(e.getMessage().contains("FINANCIAL_DATA"));
            assertEquals(1, f.seen.size(), "the follow-up carrying finance data was not sent");
            String sent = f.seen.get(0).body();
            for (String secret : new String[] {"john.doe@example.com", "98765 43210", "DE89370400440532013000", "ABCDE1234F"}) assertFalse(sent.contains(secret), secret);
            for (String tag : new String[] {"[EMAIL]", "[PHONE]", "[IBAN]", "[PAN]"}) assertTrue(sent.contains(tag), tag);
            AiStore.Usage u = r.store().log.stream().filter(x -> x.status().equals("OK")).findFirst().orElseThrow();
            assertEquals(4, u.redactions());
            assertEquals(5, u.tokensIn());
            assertTrue(r.store().log.stream().anyMatch(x -> x.status().equals("DENIED")));
            assertEquals(1, env.audit.count("EXTERNAL_CALL_DENIED"));
            // allowing FINANCIAL_DATA lets the whole conversation through
            r.admin().saveProvider("cloud", input("OPENAI_COMPATIBLE", f.url() + "/v1", List.of("BUSINESS_DATA", "FINANCIAL_DATA")), "admin");
            f.script.clear();
            f.reply(200, "{\"choices\":[{\"message\":{\"tool_calls\":[{\"function\":{\"name\":\"fi__get_trial_balance\",\"arguments\":\"{}\"}}]}}]}")
                    .reply(200, "{\"choices\":[{\"message\":{\"content\":\"Balanced.\"}}]}");
            assertEquals("Balanced.", r.gateway().chat("trial balance", ACC).answer());
            assertEquals(2, r.tb().calls);   // once in the first (denied follow-up) conversation, once now
            assertTrue(f.seen.get(f.seen.size() - 1).body().contains("tool_result"));
        }
    }

    @Test void budgetsLimitCallsAndEveryCallIsInTheUsageLog() throws Exception {
        try (Fake f = new Fake()) {
            f.reply(200, "{\"choices\":[{\"message\":{\"content\":\"ok\"}}],\"usage\":{\"prompt_tokens\":60000,\"completion_tokens\":50000}}");
            Rig r = rig();
            r.admin().saveProvider("cloud", new AiAdminService.ProviderInput("OPENAI_COMPATIBLE", f.url(), "m", "", List.of("BUSINESS_DATA"), null, null, null, 2, 0, 2, 100_000L), "admin");
            r.admin().setEnabled("cloud", true, "admin");
            r.admin().setRoute("copilot", "cloud", "admin");
            r.gateway().chat("one", ACC);
            // token budget (100000 per day) is now exhausted by the first reply (110000)
            assertEquals(429, assertThrows(PlatformException.class, () -> r.gateway().chat("two", ACC)).status());
            assertEquals(1, f.seen.size());
            assertEquals(2, r.admin().usage(10).size());
            assertEquals("DENIED", r.admin().usage(10).get(0).status());
        }
    }

    @Test void adminSettingsRefuseSecretsPlainHttpAndUnreviewedChanges() throws Exception {
        Rig r = rig();
        AiAdminService a = r.admin();
        AiAdminService.ProviderInput pasted = new AiAdminService.ProviderInput("ANTHROPIC", "https://api.anthropic.com", "m", "sk-ant-api03-REAL-KEY", List.of("BUSINESS_DATA"), null, null, null, null, null, null, null);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> a.saveProvider("anth", pasted, "admin")).getMessage().contains("never entered here"));
        assertThrows(PlatformException.Invalid.class, () -> a.saveProvider("az", new AiAdminService.ProviderInput("AZURE_OPENAI", "http://x.example", "d", "env:AZ_KEY", List.of(), null, null, null, null, null, null, null), "admin"));
        assertThrows(PlatformException.Invalid.class, () -> a.saveProvider("bd", new AiAdminService.ProviderInput("AWS_BEDROCK", null, "m", "env:AWS_AK", List.of(), null, null, null, null, null, null, null), "admin"));
        assertThrows(PlatformException.Invalid.class, () -> a.saveProvider("vx", new AiAdminService.ProviderInput("GOOGLE_VERTEX", null, "m", "env:GCP_TOKEN", List.of(), null, null, null, null, null, null, null), "admin"));
        assertThrows(PlatformException.Invalid.class, () -> a.saveProvider("x", input("NOPE", null, List.of()), "admin"));
        assertThrows(PlatformException.Invalid.class, () -> a.saveProvider("p", input("OPENAI_COMPATIBLE", "https://h", List.of("SECRET_STUFF")), "admin"));
        AiAdminService.ProviderView v = a.saveProvider("anth", new AiAdminService.ProviderInput("ANTHROPIC", null, "claude-x", "env:ANTH_KEY", List.of("BUSINESS_DATA"), null, null, null, null, null, null, null), "admin");
        assertFalse(v.enabled());
        assertTrue(v.credentialAvailable());
        assertFalse(a.saveProvider("anth2", new AiAdminService.ProviderInput("ANTHROPIC", null, "claude-x", "env:MISSING_KEY", List.of("BUSINESS_DATA"), null, null, null, null, null, null, null), "admin").credentialAvailable());
        a.setEnabled("anth", true, "admin");
        // a new destination or credential switches the provider off: it must be enabled again on purpose
        assertFalse(a.saveProvider("anth", new AiAdminService.ProviderInput("ANTHROPIC", "https://proxy.example", "claude-x", "env:ANTH_KEY", List.of("BUSINESS_DATA"), null, null, null, null, null, null, null), "admin").enabled());
        a.setEnabled("anth", true, "admin");
        assertTrue(a.saveProvider("anth", new AiAdminService.ProviderInput("ANTHROPIC", "https://proxy.example", "claude-x", "env:ANTH_KEY", List.of("BUSINESS_DATA", "PERSONAL_DATA"), null, null, null, null, null, null, null), "admin").enabled());
        assertThrows(PlatformException.Invalid.class, () -> a.setRoute("copilot", "nope", "admin"));
        assertThrows(PlatformException.Invalid.class, () -> a.setRoute("forecast", "anth", "admin"));
        assertTrue(a.view().defaultDeny());
        assertTrue(env.audit.count("PROVIDER_CREATED") >= 2 && env.audit.count("PROVIDER_CHANGED") >= 2);
    }

    @Test void redactionRulesAreEditableValidatedAndDefaultsAreFlagged() {
        Rig r = rig();
        assertTrue(r.admin().view().redactionIsDefault());
        assertEquals(Redactor.DEFAULTS.size(), r.admin().rules().size());
        assertThrows(PlatformException.Invalid.class, () -> r.admin().setRules(List.of(new Redactor.Rule("bad", "([", "[X]", true)), "admin"));
        assertThrows(PlatformException.Invalid.class, () -> r.admin().setRules(List.of(new Redactor.Rule("bad", "a", "$1", true)), "admin"));
        r.admin().setRules(List.of(new Redactor.Rule("customer-no", "CUST-\\d{6}", "[CUSTOMER]", true), new Redactor.Rule("email", "\\S+@\\S+", "[E]", false)), "admin");
        assertFalse(r.admin().view().redactionIsDefault());
        Redactor.Result x = r.admin().redactor().apply("CUST-123456 wrote from a@b.com");
        assertEquals("[CUSTOMER] wrote from a@b.com", x.text());
        assertEquals(1, x.count());
        assertEquals(1, env.audit.count("REDACTION_RULES_CHANGED"));
    }
}
