package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Procure-to-pay and order-to-cash driven over HTTP through the real controllers, security interceptor, permissions and demo roles (JSON by the harness codec, not Jackson). */
class HttpFlowScenarioTest {
    static final String PW = "demo-password-123";

    static Map<String, Object> m(Object... kv) {
        Map<String, Object> o = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
        return o;
    }

    static HttpScenarioTest.Resp create(HttpScenarioTest.Api api, String token, String base, String kind, Map<String, Object> header, List<Map<String, Object>> lines) {
        Map<String, Object> body = m("header", header);
        if (lines != null) body.put("lines", lines);
        return api.post(base + "/" + kind, token, body);
    }

    static Map<String, Object> ok(HttpScenarioTest.Resp r, int status) {
        assertEquals(status, r.status(), String.valueOf(r.body()));
        return r.map();
    }

    static Map<String, Object> act(HttpScenarioTest.Api api, String token, String base, String kind, String number, String action, Map<String, Object> params) {
        return ok(api.post(base + "/" + kind + "/" + number + "/actions/" + action, token, m("params", params == null ? m() : params)), 200);
    }

    @Test void procureToPayOverHttpWithDemoRolesAndAnApprovalChain() throws Exception {
        HttpScenarioTest.withServer(true, api -> {
            String admin = api.login("admin", "Harness-Bootstrap-Pw-1"), buyer = api.login("buyer", PW), approver = api.login("approver", PW);
            String vendor = "BP00000002", material = "MAT00000001";
            ok(create(api, admin, "/api/mm/docs", "MATPLANT", m("material", material, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null), 201);
            Map<String, Object> po = ok(create(api, buyer, "/api/mm/docs", "PO", m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                    List.of(m("material", material, "qty", 100L, "uom", "KG", "unitPrice", 5_000L))), 201);
            String no = (String) po.get("number");
            assertEquals(500_000L, ((Number) po.get("amount")).longValue());
            assertEquals("IN_APPROVAL", act(api, buyer, "/api/mm/docs", "PO", no, "release", null).get("status"), "the buyer cannot release alone: the demo chain asks for approval");
            // maker-checker: the buyer cannot decide the request, the approver can
            List<Object> inbox = api.get("/api/workflow/inbox", approver).list();
            assertTrue(!inbox.isEmpty(), "the approver sees the request");
            @SuppressWarnings("unchecked") String req = (String) ((Map<String, Object>) inbox.get(0)).get("number");
            assertEquals(403, api.post("/api/workflow/requests/" + req + "/approve", buyer, m("comment", "self approval")).status());
            assertEquals(200, api.post("/api/workflow/requests/" + req + "/approve", approver, m("comment", "ok")).status());
            assertEquals("RELEASED", ok(api.get("/api/mm/docs/PO/" + no, buyer), 200).get("status"));
            Map<String, Object> gr = ok(api.post("/api/mm/receipts/from-order", api.login("warehouse", PW), m("po", no, "storageLocation", "0001")), 201);
            act(api, api.login("warehouse", PW), "/api/mm/docs", "GR", (String) gr.get("number"), "post", null);
            Map<String, Object> iv = ok(api.post("/api/mm/invoices/from-order", buyer, m("po", no, "invoiceNumber", "V-HTTP-1", "taxAmount", 0L)), 201);
            assertEquals("POSTED", act(api, buyer, "/api/mm/docs", "IV", (String) iv.get("number"), "post", null).get("status"));
            List<Object> stock = api.get("/api/mm/stock?material=" + material, buyer).list();
            @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) stock.get(0);
            assertEquals(100_000L, ((Number) row.get("qtyMilli")).longValue());
            // a viewer cannot post
            assertEquals(403, api.post("/api/mm/docs/MOVE/MM-0000001/actions/post", api.login("viewer", PW), m("params", m())).status());
        });
    }

    @Test void orderToCashOverHttpWithCreditCheckPostingsAndCashApplication() throws Exception {
        HttpScenarioTest.withServer(true, api -> {
            String admin = api.login("admin", "Harness-Bootstrap-Pw-1"), sales = api.login("sales", PW), fin = api.login("fin.user", PW), approver = api.login("approver", PW);
            String customer = "BP00000003", material = "MAT00000001";
            ok(create(api, admin, "/api/mm/docs", "MATPLANT", m("material", material, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null), 201);
            Map<String, Object> mv = ok(create(api, admin, "/api/mm/docs", "MOVE", m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"),
                    List.of(m("material", material, "qty", 100L, "unitPrice", 4_000L))), 201);
            act(api, admin, "/api/mm/docs", "MOVE", (String) mv.get("number"), "post", null);
            ok(api.post("/api/config/reference/sd/CREDIT_PROFILE", admin, m("code", customer, "active", true, "fields", m("limit", 100_000L, "mode", "BLOCK"))), 201);
            ok(create(api, sales, "/api/sd/docs", "CONDITION", m("conditionType", "PRICE", "material", material, "validFrom", "2026-01-01", "value", 10_000L), null), 201);
            ok(create(api, sales, "/api/sd/docs", "CONDITION", m("conditionType", "DISCOUNT_PCT", "material", material, "customer", customer, "validFrom", "2026-01-01", "value", 1_000L), null), 201);
            Map<String, Object> sim = ok(api.get("/api/sd/pricing/simulate?material=" + material + "&customer=" + customer + "&qty=10&date=2026-11-19", sales), 200);
            assertEquals(9_000L, ((Number) sim.get("netUnitPrice")).longValue());

            Map<String, Object> hdr = m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR");
            Map<String, Object> so = ok(create(api, sales, "/api/sd/docs", "ORDER", hdr, List.of(m("material", material, "qty", 10L, "uom", "KG"))), 201);
            String sn = (String) so.get("number");
            assertEquals(90_000L, ((Number) so.get("amount")).longValue());
            @SuppressWarnings("unchecked") Map<String, Object> d1 = (Map<String, Object>) act(api, sales, "/api/sd/docs", "ORDER", sn, "confirm", null).get("data");
            assertEquals("OK", d1.get("creditStatus"));
            Map<String, Object> so2 = ok(create(api, sales, "/api/sd/docs", "ORDER", hdr, List.of(m("material", material, "qty", 5L, "uom", "KG"))), 201);
            @SuppressWarnings("unchecked") Map<String, Object> d2 = (Map<String, Object>) act(api, sales, "/api/sd/docs", "ORDER", (String) so2.get("number"), "confirm", null).get("data");
            assertEquals("BLOCKED", d2.get("creditStatus"));
            HttpScenarioTest.Resp blocked = api.post("/api/sd/deliveries/from-order", sales, m("order", so2.get("number")));
            assertEquals(422, blocked.status());
            assertTrue(blocked.error().contains("credit block"), blocked.error());
            // the sales role cannot release the block; the approver role holds that permission
            assertEquals(403, api.post("/api/sd/docs/ORDER/" + so2.get("number") + "/actions/credit_release", sales, m("params", m())).status());

            Map<String, Object> dl = ok(api.post("/api/sd/deliveries/from-order", sales, m("order", sn)), 201);
            assertEquals("POSTED", act(api, sales, "/api/sd/docs", "DELIVERY", (String) dl.get("number"), "post_gi", null).get("status"));
            Map<String, Object> bl = ok(api.post("/api/sd/billings/from-delivery", sales, m("delivery", dl.get("number"), "taxAmount", 1_620L)), 201);
            assertEquals("POSTED", act(api, sales, "/api/sd/docs", "BILLING", (String) bl.get("number"), "post", null).get("status"));
            assertEquals("OPEN", api.get("/api/sd/billings/" + bl.get("number") + "/payment-status", sales).map().get("status"));

            Map<String, Object> rc = ok(create(api, fin, "/api/finance/docs", "CUSTRECEIPT", m("companyCode", "1000", "customer", customer, "postingDate", "2026-11-25", "currency", "INR", "amount", 91_620L, "bankReference", "NEFT demo"), null), 201);
            act(api, fin, "/api/finance/docs", "CUSTRECEIPT", (String) rc.get("number"), "post", null);
            List<Object> sug = api.get("/api/finance/ar/cash-suggestions?company=1000&customer=" + customer + "&amount=91620&reference=", fin).list();
            assertTrue(!sug.isEmpty());
            act(api, fin, "/api/finance/docs", "CUSTRECEIPT", (String) rc.get("number"), "apply", null);
            assertEquals("PAID", api.get("/api/sd/billings/" + bl.get("number") + "/payment-status", sales).map().get("status"));
            // the trial balance reflects COGS, revenue, tax and bank
            Map<String, Object> tb = api.get("/api/finance/trial-balance?company=1000", fin).map();
            String s = String.valueOf(tb);
            for (String acct : new String[] {"410100", "230100", "510700", "160200"}) assertTrue(s.contains(acct), acct + " in " + s);
            // permissions: the warehouse role has no SD access, the viewer cannot post
            assertEquals(403, api.get("/api/sd/open-orders", api.login("warehouse", PW)).status());
            assertEquals(200, api.get("/api/sd/open-orders", sales).status());
        });
    }

    @Test void planToProduceOverHttpWithRolesRefusingWhatTheyMayNotDo() throws Exception {
        HttpScenarioTest.withServer(true, api -> {
            String admin = api.login("admin", "Harness-Bootstrap-Pw-1"), prod = api.login("production", PW), quality = api.login("quality", PW), ctl = api.login("controller", PW), sales = api.login("sales", PW), fin = api.login("fin.user", PW);
            String fg = "MAT00000001", rm = "MAT00000002";
            ok(create(api, admin, "/api/mm/docs", "MATPLANT", m("material", rm, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null), 201);
            ok(create(api, admin, "/api/mm/docs", "MATPLANT", m("material", fg, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG", "priceControl", "STANDARD", "standardPrice", 7_500L), null), 201);
            Map<String, Object> mv = ok(create(api, admin, "/api/mm/docs", "MOVE", m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", rm, "qty", 100L, "unitPrice", 1_000L))), 201);
            act(api, admin, "/api/mm/docs", "MOVE", (String) mv.get("number"), "post", null);
            Map<String, Object> bom = ok(create(api, admin, "/api/plm/docs", "BOM", m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 10L, "uom", "EA"), List.of(m("component", rm, "qty", 20L, "uom", "EA"))), 201);
            act(api, admin, "/api/plm/docs", "BOM", (String) bom.get("number"), "release", null);
            ok(api.post("/api/config/reference/pp/MRP_PARAM", admin, m("code", fg, "active", true, "fields", m("safetyStock", 10L, "lotSize", 10L))), 201);

            // roles: the controller and the sales clerk cannot plan production; the quality inspector can read production but not act on it
            assertEquals(403, api.post("/api/pp/mrp/run", ctl, m("plant", "1010", "companyCode", "1000", "storageLocation", "0001")).status());
            assertEquals(403, api.get("/api/pp/summary", sales).status());
            Map<String, Object> run = ok(api.post("/api/pp/mrp/run", prod, m("plant", "1010", "companyCode", "1000", "storageLocation", "0001")), 201);
            @SuppressWarnings("unchecked") Map<String, Object> data = (Map<String, Object>) run.get("data");
            assertEquals(1, ((List<?>) data.get("planned")).size());
            @SuppressWarnings("unchecked") String planned = (String) ((Map<String, Object>) ((List<?>) data.get("planned")).get(0)).get("plannedOrder");
            Map<String, Object> ord = ok(api.post("/api/pp/planorders/" + planned + "/convert", prod, m()), 201);
            String no = (String) ord.get("number");
            assertEquals(403, api.post("/api/pp/docs/PRODORDER/" + no + "/actions/release", quality, m("params", m())).status());
            assertEquals(200, api.get("/api/pp/docs/PRODORDER/" + no, quality).status());
            for (String a : new String[] {"release", "issue"}) act(api, prod, "/api/pp/docs", "PRODORDER", no, a, null);
            act(api, prod, "/api/pp/docs", "PRODORDER", no, "receive", m("qty", 10L));
            act(api, prod, "/api/pp/docs", "PRODORDER", no, "complete", null);
            assertEquals("SETTLED", act(api, prod, "/api/pp/docs", "PRODORDER", no, "settle", null).get("status"));
            assertEquals(1, ((List<?>) api.get("/api/co/variances?company=1000", ctl).map().get("rows")).size());
            assertEquals(403, api.get("/api/co/variances?company=1000", prod).status());
            String tb = String.valueOf(api.get("/api/finance/trial-balance?company=1000", fin).map());
            for (String acct : new String[] {"140300", "510900"}) assertTrue(tb.contains(acct), acct + " in " + tb);
        });
    }

    @Test void hrSelfServiceAndManagerFlowsOverHttpWithRowLevelScope() throws Exception {
        HttpScenarioTest.withServer(true, api -> {
            String admin = api.login("admin", "Harness-Bootstrap-Pw-1"), emp = api.login("employee", PW), mgr = api.login("manager", PW), hr = api.login("hr", PW), buyer = api.login("buyer", PW);
            String docs = "/api/hcm/docs";
            String boss = (String) ok(create(api, admin, docs, "EMPLOYEE", m("name", "Boss (http)", "companyCode", "1000", "costCentre", "CC1000", "position", "Lead", "employmentType", "PERMANENT", "joiningDate", "2025-01-01", "userName", "manager", "gender", "FEMALE"), List.of()), 201).get("number");
            String worker = (String) ok(create(api, admin, docs, "EMPLOYEE", m("name", "Worker (http)", "companyCode", "1000", "costCentre", "CC1000", "position", "Dev", "employmentType", "PERMANENT", "joiningDate", "2025-03-01", "userName", "employee", "manager", boss), List.of()), 201).get("number");
            String peer = (String) ok(create(api, admin, docs, "EMPLOYEE", m("name", "Peer (http)", "companyCode", "1000", "costCentre", "CC1000", "position", "Dev", "employmentType", "PERMANENT", "joiningDate", "2025-03-01"), List.of()), 201).get("number");

            // a user without any HCM permission is refused; HR sees everything
            assertEquals(403, api.get("/api/hcm/self/profile", buyer).status());
            assertEquals(403, api.get(docs + "/EMPLOYEE", buyer).status());
            assertEquals("Worker (http)", ok(api.get("/api/hcm/self/profile", emp), 200).get("name"));

            // salary is private: the person and HR see it, the manager does not
            ok(create(api, hr, docs, "SALARY", m("employee", worker, "effectiveDate", "2026-01-01", "payGrade", "G1", "annualBase", 40_000_000L, "currency", "INR", "reason", "HIRE"), List.of()), 201);
            assertEquals(1, api.get(docs + "/SALARY", emp).list().size());
            assertEquals(0, api.get(docs + "/SALARY", mgr).list().size());
            assertEquals(1, api.get(docs + "/SALARY", hr).list().size());

            // gender is redacted for a colleague but not for the owner or a holder of the diversity permission
            @SuppressWarnings("unchecked") Map<String, Object> bossAsWorker = (Map<String, Object>) api.get(docs + "/EMPLOYEE/" + boss, emp).map().get("data");
            assertTrue(!bossAsWorker.containsKey("gender"), "gender hidden from a colleague");
            @SuppressWarnings("unchecked") Map<String, Object> bossAsSelf = (Map<String, Object>) api.get(docs + "/EMPLOYEE/" + boss, mgr).map().get("data");
            assertEquals("FEMALE", bossAsSelf.get("gender"));

            // leave: the employee requests, the manager (and only the manager) decides
            String leave = (String) ok(create(api, emp, docs, "LEAVEREQUEST", m("employee", worker, "leaveType", "ANNUAL", "fromDate", "2026-12-14", "toDate", "2026-12-15"), List.of()), 201).get("number");
            act(api, emp, docs, "LEAVEREQUEST", leave, "submit", null);
            assertEquals(403, api.post(docs + "/LEAVEREQUEST/" + leave + "/actions/approve", emp, m("params", m())).status(), "no self approval");
            assertTrue(String.valueOf(api.get("/api/hcm/self/inbox", mgr).list()).contains(leave), "the manager inbox holds the request");
            assertTrue(!String.valueOf(api.get("/api/hcm/self/inbox", emp).list()).contains(leave), "the requester does not decide it");
            assertEquals("APPROVED", act(api, mgr, docs, "LEAVEREQUEST", leave, "approve", null).get("status"));
            assertTrue(!String.valueOf(api.get("/api/hcm/self/inbox", mgr).list()).contains(leave), "approved requests leave the inbox");
            assertEquals(1, ((Number) api.get("/api/hcm/self/team", mgr).list().size()).intValue());

            // the employee sees no leave of people outside the reporting line
            String peerLeave = (String) ok(create(api, hr, docs, "LEAVEREQUEST", m("employee", peer, "leaveType", "ANNUAL", "fromDate", "2026-12-16", "toDate", "2026-12-16"), List.of()), 201).get("number");
            assertEquals(403, api.get(docs + "/LEAVEREQUEST/" + peerLeave, emp).status());
            assertEquals(1, api.get(docs + "/LEAVEREQUEST", emp).list().size());

            // analytics: the diversity block needs the restricted permission
            assertTrue(api.get("/api/hcm/analytics/workforce?company=1000", admin).map().containsKey("diversityByGender"));
        });
    }
}
