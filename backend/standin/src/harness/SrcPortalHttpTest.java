package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The supplier portal over HTTP: a real external login (role SUPPLIER_PORTAL) sees only the portal, only its vendor's rows, and nothing internal. */
class SrcPortalHttpTest {
    static final String SUPPLIER_PW = "Supplier-Pw-123456";

    @Test void aSupplierLoginReachesOnlyThePortalAndOnlyItsOwnOrders() throws Exception {
        HttpScenarioTest.withServer(true, api -> {
            String admin = api.login("admin", HttpScenarioTest.ADMIN_PW), buyer = api.login("buyer", HttpScenarioTest.DEMO_PW), approver = api.login("approver", HttpScenarioTest.DEMO_PW);
            String vendor = "BP00000002", material = "MAT00000001";
            HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, admin, "/api/mm/docs", "MATPLANT", HttpFlowScenarioTest.m("material", material, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null), 201);
            Map<String, Object> po = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, buyer, "/api/mm/docs", "PO", HttpFlowScenarioTest.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                    List.of(HttpFlowScenarioTest.m("material", material, "qty", 100L, "uom", "KG", "unitPrice", 5_000L, "deliveryDate", "2026-12-20"))), 201);
            String no = (String) po.get("number");
            // the buyer creates the portal account and hands the password over outside the system
            Map<String, Object> acct = HttpFlowScenarioTest.ok(HttpFlowScenarioTest.create(api, buyer, "/api/src/docs", "PORTALACCT", HttpFlowScenarioTest.m("username", "supplier.a", "displayName", "Supplier A", "email", "a@example.test", "vendor", vendor), null), 201);
            HttpFlowScenarioTest.act(api, buyer, "/api/src/docs", "PORTALACCT", (String) acct.get("number"), "provision", HttpFlowScenarioTest.m("initialPassword", SUPPLIER_PW));
            String sup = api.login("supplier.a", SUPPLIER_PW);
            assertEquals(403, api.get("/api/src/portal/me", sup).status(), "A-820: a handed-over login holds no permission until the password is replaced");
            assertEquals(204, api.post("/api/auth/password", sup, HttpFlowScenarioTest.m("currentPassword", SUPPLIER_PW, "newPassword", "supplier-own-phrase-77")).status());

            // A-741: the supplier-portal tile is hidden by default in the pilot (no external suppliers); the supplier sees no internal module either
            @SuppressWarnings("unchecked") List<Map<String, Object>> tiles = (List<Map<String, Object>>) (List<?>) api.get("/api/platform/modules", sup).list();
            assertEquals(List.<String>of(), tiles.stream().map(t -> (String) t.get("id")).toList());
            assertEquals(vendor, api.get("/api/src/portal/me", sup).map().get("vendor"));

            // an order that is still a draft (or waiting for approval) is not shown; once released it is
            assertEquals(0, api.get("/api/src/portal/orders", sup).list().size());
            HttpFlowScenarioTest.act(api, buyer, "/api/mm/docs", "PO", no, "release", null);
            assertEquals(0, api.get("/api/src/portal/orders", sup).list().size(), "waiting for approval: not shown");
            List<Object> inbox = api.get("/api/workflow/inbox", approver).list();
            @SuppressWarnings("unchecked") String req = (String) ((Map<String, Object>) inbox.get(0)).get("number");
            assertEquals(200, api.post("/api/workflow/requests/" + req + "/approve", approver, HttpFlowScenarioTest.m("comment", "ok")).status());
            assertEquals(1, api.get("/api/src/portal/orders", sup).list().size());
            assertEquals(200, api.get("/api/src/portal/orders/" + no, sup).status());

            // the supplier acknowledges; the buyer sees it
            HttpFlowScenarioTest.ok(api.post("/api/src/portal/orders/" + no + "/acknowledge", sup, HttpFlowScenarioTest.m("response", "ACKNOWLEDGED")), 201);
            assertEquals(1, api.get("/api/src/docs/POACK", buyer).list().size());
            Map<String, Object> inv = HttpFlowScenarioTest.ok(api.post("/api/src/portal/orders/" + no + "/invoices", sup, HttpFlowScenarioTest.m("invoiceNumber", "SUP-INV-1", "invoiceDate", "2026-11-19", "amount", 500_000L)), 201);
            assertEquals("SUBMITTED", inv.get("status"));

            // everything internal is closed to the supplier
            for (String path : List.of("/api/src/docs/RFQ", "/api/src/docs/POACK", "/api/src/docs/CONTRACT", "/api/mm/docs/PO", "/api/mm/stock", "/api/sd/docs/ORDER", "/api/fi/accounts", "/api/hcm/docs/EMPLOYEE", "/api/src/analytics/spend", "/api/src/suppliers/" + vendor + "/360")) {
                int s = api.get(path, sup).status();
                assertTrue(s == 403 || s == 404, path + " must be closed to a supplier, got " + s);
            }
            assertEquals(403, api.get("/api/records/lookup/src/CATEGORY", sup).status(), "company configuration lists are not readable by an external login");
            assertEquals(403, api.post("/api/src/docs/RFQ", sup, HttpFlowScenarioTest.m("header", HttpFlowScenarioTest.m("title", "x"))).status());
            // and the other way: an internal user has no portal
            assertEquals(403, api.get("/api/src/portal/orders", buyer).status());
            // system-written documents cannot be entered by hand, even by an administrator
            assertEquals(422, api.post("/api/src/docs/AUCBID", admin, HttpFlowScenarioTest.m("header", HttpFlowScenarioTest.m("auction", "AU-1", "vendor", vendor, "round", 1L, "price", 1L, "at", "x"))).status());
            // a switched-off account cannot sign in any more
            HttpFlowScenarioTest.act(api, buyer, "/api/src/docs", "PORTALACCT", (String) acct.get("number"), "disable", null);
            assertEquals(401, api.post("/api/auth/login", null, Map.of("username", "supplier.a", "password", SUPPLIER_PW)).status());
        });
    }
}
