package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.Json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Drives the REAL controllers, interceptor and exception handler over HTTP (JSON binding by the harness, not Jackson). */
class HttpScenarioTest {
    record Resp(int status, Object body) {
        @SuppressWarnings("unchecked") Map<String, Object> map() { return (Map<String, Object>) body; }
        @SuppressWarnings("unchecked") List<Object> list() { return (List<Object>) body; }
        String error() { return String.valueOf(((List<?>) map().get("errors")).get(0)); }
    }

    static final class Api {
        final HttpClient http = HttpClient.newHttpClient();
        final String base;
        Api(int port) { base = "http://127.0.0.1:" + port; }

        Resp call(String method, String path, String token, Object body) {
            try {
                HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path));
                if (token != null) b.header("Authorization", "Bearer " + token);
                if (body != null) b.header("Content-Type", "application/json");
                b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body instanceof String s ? s : Json.write(body)));
                HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
                return new Resp(r.statusCode(), r.body().isEmpty() ? null : Json.parse(r.body()));
            } catch (Exception e) { throw new IllegalStateException(e); }
        }
        Resp get(String p, String t) { return call("GET", p, t, null); }
        Resp post(String p, String t, Object b) { return call("POST", p, t, b); }
        Resp put(String p, String t, Object b) { return call("PUT", p, t, b); }

        String login(String user, String pw) {
            Resp r = post("/api/auth/login", null, Map.of("username", user, "password", pw));
            assertEquals(200, r.status(), String.valueOf(r.body()));
            return (String) r.map().get("token");
        }
    }

    interface Scenario { void run(Api api) throws Exception; }

    static void withServer(boolean demo, Scenario s) throws Exception { withServer(HarnessApp.props(demo), s); }

    static void withServer(Map<String, String> props, Scenario s) throws Exception {
        Path main = Path.of(com.alphaxine.alphavyne.AlphaVyneApplication.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        MiniContext ctx = HarnessApp.build(main, props);
        HarnessServer server = new HarnessServer(ctx, null);
        int port = server.start(0);
        try { s.run(new Api(port)); } finally { server.stop(); }
    }

    static final String ADMIN_PW = "Harness-Bootstrap-Pw-1";
    static final String DEMO_PW = "demo-password-123";

    @Test void everyApiRouteRejectsMissingAndForgedTokensExceptLoginAndMode() throws Exception {
        withServer(false, api -> {
            assertEquals(200, api.get("/api/auth/mode", null).status());
            assertEquals("local", api.get("/api/auth/mode", null).map().get("mode"));
            for (String p : new String[] {"/api/iam/users", "/api/org/units?type=PLANT", "/api/masterdata/business-partners", "/api/numbering/ranges",
                    "/api/config/keys", "/api/audit/events", "/api/ai/tools", "/api/platform/modules", "/api/auth/me", "/api/finance/accounts", "/api/finance/entries"}) {
                assertEquals(401, api.get(p, null).status(), p);
                assertEquals(401, api.get(p, "forged.token.value").status(), p);
            }
            assertEquals("Authentication required.", api.get("/api/iam/users", null).error());
            assertEquals(404, api.get("/api/nope", null).status());
            assertEquals(401, api.post("/api/auth/login", null, Map.of("username", "admin", "password", "wrong-wrong-wrong")).status());
            assertEquals(400, api.post("/api/auth/login", null, "{not json").status());
            // a stale/forged Authorization header must not block the public sign-in endpoints (PublicAwareBearerTokenResolver)
            assertEquals(200, api.get("/api/auth/mode", "forged.token.value").status());
            assertEquals(200, api.post("/api/auth/login", "forged.token.value", Map.of("username", "admin", "password", "Harness-Bootstrap-Pw-1")).status());
            assertEquals("Authentication required.", api.get("/api/iam/users", "forged.token.value").error());
        });
    }

    @Test void loginMeAndTheLauncherAreDrivenByPermissions() throws Exception {
        withServer(true, api -> {
            String admin = api.login("admin", ADMIN_PW), fin = api.login("fin.user", DEMO_PW), viewer = api.login("viewer", DEMO_PW);
            Map<String, Object> me = api.get("/api/auth/me", admin).map();
            assertEquals(true, me.get("adminConsole"));
            assertEquals(false, api.get("/api/auth/me", fin).map().get("adminConsole"));
            assertEquals(1, api.get("/api/platform/modules", fin).list().size());
            assertEquals("fi", ((Map<?, ?>) api.get("/api/platform/modules", viewer).list().get(0)).get("id"));
            // a user with no roles sees no modules
            api.post("/api/iam/users", admin, Map.of("username", "nobody", "displayName", "No Roles", "password", "Roles-none-pw-123", "roles", List.of(), "scopes", Map.of()));
            assertEquals(0, api.get("/api/platform/modules", api.login("nobody", "Roles-none-pw-123")).list().size());
        });
    }

    @Test void permissionsGateEachEndpointFamily() throws Exception {
        withServer(true, api -> {
            String fin = api.login("fin.user", DEMO_PW), viewer = api.login("viewer", DEMO_PW);
            assertEquals(200, api.get("/api/finance/trial-balance?company=1000", fin).status());
            assertEquals(403, api.get("/api/iam/users", fin).status());
            assertEquals(403, api.get("/api/audit/events", fin).status());
            assertEquals(403, api.post("/api/numbering/ranges", fin, Map.of("objectKey", "X1")).status());
            assertEquals(403, api.get("/api/org/units?type=PLANT", fin).status());
            assertEquals(200, api.get("/api/masterdata/business-partners", fin).status());
            // viewer reads but cannot post
            assertEquals(200, api.get("/api/finance/entries?company=1000", viewer).status());
            Resp denied = api.post("/api/finance/entries", viewer, Map.of("companyCode", "1000", "date", "2026-11-10", "type", "STANDARD", "scope", "ALL", "narration", "x", "lines", List.of()));
            assertEquals(403, denied.status());
            assertEquals("You do not have permission fi.journal.post.", denied.error());
        });
    }

    @Test void financeStillWorksEndToEndAndAttributesPostingsToTheSignedInUser() throws Exception {
        withServer(true, api -> {
            String fin = api.login("fin.user", DEMO_PW);
            Resp posted = api.post("/api/finance/entries", fin, Map.of("companyCode", "1000", "date", "2026-11-10", "type", "STANDARD", "scope", "ALL", "narration", "scenario",
                    "lines", List.of(Map.of("account", "160200", "debit", 5000L, "credit", 0L), Map.of("account", "310100", "debit", 0L, "credit", 5000L))));
            assertEquals(201, posted.status(), String.valueOf(posted.body()));
            assertEquals("fin.user", posted.map().get("postedBy"));
            Resp unbalanced = api.post("/api/finance/entries", fin, Map.of("companyCode", "1000", "date", "2026-11-10", "type", "STANDARD", "scope", "ALL", "narration", "bad",
                    "lines", List.of(Map.of("account", "160200", "debit", 5000L, "credit", 0L), Map.of("account", "310100", "debit", 0L, "credit", 4999L))));
            assertEquals(422, unbalanced.status());
            assertTrue(unbalanced.error().toLowerCase().contains("balance") || unbalanced.error().toLowerCase().contains("debit"), unbalanced.error());
            assertEquals(true, api.get("/api/finance/integrity?company=1000", fin).map().get("ok"));
            assertEquals(true, api.get("/api/finance/trial-balance?company=1000", fin).map().get("balanced"));
            // money is whole minor units: a decimal amount is a 400, not silently truncated
            assertEquals(400, api.post("/api/finance/entries", fin, "{\"companyCode\":\"1000\",\"date\":\"2026-11-10\",\"type\":\"STANDARD\",\"scope\":\"ALL\",\"lines\":[{\"account\":\"160200\",\"debit\":10.5}]}").status());
        });
    }

    @Test void adminCanManageUsersRolesAndSeesTheChangeApplyImmediately() throws Exception {
        withServer(true, api -> {
            String admin = api.login("admin", ADMIN_PW), viewer = api.login("viewer", DEMO_PW);
            assertEquals(403, api.post("/api/finance/fiscal-years", viewer, Map.of("companyCode", "1000", "startYear", 2027)).status());
            List<Object> perms = api.get("/api/iam/permissions", admin).list();
            assertTrue(perms.size() >= 40);
            Map<String, Object> viewerRole = api.get("/api/iam/roles", admin).list().stream().map(o -> (Map<String, Object>) o).filter(r -> r.get("code").equals("FINANCE_VIEWER")).findFirst().orElseThrow();
            List<Object> p = new java.util.ArrayList<>((List<?>) viewerRole.get("permissions"));
            p.add("fi.fiscal_year.create");
            assertEquals(200, api.put("/api/iam/roles/FINANCE_VIEWER/permissions", admin, Map.of("permissions", p)).status());
            assertEquals(201, api.post("/api/finance/fiscal-years", viewer, Map.of("companyCode", "1000", "startYear", 2027)).status());   // same token, new right
            assertEquals(422, api.put("/api/iam/roles/ADMIN/permissions", admin, Map.of("permissions", List.of())).status());
            Resp weak = api.post("/api/iam/users", admin, Map.of("username", "x", "displayName", "", "password", "short", "roles", List.of("NOPE"), "scopes", Map.of()));
            assertEquals(422, weak.status());
            assertTrue(((List<?>) weak.map().get("errors")).size() >= 4);
            assertEquals(409, api.post("/api/iam/users", admin, Map.of("username", "viewer", "displayName", "Dup", "password", "long-enough-password", "roles", List.of(), "scopes", Map.of())).status());
        });
    }

    @Test void orgScopeIsEnforcedOverHttp() throws Exception {
        withServer(true, api -> {
            String admin = api.login("admin", ADMIN_PW);
            api.post("/api/org/units", admin, Map.of("type", "COMPANY_CODE", "code", "2000", "name", "Second Co", "country", "US", "currency", "USD"));
            assertEquals(2, api.get("/api/org/units?type=COMPANY_CODE", admin).list().size());
            // a config-manager restricted to company 1000
            api.post("/api/iam/users", admin, Map.of("username", "cfg", "displayName", "Cfg", "password", "Manager-pw-12345", "roles", List.of("CONFIG_MANAGER"), "scopes", Map.of("COMPANY_CODE", List.of("1000"), "PLANT", List.of("*"))));
            String cfg = api.login("cfg", "Manager-pw-12345");
            List<Object> visible = api.get("/api/org/units?type=COMPANY_CODE", cfg).list();
            assertEquals(1, visible.size());
            assertEquals("1000", ((Map<?, ?>) visible.get(0)).get("code"));
            assertEquals(403, api.post("/api/org/units", cfg, Map.of("type", "COST_CENTRE", "code", "CC2", "name", "x", "parentCode", "2000")).status());
            assertEquals(201, api.post("/api/org/units", cfg, Map.of("type", "COST_CENTRE", "code", "CC2", "name", "x", "parentCode", "1000")).status());
            assertEquals(403, api.post("/api/org/units", cfg, Map.of("type", "COMPANY_CODE", "code", "3000", "name", "x", "country", "IN", "currency", "INR")).status());
            assertEquals(400, api.get("/api/org/units?type=GALAXY", admin).status());
            assertEquals(400, api.get("/api/org/units", admin).status());
        });
    }

    @Test void masterDataNumberingConfigAndAuditFlowTogether() throws Exception {
        withServer(true, api -> {
            String admin = api.login("admin", ADMIN_PW);
            Resp bp = api.post("/api/masterdata/business-partners", admin, Map.of("kind", "ORGANISATION", "name", "Hooli", "country", "US", "roles", List.of("CUSTOMER")));
            assertEquals(201, bp.status(), String.valueOf(bp.body()));
            assertEquals("BP00000004", bp.map().get("number"));        // three demo partners came first
            Map<String, Object> upd = new LinkedHashMap<>();
            upd.put("name", "Hooli Inc"); upd.put("roles", List.of("CUSTOMER", "VENDOR")); upd.put("version", 0);
            assertEquals(200, api.put("/api/masterdata/business-partners/BP00000004", admin, upd).status());
            assertEquals(409, api.put("/api/masterdata/business-partners/BP00000004", admin, upd).status());   // stale version
            Resp ranges = api.get("/api/numbering/ranges", admin);
            assertTrue(ranges.list().stream().anyMatch(r -> "BP00000005".equals(((Map<?, ?>) r).get("nextExample"))));

            assertEquals(201, api.post("/api/config/drafts", admin, Map.of("key", "ai.rate_limit_per_minute", "value", 5)).status());
            assertEquals(200, api.post("/api/config/activate", admin, Map.of("key", "ai.rate_limit_per_minute", "version", 1)).status());
            assertEquals(422, api.post("/api/config/drafts", admin, Map.of("key", "ai.rate_limit_per_minute", "value", "five")).status());
            Map<String, Object> bundle = api.get("/api/config/transport/export", admin).map();
            assertNotNull(bundle.get("signature"));

            List<Object> events = api.get("/api/audit/events?module=masterdata", admin).list();
            assertTrue(events.stream().anyMatch(e -> "BP_UPDATED".equals(((Map<?, ?>) e).get("action"))));
            assertTrue(api.get("/api/audit/events?module=config&limit=1", admin).list().size() == 1);
            assertTrue(api.get("/api/audit/events?module=iam", admin).list().stream().anyMatch(e -> "LOGIN".equals(((Map<?, ?>) e).get("action"))));
        });
    }

    @Test void copilotAnswersThroughPermissionScopedToolsAndIsAudited() throws Exception {
        withServer(true, api -> {
            String admin = api.login("admin", ADMIN_PW), fin = api.login("fin.user", DEMO_PW);
            api.post("/api/iam/users", admin, Map.of("username", "ai.only", "displayName", "AI only", "password", "ai-only-password-1", "roles", List.of(), "scopes", Map.of()));
            List<Object> toolsFin = api.get("/api/ai/tools", fin).list();
            assertEquals(7, toolsFin.size());   // trial balance, partners, asset register, open items, cash-application suggestion, bank reconciliation position, budget variance (FI-161)
            Resp tb = api.post("/api/ai/chat", fin, Map.of("message", "Show me the trial balance"));
            assertEquals(200, tb.status(), String.valueOf(tb.body()));
            assertTrue(((String) tb.map().get("answer")).contains("books balance"), String.valueOf(tb.map().get("answer")));
            assertEquals("fi.get_trial_balance", ((Map<?, ?>) ((List<?>) tb.map().get("steps")).get(0)).get("tool"));
            Resp bp = api.post("/api/ai/chat", fin, Map.of("message", "find customer \"Acme\""));
            assertTrue(((String) bp.map().get("answer")).contains("Acme Traders"));
            // admin role has no tools restriction but fin.user lacks audit access: the audit trail shows the AI calls
            List<Object> ai = api.get("/api/audit/events?module=ai&limit=50", admin).list();
            assertTrue(ai.stream().anyMatch(e -> "TOOL_CALL".equals(((Map<?, ?>) e).get("action"))));
            assertTrue(ai.stream().anyMatch(e -> "fin.user".equals(((Map<?, ?>) e).get("actor"))));
            // no copilot right -> 403 even with a valid token
            assertEquals(403, api.post("/api/ai/chat", api.login("ai.only", "ai-only-password-1"), Map.of("message", "hi")).status());
            assertEquals(422, api.post("/api/ai/chat", fin, Map.of("message", " ")).status());
        });
    }

    @Test void repeatedBadPasswordsLockTheAccountOverHttp() throws Exception {
        withServer(true, api -> {
            for (int i = 0; i < 5; i++) assertEquals(401, api.post("/api/auth/login", null, Map.of("username", "viewer", "password", "nope-nope-nope-1")).status());
            assertEquals(401, api.post("/api/auth/login", null, Map.of("username", "viewer", "password", DEMO_PW)).status());
            assertFalse(api.post("/api/auth/login", null, Map.of("username", "fin.user", "password", DEMO_PW)).status() != 200);
        });
    }

    @Test void mandatoryMfaOverHttpEnrolVerifyPolicyAndReset() throws Exception {
        Map<String, String> p = HarnessApp.props(false);
        p.put("harness.mfa", "on");
        withServer(p, api -> {
            // password alone: a challenge, no session; the challenge token is not a bearer token
            var r = api.post("/api/auth/login", null, Map.of("username", "admin", "password", ADMIN_PW));
            assertEquals(200, r.status());
            assertEquals(true, r.map().get("mfaRequired"));
            assertEquals(true, r.map().get("enrolmentRequired"));
            assertEquals(null, r.map().get("token"));
            String ch = (String) r.map().get("mfaToken");
            assertEquals(401, api.get("/api/auth/me", ch).status());
            assertEquals(401, api.get("/api/iam/users", ch).status());
            // enrol with a stale bearer header present (public endpoint ignores it)
            var e = api.post("/api/auth/mfa/enrol", "stale.token.value", Map.of("mfaToken", ch));
            assertEquals(200, e.status());
            byte[] secret = com.alphaxine.alphavyne.platform.iam.internal.Totp.fromBase32((String) e.map().get("secret"));
            long step = com.alphaxine.alphavyne.platform.iam.internal.Totp.stepAt(java.time.Instant.now().getEpochSecond());
            assertEquals(401, api.post("/api/auth/mfa/enrol/confirm", null, Map.of("mfaToken", ch, "code", "000000")).status());
            var c = api.post("/api/auth/mfa/enrol/confirm", null, Map.of("mfaToken", ch, "code", com.alphaxine.alphavyne.platform.iam.internal.Totp.code(secret, step)));
            assertEquals(200, c.status(), String.valueOf(c.body()));
            assertEquals(10, ((java.util.List<?>) c.map().get("recoveryCodes")).size());
            String tok = (String) ((Map<?, ?>) c.map().get("login")).get("token");
            assertEquals(200, api.get("/api/auth/me", tok).status());
            assertEquals(true, ((Map<?, ?>) api.get("/api/auth/mfa/status", tok).map()).get("enrolled"));
            // policy: administrators cannot be exempted
            var pol = api.get("/api/iam/security-policy", tok);
            assertEquals(200, pol.status());
            assertEquals(200, api.put("/api/iam/security-policy", tok, Map.of("values", Map.of("mfa.required_for_all", "false"))).status());
            assertEquals(true, api.post("/api/auth/login", null, Map.of("username", "admin", "password", ADMIN_PW)).map().get("mfaRequired"));
            assertEquals(422, api.put("/api/iam/security-policy", tok, Map.of("values", Map.of("password.min_length", "2"))).status());
            // admin resets MFA: the next sign-in asks to enrol again
            String adminId = (String) ((Map<?, ?>) api.get("/api/auth/me", tok).map()).get("userId");
            assertEquals(204, api.post("/api/iam/users/" + adminId + "/mfa/reset", tok, Map.of()).status());
            assertEquals(true, api.post("/api/auth/login", null, Map.of("username", "admin", "password", ADMIN_PW)).map().get("enrolmentRequired"));
        });
    }
}
