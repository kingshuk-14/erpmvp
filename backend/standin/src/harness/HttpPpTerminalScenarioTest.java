package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave 9b over HTTP through the real controllers, security interceptor and permissions: terminal (flag, scan, queue, clock), cost sheet, levelling, OEE trend, firming and collective conversion; refused roles and flags (fictional data). */
class HttpPpTerminalScenarioTest {
    static final String PW = "demo-password-123";

    private static Map<String, Object> m(Object... kv) { return HttpFlowScenarioTest.m(kv); }

    @Test void terminalCostLevellingAndTrendOverHttp() throws Exception {
        HttpScenarioTest.withServer(true, api -> {
            String admin = api.login("admin", "Harness-Bootstrap-Pw-1"), prod = api.login("production", PW), sales = api.login("sales", PW);
            String fg = "MAT00000001", rm = "MAT00000002";
            HttpFlowScenarioTest.ok(api.post("/api/org/units", admin, m("type", "COST_CENTRE", "code", "CCT1", "name", "Assembly (http demo, fictional)", "parentCode", "1000", "active", true)), 201);
            HttpFlowScenarioTest.ok(api.post("/api/config/reference/co/CC_ASSIGNMENT", admin, m("code", "CCT1", "active", true, "fields", m("name", "Assembly (http demo, fictional)", "activityRatePerHour", 60_000L, "profitCentre", "PC-1"))), 201);
            HttpFlowScenarioTest.ok(api.post("/api/config/reference/plm/WORK_CENTRE", admin, m("code", "WCT1", "active", true, "fields", m("name", "Assembly (http demo, fictional)", "plant", "1010", "costCentre", "CCT1"))), 201);
            HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/mm/docs", "MATPLANT", m("material", rm, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null), 201);
            HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/mm/docs", "MATPLANT", m("material", fg, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG", "priceControl", "STANDARD", "standardPrice", 7_500L), null), 201);
            Map<String, Object> mv = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/mm/docs", "MOVE", m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", rm, "qty", 100L, "unitPrice", 1_000L))), 201);
            HttpFlowScenarioTest.act(api, admin, "/api/mm/docs", "MOVE", (String) mv.get("number"), "post", null);
            Map<String, Object> bom = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/plm/docs", "BOM", m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 10L, "uom", "EA"), List.of(m("component", rm, "qty", 20L, "uom", "EA"))), 201);
            HttpFlowScenarioTest.act(api, admin, "/api/plm/docs", "BOM", (String) bom.get("number"), "release", null);
            Map<String, Object> rt = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/plm/docs", "ROUTING", m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01"), List.of(m("operation", 10L, "workCentre", "WCT1", "description", "Assemble", "setupMinutes", 30L, "runMinutes", 2L))), 201);
            HttpFlowScenarioTest.act(api, admin, "/api/plm/docs", "ROUTING", (String) rt.get("number"), "release", null);
            Map<String, Object> ord = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, prod, "/api/pp/docs", "PRODORDER", m("material", fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 10L, "docDate", "2026-11-20", "currency", "INR"), null), 201);
            String no = (String) ord.get("number");
            HttpFlowScenarioTest.act(api, prod, "/api/pp/docs", "PRODORDER", no, "release", null);

            // flags off: the terminal and the new actions refuse; roles and authentication are checked first
            assertEquals(401, api.get("/api/pp/terminal/resolve?code=" + no, null).status());
            assertEquals(403, api.get("/api/pp/terminal/resolve?code=" + no, sales).status());
            assertEquals(422, api.get("/api/pp/terminal/resolve?code=" + no, prod).status(), "the terminal is off by default");
            assertEquals(422, api.get("/api/pp/terminal/queue?plant=1010", prod).status());
            assertEquals(422, api.post("/api/pp/docs/PRODORDER/" + no + "/actions/op_start", prod, m("params", m("operation", 10L))).status());
            assertEquals(422, api.post("/api/pp/docs/PRODORDER/" + no + "/actions/reverse_confirm", prod, m("params", m("operation", 10L, "reason", "x"))).status());
            assertEquals(403, api.post("/api/pp/docs/PRODORDER/" + no + "/actions/reverse_confirm", sales, m("params", m("operation", 10L, "reason", "x"))).status());
            assertEquals(409, api.post("/api/pp/docs/PRODORDER/" + no + "/actions/close", prod, m("params", m())).status(), "close follows settlement");

            HttpPortalLimitedTest.setConfig(api, admin, "pp.terminal.enabled", true);
            Map<String, Object> r = HttpFlowScenarioTest.ok(api.get("/api/pp/terminal/resolve?code=" + no + "/10", prod), 200);
            assertEquals("OPERATION", r.get("kind"));
            assertEquals(404, api.get("/api/pp/terminal/resolve?code=PRD-9999999", prod).status(), "an unknown code is refused, not guessed");
            assertEquals(422, api.get("/api/pp/terminal/resolve?code=" + no + "/99", prod).status());
            HttpFlowScenarioTest.act(api, prod, "/api/pp/docs", "PRODORDER", no, "op_start", m("operation", 10L));
            assertEquals(409, api.post("/api/pp/docs/PRODORDER/" + no + "/actions/op_start", prod, m("params", m("operation", 10L))).status(), "already running");
            List<Object> q = api.get("/api/pp/terminal/queue?plant=1010&workCentre=WCT1", prod).list();
            assertEquals(1, q.size());
            assertTrue(((Map<?, ?>) q.get(0)).get("running") != null);
            HttpFlowScenarioTest.act(api, prod, "/api/pp/docs", "PRODORDER", no, "op_stop", m("operation", 10L, "minutes", 20L, "qty", 10L));

            // cost sheet, levelling, trend
            Map<String, Object> cs = HttpFlowScenarioTest.ok(api.get("/api/pp/orders/" + no + "/cost", prod), 200);
            assertEquals(20_000L, ((Number) cs.get("activityValue")).longValue(), "20 minutes at 600.00 an hour");
            assertEquals(403, api.get("/api/pp/orders/" + no + "/cost", sales).status());
            assertEquals(200, api.get("/api/pp/capacity/levelling?plant=1010&days=5", prod).status());
            assertEquals(403, api.get("/api/pp/capacity/levelling?plant=1010", sales).status());
            Map<String, Object> tr = HttpFlowScenarioTest.ok(api.get("/api/pp/oee/trend?plant=1010&from=2026-11-01&to=2026-11-30&bucketDays=7", prod), 200);
            assertTrue(!((List<?>) tr.get("buckets")).isEmpty());

            // firming is off by default; collective conversion has nothing to convert
            assertEquals(422, api.post("/api/pp/planorders/convert-all", prod, m("plant", "1010", "onlyFirmed", true)).status());
            assertEquals(422, api.post("/api/pp/planorders/convert-all", prod, m("plant", " ")).status());
            assertEquals(403, api.post("/api/pp/planorders/convert-all", sales, m("plant", "1010")).status());
            assertEquals(401, api.post("/api/pp/planorders/convert-all", null, m("plant", "1010")).status());
        });
    }
}
