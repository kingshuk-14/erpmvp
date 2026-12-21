package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WP-13 over HTTP: flag off is 404, an unlisted customer cannot have a login, the one-time password must be replaced, the rate limit answers 429, there is no attachment route. */
class HttpPortalLimitedTest {
    static final String PW = "One-Time-Pw-12345", OWN = "Customer-Own-Pw-6789";

    static void setConfig(HttpScenarioTest.Api api, String admin, String key, Object value) {
        HttpScenarioTest.Resp d = api.post("/api/config/drafts", admin, HttpFlowScenarioTest.m("key", key, "value", value, "comment", "wp13 test"));
        assertEquals(201, d.status(), String.valueOf(d.body()));
        Object version = d.map().get("version");
        assertEquals(200, api.post("/api/config/activate", admin, HttpFlowScenarioTest.m("key", key, "version", version)).status());
    }

    @Test void theLimitedPortalOverHttp() throws Exception {
        HttpScenarioTest.withServer(true, api -> {
            String admin = api.login("admin", HttpScenarioTest.ADMIN_PW), buyer = api.login("buyer", HttpScenarioTest.DEMO_PW);
            String customer = "BP00000003";
            // flag off (default): the account cannot be created for an unlisted customer, and nothing is reachable
            Map<String, Object> body = HttpFlowScenarioTest.m("header", HttpFlowScenarioTest.m("username", "cust.a", "displayName", "Cust A", "email", "a@example.test", "customer", customer));
            assertEquals(422, api.post("/api/sd/docs/CUSTACCT", admin, body).status(), "empty allow-list: nobody");
            setConfig(api, admin, "sd.portal.allowed_customers", List.of(customer));
            Map<String, Object> acct = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/sd/docs", "CUSTACCT", HttpFlowScenarioTest.m("username", "cust.a", "displayName", "Cust A", "email", "a@example.test", "customer", customer), null), 201);
            HttpScenarioTest.Resp off = api.post("/api/sd/docs/CUSTACCT/" + acct.get("number") + "/provision", admin, HttpFlowScenarioTest.m("params", HttpFlowScenarioTest.m("initialPassword", PW)));
            assertEquals(404, off.status(), "flag off: provisioning is refused as not found: " + off.body());
            setConfig(api, admin, "sd.portal.enabled", true);
            HttpFlowScenarioTest.act(api, admin, "/api/sd/docs", "CUSTACCT", (String) acct.get("number"), "provision", HttpFlowScenarioTest.m("initialPassword", PW));
            String cust = api.login("cust.a", PW);

            // one-time password (A-820): the session holds no permission, only who-am-I (with the flag) and the change-password endpoint work
            assertEquals(true, api.get("/api/auth/me", cust).map().get("passwordChangeRequired"));
            assertEquals(403, api.get("/api/sd/portal/me", cust).status());
            assertEquals(403, api.get("/api/sd/portal/orders", cust).status());
            assertEquals(204, api.post("/api/auth/password", cust, HttpFlowScenarioTest.m("currentPassword", PW, "newPassword", OWN)).status());
            assertEquals(200, api.get("/api/sd/portal/orders", cust).status());
            assertEquals(false, api.get("/api/auth/me", cust).map().get("passwordChangeRequired"));
            assertEquals(false, api.get("/api/sd/portal/me", cust).map().get("passwordChangeRequired"));
            assertEquals(404, api.get("/api/sd/portal/orders/SO-NOSUCH", cust).status());
            // no attachment / upload route exists
            for (String p : List.of("/api/sd/portal/attachments", "/api/sd/portal/upload", "/api/sd/portal/tickets/T1/attachments", "/api/sd/portal/files"))
                assertTrue(api.post(p, cust, HttpFlowScenarioTest.m("a", "b")).status() >= 400, p);
            // internal logins are not portal customers
            assertEquals(403, api.get("/api/sd/portal/orders", buyer).status());
            // rate limit per login
            setConfig(api, admin, "sd.portal.rate_account_per_min", 3L);
            int last = 200;
            for (int i = 0; i < 6 && last == 200; i++) last = api.get("/api/sd/portal/orders", cust).status();
            assertEquals(429, last);
            // switching the flag off closes it again
            setConfig(api, admin, "sd.portal.rate_account_per_min", 1000L);
            setConfig(api, admin, "sd.portal.enabled", false);
            assertEquals(404, api.get("/api/sd/portal/orders", cust).status());
            assertFalse(api.get("/api/sd/portal/me", cust).status() == 200);
        });
    }
}
