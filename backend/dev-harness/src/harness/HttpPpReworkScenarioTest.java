package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PP-007 over HTTP through the real controllers, security interceptor and permissions: defect report, rework order, NCR, blocked completion, rework cost, refused roles (JSON by the harness codec, not Jackson). */
class HttpPpReworkScenarioTest {
    static final String PW = "demo-password-123";

    private static Map<String, Object> m(Object... kv) { return HttpFlowScenarioTest.m(kv); }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Map<String, Object> r, String key) { return (List<Map<String, Object>>) r.get(key); }

    @Test void defectToReworkOrderToCostReportOverHttp() throws Exception {
        HttpScenarioTest.withServer(true, api -> {
            String admin = api.login("admin", "Harness-Bootstrap-Pw-1"), prod = api.login("production", PW), quality = api.login("quality", PW), sales = api.login("sales", PW);
            String fg = "MAT00000001", rm = "MAT00000002";
            HttpFlowScenarioTest.ok(api.post("/api/org/units", admin, m("type", "COST_CENTRE", "code", "CCR1", "name", "Assembly (http demo)", "parentCode", "1000", "active", true)), 201);
            HttpFlowScenarioTest.ok(api.post("/api/config/reference/co/CC_ASSIGNMENT", admin, m("code", "CCR1", "active", true, "fields", m("name", "Assembly (http demo)", "activityRatePerHour", 60_000L, "profitCentre", "PC-1"))), 201);
            HttpFlowScenarioTest.ok(api.post("/api/config/reference/plm/WORK_CENTRE", admin, m("code", "WCR1", "active", true, "fields", m("name", "Assembly (http demo)", "plant", "1010", "costCentre", "CCR1"))), 201);
            HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/mm/docs", "MATPLANT", m("material", rm, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null), 201);
            HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/mm/docs", "MATPLANT", m("material", fg, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG", "priceControl", "STANDARD", "standardPrice", 7_500L), null), 201);
            Map<String, Object> mv = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/mm/docs", "MOVE", m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", rm, "qty", 100L, "unitPrice", 1_000L))), 201);
            HttpFlowScenarioTest.act(api, admin, "/api/mm/docs", "MOVE", (String) mv.get("number"), "post", null);
            Map<String, Object> bom = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/plm/docs", "BOM", m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 10L, "uom", "EA"), List.of(m("component", rm, "qty", 20L, "uom", "EA"))), 201);
            HttpFlowScenarioTest.act(api, admin, "/api/plm/docs", "BOM", (String) bom.get("number"), "release", null);
            Map<String, Object> rt = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/plm/docs", "ROUTING", m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01"), List.of(m("operation", 10L, "workCentre", "WCR1", "description", "Assemble", "setupMinutes", 30L, "runMinutes", 2L))), 201);
            HttpFlowScenarioTest.act(api, admin, "/api/plm/docs", "ROUTING", (String) rt.get("number"), "release", null);

            Map<String, Object> ord = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, prod, "/api/pp/docs", "PRODORDER", m("material", fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 10L, "docDate", "2026-11-20", "currency", "INR"), null), 201);
            String no = (String) ord.get("number");
            HttpFlowScenarioTest.act(api, prod, "/api/pp/docs", "PRODORDER", no, "release", null);
            HttpFlowScenarioTest.act(api, prod, "/api/pp/docs", "PRODORDER", no, "confirm", m("operation", 10L, "minutes", 20L, "qty", 10L));

            // validation and roles
            assertEquals(422, api.post("/api/pp/orders/" + no + "/defects", prod, m("operation", 10L, "qty", 1L, "reason", " ", "disposition", "REWORK")).status(), "a reason is required");
            assertEquals(422, api.post("/api/pp/orders/" + no + "/defects", prod, m("operation", 10L, "qty", 1L, "reason", "x", "disposition", "RETURN")).status(), "the disposition is REWORK or SCRAP");
            assertEquals(422, api.post("/api/pp/orders/" + no + "/defects", prod, m("operation", 10L, "qty", 11L, "reason", "x", "disposition", "REWORK")).status(), "more than the good quantity");
            assertEquals(403, api.post("/api/pp/orders/" + no + "/defects", sales, m("operation", 10L, "qty", 1L, "reason", "x", "disposition", "REWORK")).status());
            assertEquals(401, api.post("/api/pp/orders/" + no + "/defects", null, m("operation", 10L, "qty", 1L, "reason", "x", "disposition", "REWORK")).status());
            assertEquals(404, api.post("/api/pp/orders/PRD-9999999/defects", prod, m("operation", 10L, "qty", 1L, "reason", "x", "disposition", "REWORK")).status());

            Map<String, Object> rep = HttpFlowScenarioTest.ok(api.post("/api/pp/orders/" + no + "/defects", prod, m("operation", 10L, "qty", 3L, "reason", "Leak at the seal", "disposition", "REWORK")), 200);
            String rw = (String) rep.get("reworkOrder");
            assertTrue(rw != null && rep.get("ncr") != null, "a rework order and an automatic non-conformance report: " + rep);
            assertEquals(Boolean.TRUE, rep.get("scheduled"));
            assertEquals("RELEASED", HttpFlowScenarioTest.ok(api.get("/api/pp/docs/PRODORDER/" + rw, prod), 200).get("status"));
            assertEquals(1, api.get("/api/pp/rework/open", prod).list().size());
            Map<String, Object> ncr = HttpFlowScenarioTest.ok(api.get("/api/qm/docs/NCR/" + rep.get("ncr"), quality), 200);
            assertEquals("OPEN", ncr.get("status"));

            // the parent cannot complete while the rework is open; the rework order cannot be cancelled
            HttpFlowScenarioTest.act(api, prod, "/api/pp/docs", "PRODORDER", no, "receive", m("qty", 7L));
            assertEquals(409, api.post("/api/pp/docs/PRODORDER/" + no + "/actions/complete", prod, m("params", m())).status());
            assertEquals(409, api.post("/api/pp/docs/PRODORDER/" + rw + "/actions/cancel", prod, m("params", m())).status());
            HttpFlowScenarioTest.act(api, prod, "/api/pp/docs", "PRODORDER", rw, "confirm", m("operation", 10L, "minutes", 6L));
            HttpFlowScenarioTest.act(api, prod, "/api/pp/docs", "PRODORDER", rw, "receive", m("qty", 3L));
            HttpFlowScenarioTest.act(api, prod, "/api/pp/docs", "PRODORDER", rw, "complete", null);
            assertEquals(0, api.get("/api/pp/rework/open", prod).list().size());
            assertEquals("TECO", HttpFlowScenarioTest.act(api, prod, "/api/pp/docs", "PRODORDER", no, "complete", null).get("status"));

            // rework cost apart from the order's own cost
            Map<String, Object> cost = HttpFlowScenarioTest.ok(api.get("/api/pp/rework/cost?plant=1010", prod), 200);
            assertEquals(1, rows(cost, "orders").size());
            assertEquals(6_000L, ((Number) cost.get("totalReworkCost")).longValue(), "6 minutes at 600.00 per hour");
            assertEquals(20_000L, ((Number) rows(cost, "orders").get(0).get("ownCost")).longValue(), "20 minutes on the order itself, not mixed with the rework");
            assertEquals("Leak at the seal", rows(cost, "byReason").get(0).get("reason"));
            assertEquals(403, api.get("/api/pp/rework/cost", sales).status());
            assertEquals(401, api.get("/api/pp/rework/cost", null).status());
        });
    }
}
