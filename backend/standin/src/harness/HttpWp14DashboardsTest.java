package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WP-14 over HTTP through the real controllers and the permission interceptor: role layouts, publishing only with co.dashboard.publish, the read-only reconciliation, and a drill-down to activity for each of the four role views. */
class HttpWp14DashboardsTest {
    static final String PW = "Wp14-role-view-pw-1";

    private static Map<String, Object> m(Object... kv) { return HttpFlowScenarioTest.m(kv); }

    @SuppressWarnings("unchecked") private static List<Map<String, Object>> rows(Map<String, Object> r, String k) { return (List<Map<String, Object>>) r.get(k); }

    private static String roleUser(HttpScenarioTest.Api api, String admin, String name, List<String> perms) {
        HttpFlowScenarioTest.ok(api.post("/api/iam/roles", admin, m("code", "R_" + name.toUpperCase(), "name", "Role view " + name, "description", "WP-14 http test")), 201);
        HttpFlowScenarioTest.ok(api.put("/api/iam/roles/R_" + name.toUpperCase() + "/permissions", admin, m("permissions", perms)), 200);
        HttpFlowScenarioTest.ok(api.post("/api/iam/users", admin, m("username", name, "displayName", name, "password", PW, "roles", List.of("R_" + name.toUpperCase()), "scopes", m("COMPANY_CODE", List.of("1000")))), 201);
        return api.login(name, PW);
    }

    @Test void roleViewsPublishingReconciliationAndDrillDownOverHttp() throws Exception {
        HttpScenarioTest.withServer(true, api -> {
            String admin = api.login("admin", "Harness-Bootstrap-Pw-1");
            HttpFlowScenarioTest.ok(api.post("/api/org/units", admin, m("type", "COST_CENTRE", "code", "CCW14", "name", "Projects (w14 demo)", "parentCode", "1000", "active", true)), 201);
            HttpFlowScenarioTest.ok(api.post("/api/config/reference/co/CC_ASSIGNMENT", admin, m("code", "CCW14", "active", true, "fields", m("name", "Projects (w14 demo)", "activityRatePerHour", 0L, "profitCentre", "PC-1"))), 201);
            Map<String, Object> prj = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/ps/docs", "PROJECT", m("name", "Plant (w14 demo)", "companyCode", "1000", "startDate", "2026-11-30", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CCW14"),
                    List.of(m("wbs", "1", "name", "Works"), m("wbs", "1.1", "name", "Design", "parent", "1", "budget", 100_000L))), 201);
            String p = (String) prj.get("number");
            HttpFlowScenarioTest.act(api, admin, "/api/ps/docs", "PROJECT", p, "release", null);
            HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/ps/docs", "PSCOST", m("project", p, "wbs", "1.1", "companyCode", "1000", "postingDate", "2026-11-10", "amount", 40_000L, "currency", "INR", "costElement", "Subcontract (w14 demo)"), null), 201);
            HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/ps/docs", "PSNETWORK", m("project", p, "name", "Main (w14 demo)", "companyCode", "1000", "startDate", "2026-11-30"),
                    List.of(m("id", "A10", "name", "Design", "wbs", "1.1", "duration", 5L))), 201);

            Map<String, String> tokens = Map.of(
                    "PMO", roleUser(api, admin, "pmoview", List.of("ps.module.access", "ps.project.read", "ps.portfolio.read", "ps.budget.read", "ps.reconciliation.read", "co.dashboard.read")),
                    "DELIVERY_HEAD", roleUser(api, admin, "dhview", List.of("ps.module.access", "ps.project.read", "ps.portfolio.read", "ps.budget.read", "hcm.labour.read")),
                    "PM", roleUser(api, admin, "pmview", List.of("ps.module.access", "ps.project.read", "ps.portfolio.read", "ps.budget.read")),
                    "FINANCE", roleUser(api, admin, "finview", List.of("fi.report.read", "ps.module.access", "ps.project.read", "ps.portfolio.read", "ps.budget.read", "ps.reconciliation.read")));

            for (var en : tokens.entrySet()) {
                String t = en.getValue();
                Map<String, Object> lay = HttpFlowScenarioTest.ok(api.get("/api/co/dashboards/layouts", t), 200);
                assertEquals(4, rows(lay, "roles").size(), en.getKey());
                assertEquals(3, rows(lay, "templates").size());
                assertEquals(403, api.post("/api/co/dashboards/layouts/" + en.getKey() + "/publish", t, m("template", "DELIVERY_OVERVIEW")).status(), en.getKey() + " cannot publish");
                assertEquals(403, api.post("/api/co/dashboards/layouts/" + en.getKey() + "/withdraw", t, null).status());
                // drill-down: portfolio -> project -> WBS -> activity
                HttpFlowScenarioTest.ok(api.get("/api/ps/portfolio?company=1000", t), 200);
                Map<String, Object> bud = HttpFlowScenarioTest.ok(api.get("/api/ps/projects/" + p + "/budget", t), 200);
                assertTrue(rows(bud, "rows").stream().anyMatch(r -> "1.1".equals(r.get("wbs"))), en.getKey());
                Map<String, Object> act = HttpFlowScenarioTest.ok(api.get("/api/ps/projects/" + p + "/wbs/1.1/activities", t), 200);
                assertEquals("A10", rows(act, "activities").get(0).get("id"), en.getKey() + " reaches the activity");
                assertEquals(40_000L, ((Number) act.get("bookedTotal")).longValue());
            }
            // the reconciliation needs its own permission: PMO and Finance see it, Delivery Head and PM do not
            for (String role : List.of("PMO", "FINANCE")) {
                Map<String, Object> r = HttpFlowScenarioTest.ok(api.get("/api/ps/projects/" + p + "/ledger-reconciliation", tokens.get(role)), 200);
                assertEquals(false, r.get("posts"));
                assertEquals(40_000L, ((Number) r.get("psTotal")).longValue());
                assertEquals(0L, ((Number) r.get("ledgerTotal")).longValue(), "a hand-booked cost never reached the ledger");
                assertEquals(1, rows(r, "unpostedInFi").size());
                assertEquals(1, ((Number) HttpFlowScenarioTest.ok(api.get("/api/ps/ledger-reconciliation?company=1000", tokens.get(role)), 200).get("projectsToReview")).intValue());
            }
            for (String role : List.of("DELIVERY_HEAD", "PM")) assertEquals(403, api.get("/api/ps/projects/" + p + "/ledger-reconciliation", tokens.get(role)).status(), role);
            assertEquals(401, api.get("/api/co/dashboards/layouts", null).status());
            assertEquals(404, api.get("/api/ps/projects/PJ-NOPE/ledger-reconciliation", tokens.get("PMO")).status());

            // the administrator holds co.dashboard.publish; the publication is visible to everybody and can be withdrawn
            Map<String, Object> after = HttpFlowScenarioTest.ok(api.post("/api/co/dashboards/layouts/PM/publish", admin, m("template", "MARGIN_AND_BILLING")), 200);
            assertEquals("PUBLISHED", rows(after, "roles").get(2).get("source"));
            assertEquals("PUBLISHED", rows(HttpFlowScenarioTest.ok(api.get("/api/co/dashboards/layouts", tokens.get("PM")), 200), "roles").get(2).get("source"));
            assertEquals(422, api.post("/api/co/dashboards/layouts/CEO/publish", admin, m("template", "MARGIN_AND_BILLING")).status());
            assertEquals("DEFAULT", rows(HttpFlowScenarioTest.ok(api.post("/api/co/dashboards/layouts/PM/withdraw", admin, null), 200), "roles").get(2).get("source"));
            // the reconciliation wrote nothing: the project still has exactly its one booking
            assertEquals(40_000L, ((Number) HttpFlowScenarioTest.ok(api.get("/api/ps/projects/" + p + "/budget", admin), 200).get("totalActual")).longValue());
        });
    }
}
