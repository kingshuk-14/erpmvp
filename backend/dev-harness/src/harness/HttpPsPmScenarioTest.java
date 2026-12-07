package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Project-to-profit and maintenance driven over HTTP through the real controllers, security interceptor and permissions (JSON by the harness codec, not Jackson). */
class HttpPsPmScenarioTest {
    static final String PW = "demo-password-123";

    private static Map<String, Object> m(Object... kv) { return HttpFlowScenarioTest.m(kv); }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Map<String, Object> r, String key) { return (List<Map<String, Object>>) r.get(key); }

    @Test void projectToProfitOverHttpWithNetworkScheduleRiskResourcesExchangeAndBilling() throws Exception {
        HttpScenarioTest.withServer(true, api -> {
            String admin = api.login("admin", "Harness-Bootstrap-Pw-1"), sales = api.login("sales", PW);
            HttpFlowScenarioTest.ok(api.post("/api/org/units", admin, m("type", "COST_CENTRE", "code", "CCP1", "name", "Projects (http demo)", "parentCode", "1000", "active", true)), 201);
            HttpFlowScenarioTest.ok(api.post("/api/config/reference/co/CC_ASSIGNMENT", admin, m("code", "CCP1", "active", true, "fields", m("name", "Projects (http demo)", "activityRatePerHour", 0L, "profitCentre", "PC-1"))), 201);
            HttpFlowScenarioTest.ok(api.post("/api/config/reference/ps/PS_RESOURCE", admin, m("code", "WELDER", "active", true, "fields", m("name", "Welders (http demo)", "capacityPerDay", 2L))), 201);
            Map<String, Object> prj = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/ps/docs", "PROJECT", m("name", "Plant (http demo)", "companyCode", "1000", "startDate", "2026-11-30", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CCP1", "customer", "BP00000003"),
                    List.of(m("wbs", "1", "name", "Works"), m("wbs", "1.1", "name", "Design", "parent", "1", "budget", 100_000L, "start", "2026-11-30", "finish", "2027-03-31"))), 201);
            String p = (String) prj.get("number");
            assertEquals("ACTIVE", HttpFlowScenarioTest.act(api, admin, "/api/ps/docs", "PROJECT", p, "release", null).get("status"));
            HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/ps/docs", "PSCOST", m("project", p, "wbs", "1.1", "companyCode", "1000", "postingDate", "2026-11-10", "amount", 40_000L, "currency", "INR", "costElement", "Subcontract (http demo)"), null), 201);
            Map<String, Object> bud = HttpFlowScenarioTest.ok(api.get("/api/ps/projects/" + p + "/budget", admin), 200);
            assertEquals(40_000L, ((Number) bud.get("totalActual")).longValue());

            Map<String, Object> nw = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/ps/docs", "PSNETWORK", m("project", p, "name", "Main (http demo)", "companyCode", "1000", "startDate", "2026-11-30"), List.of(
                    m("id", "A10", "name", "Design", "duration", 5L, "optimistic", 4L, "pessimistic", 8L),
                    m("id", "A20", "name", "Weld", "duration", 10L, "preds", "A10 FS", "optimistic", 8L, "pessimistic", 16L, "resource", "WELDER", "units", 2L),
                    m("id", "A30", "name", "Civil", "duration", 8L, "preds", "A10 FS"),
                    m("id", "A40", "name", "Install", "duration", 6L, "preds", "A20 FS, A30 FS"))), 201);
            String n = (String) nw.get("number");
            Map<String, Object> sch = HttpFlowScenarioTest.ok(api.get("/api/ps/networks/" + n + "/schedule", admin), 200);
            assertEquals(List.of("A10", "A20", "A40"), sch.get("criticalPath"));
            assertEquals(21L, ((Number) sch.get("durationDays")).longValue());
            Map<String, Object> risk = HttpFlowScenarioTest.ok(api.get("/api/ps/networks/" + n + "/risk?iterations=500&seed=3&target=2026-12-28", admin), 200);
            assertTrue(((Number) risk.get("confidenceBp")).longValue() > 0);
            assertEquals(risk.get("percentiles"), HttpFlowScenarioTest.ok(api.get("/api/ps/networks/" + n + "/risk?iterations=500&seed=3&target=2026-12-28", admin), 200).get("percentiles"), "same seed, same answer over HTTP");
            for (String fmt : List.of("MSPXML", "P6XER", "P6XML")) {
                Map<String, Object> ex = HttpFlowScenarioTest.ok(api.get("/api/ps/networks/" + n + "/export?format=" + fmt, admin), 200);
                Map<String, Object> imp = HttpFlowScenarioTest.ok(api.post("/api/ps/projects/" + p + "/network/import", admin, m("format", fmt, "content", ex.get("content"))), 200);
                assertEquals(4, rows(imp, "lines").size(), fmt);
            }
            assertEquals(422, api.post("/api/ps/projects/" + p + "/network/import", admin, m("format", "MSPXML", "content", "<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><Project/>")).status(), "external entities are refused");
            Map<String, Object> second = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/ps/docs", "PSNETWORK", m("project", p, "name", "Second (http demo)", "companyCode", "1000", "startDate", "2026-11-30"), List.of(m("id", "B10", "name", "Weld more", "duration", 10L, "resource", "WELDER", "units", 2L))), 201);
            Map<String, Object> load = HttpFlowScenarioTest.ok(api.get("/api/ps/resources/loading?resource=WELDER", admin), 200);
            assertTrue(((Number) rows(load, "resources").get(0).get("overloadedDays")).longValue() > 0, "two networks weld on the same days");
            Map<String, Object> lv = HttpFlowScenarioTest.ok(api.post("/api/ps/resources/levelling", admin, m("resource", "WELDER", "apply", true)), 200);
            assertTrue(!((List<?>) lv.get("applied")).isEmpty(), "levelled starts are written back");
            assertEquals(0L, rows(HttpFlowScenarioTest.ok(api.get("/api/ps/resources/loading?resource=WELDER", admin), 200), "resources").stream().mapToLong(r -> ((Number) r.get("overloadedDays")).longValue()).sum(), "no overload after levelling");

            Map<String, Object> plan = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/ps/docs", "BILLPLAN", m("project", p, "contractValue", 1_000_000L, "advanceBp", 1000L, "retentionBp", 0L), List.of(m("name", "All", "percentBp", 10000L))), 201);
            HttpFlowScenarioTest.act(api, admin, "/api/ps/docs", "BILLPLAN", (String) plan.get("number"), "activate", null);
            Map<String, Object> adv = HttpFlowScenarioTest.act(api, admin, "/api/ps/docs", "BILLPLAN", (String) plan.get("number"), "invoice_advance", m("tax", 0L));
            assertTrue(adv.get("data") != null, "the advance invoice is recorded on the plan");
            Map<String, Object> evm = HttpFlowScenarioTest.ok(api.get("/api/ps/projects/" + p + "/evm", admin), 200);
            assertEquals(40_000L, ((Number) ((Map<?, ?>) evm.get("total")).get("acwp")).longValue());
            assertEquals(1, rows(HttpFlowScenarioTest.ok(api.get("/api/ps/portfolio", admin), 200), "rows").size());

            // permissions: a sales user has no Project System access; nobody is anonymous
            assertEquals(403, api.get("/api/ps/networks/" + n + "/schedule", sales).status());
            assertEquals(403, api.get("/api/ps/resources/loading", sales).status());
            assertEquals(403, api.post("/api/ps/resources/levelling", sales, m("apply", true)).status());
            assertEquals(403, api.get("/api/ps/portfolio", sales).status());
            assertEquals(401, api.get("/api/ps/networks/" + n + "/schedule", null).status());
            assertEquals(404, api.get("/api/ps/networks/NW-NOPE/schedule", admin).status());
        });
    }

    @Test void predictiveMaintenanceOverHttpIngestionAlarmAndOrderFromNotification() throws Exception {
        HttpScenarioTest.withServer(true, api -> {
            String admin = api.login("admin", "Harness-Bootstrap-Pw-1"), viewer = api.login("viewer", PW);
            HttpFlowScenarioTest.ok(api.post("/api/org/units", admin, m("type", "COST_CENTRE", "code", "CCM1", "name", "Maintenance (http demo)", "parentCode", "1000", "active", true)), 201);
            HttpFlowScenarioTest.ok(api.post("/api/config/reference/co/CC_ASSIGNMENT", admin, m("code", "CCM1", "active", true, "fields", m("name", "Maintenance (http demo)", "activityRatePerHour", 0L, "profitCentre", "PC-1"))), 201);
            Map<String, Object> eq = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/pm/docs", "EQUIPMENT", m("name", "Pump P-1 (http demo)", "companyCode", "1000", "plant", "1010", "costCentre", "CCM1"), null), 201);
            String e = (String) eq.get("number");
            HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/pm/docs", "SENSORPROFILE", m("equipment", e, "measure", "VIBRATION", "unit", "mm/s", "warnAbove", 4L, "alarmAbove", 7L, "trendWindow", 4L, "trendSlopePerDay", 0.5), null), 201);
            Map<String, Object> reading = m("equipment", e, "measure", "VIBRATION", "value", "7.5", "at", "2026-11-18T10:00:00Z", "source", "http-demo");
            Map<String, Object> res = HttpFlowScenarioTest.ok(api.post("/api/pm/sensors/readings", admin, m("readings", List.of(reading))), 200);
            assertEquals(1L, ((Number) res.get("accepted")).longValue());
            assertEquals(0L, ((Number) HttpFlowScenarioTest.ok(api.post("/api/pm/sensors/readings", admin, m("readings", List.of(reading))), 200).get("accepted")).longValue(), "idempotent");
            Map<String, Object> st = HttpFlowScenarioTest.ok(api.get("/api/pm/predictive?equipment=" + e, admin), 200);
            assertTrue(String.valueOf(st).contains("ALARM") || String.valueOf(st).contains("VIBRATION"), String.valueOf(st));
            List<Object> notes = api.get("/api/pm/docs/NOTIFICATION", admin).list();
            @SuppressWarnings("unchecked") Map<String, Object> alarm = notes.stream().map(o -> (Map<String, Object>) o).filter(x -> "PREDICTIVE".equals(((Map<?, ?>) x.get("data")).get("source"))).findFirst().orElseThrow();
            Map<String, Object> order = HttpFlowScenarioTest.ok(api.post("/api/pm/flows/order-from-notification/" + alarm.get("number"), admin, m("storageLocation", "0001")), 201);
            assertTrue(order.get("number") != null);
            assertEquals(200, api.get("/api/pm/costs?company=1000", admin).status());
            // a viewer may not ingest or create
            assertEquals(403, api.post("/api/pm/sensors/readings", viewer, m("readings", List.of(reading))).status());
            assertEquals(403, api.post("/api/pm/flows/order-from-notification/" + alarm.get("number"), viewer, m("storageLocation", "0001")).status());
            assertEquals(401, api.get("/api/pm/predictive", null).status());
        });
    }

    @Test void breakdownWorkflowOverHttpNotificationToSettledOrderWithSparesAndTwinViews() throws Exception {
        HttpScenarioTest.withServer(true, api -> {
            String admin = api.login("admin", "Harness-Bootstrap-Pw-1"), viewer = api.login("viewer", PW);
            HttpFlowScenarioTest.ok(api.post("/api/org/units", admin, m("type", "COST_CENTRE", "code", "CCM2", "name", "Maintenance (http demo)", "parentCode", "1000", "active", true)), 201);
            HttpFlowScenarioTest.ok(api.post("/api/config/reference/co/CC_ASSIGNMENT", admin, m("code", "CCM2", "active", true, "fields", m("name", "Maintenance (http demo)", "activityRatePerHour", 60_000L, "profitCentre", "PC-1"))), 201);
            Map<String, Object> eq = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/pm/docs", "EQUIPMENT", m("name", "Press (http demo)", "companyCode", "1000", "plant", "1010", "costCentre", "CCM2", "twinId", "TWIN-HTTP-1"), null), 201);
            String e = (String) eq.get("number");
            Object dup = HttpFlowScenarioTest.create(api, admin, "/api/pm/docs", "EQUIPMENT", m("name", "Press 2 (http demo)", "companyCode", "1000", "plant", "1010", "costCentre", "CCM2", "twinId", "TWIN-HTTP-1"), null).body();
            assertTrue(String.valueOf(dup).contains("already linked"), String.valueOf(dup));
            Map<String, Object> nt = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/pm/docs", "NOTIFICATION", m("equipment", e, "type", "BREAKDOWN", "description", "Press stopped (http demo)", "priority", "URGENT"), null), 201);
            Map<String, Object> order = HttpFlowScenarioTest.ok(api.post("/api/pm/flows/order-from-notification/" + nt.get("number"), admin, m("storageLocation", "0001")), 201);
            String o = (String) order.get("number");
            assertEquals("RELEASED", HttpFlowScenarioTest.act(api, admin, "/api/pm/docs", "MAINTORDER", o, "release", null).get("status"));
            HttpFlowScenarioTest.act(api, admin, "/api/pm/docs", "MAINTORDER", o, "confirm_labour", m("minutes", 60L, "technician", "T (http demo)"));
            assertEquals("COMPLETED", HttpFlowScenarioTest.act(api, admin, "/api/pm/docs", "MAINTORDER", o, "complete", m("findings", "Belt replaced (http demo)")).get("status"));
            Map<String, Object> settled = HttpFlowScenarioTest.act(api, admin, "/api/pm/docs", "MAINTORDER", o, "settle", null);
            assertEquals(60_000L, ((Number) ((Map<?, ?>) settled.get("data")).get("totalCost")).longValue(), "60 minutes at 600.00 per hour, booked to Controlling");
            assertEquals("CLOSED", HttpFlowScenarioTest.act(api, admin, "/api/pm/docs", "NOTIFICATION", (String) nt.get("number"), "close", m("rootCause", "Worn belt", "remedy", "Replaced")).get("status"));
            Map<String, Object> costs = HttpFlowScenarioTest.ok(api.get("/api/pm/costs?company=1000", admin), 200);
            assertEquals(60_000L, ((Number) costs.get("total")).longValue());
            Map<String, Object> rel = HttpFlowScenarioTest.ok(api.get("/api/pm/reliability", admin), 200);
            assertTrue(String.valueOf(rel).contains("TWIN-HTTP-1"));
            assertEquals(200, api.get("/api/pm/spares/forecast?plant=1010", admin).status());
            Map<String, Object> scope = HttpFlowScenarioTest.ok(api.get("/api/pm/twin/scope", admin), 200);
            assertEquals(1L, ((Number) scope.get("twinLinked")).longValue());
            assertEquals("NO_DATA", HttpFlowScenarioTest.ok(api.get("/api/pm/twin/" + e, admin), 200).get("status"));
            assertEquals(422, api.post("/api/pm/spares/requisition", admin, m("plant", "1010", "companyCode", "1000")).status(), "nothing is short");
            assertEquals(403, api.get("/api/pm/twin/scope", viewer).status());
            assertEquals(403, api.post("/api/pm/spares/requisition", viewer, m("plant", "1010", "companyCode", "1000")).status());
            assertEquals(403, api.post("/api/pm/docs/MAINTORDER/" + o + "/actions/settle", viewer, m("params", m())).status());
        });
    }
}
