package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.internal.ImportRunner;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMigrationStore;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService;
import com.alphaxine.alphavyne.sd.api.SdA1Types;
import com.alphaxine.alphavyne.sd.api.SdB1;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.internal.config.SdA1Config;
import com.alphaxine.alphavyne.sd.internal.migration.SdB1Importers;
import com.alphaxine.alphavyne.sd.internal.service.SdReportsService;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave B1 Sales over the real services (in-memory stores): margin approval (SD-040), credit risk classes and review (SD-044), order change adding a line, sales reports (SD-080), open-document importers. */
class B1SdTest {
    static final class Fix {
        final B1Env e = B1Env.inMemory();
        final String customer = e.partner("CUSTOMER"), vendor = e.partner("VENDOR"), goods = e.material("Widget", "EA"), spare = e.material("Spare", "EA");

        Fix() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new Change("FG", true, Map.of("name", "Finished goods")), e.user);
            for (String mt : new String[] {goods, spare}) e.create("mm", MmDocTypes.MATPLANT, m("material", mt, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            Doc po = e.create("mm", MmDocTypes.PO, m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                    List.of(m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L), m("material", spare, "qty", 100L, "uom", "EA", "unitPrice", 1_000L)));
            e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
            Doc gr = e.create("mm", MmDocTypes.GR, m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(m("poLine", 1L, "qty", 100L), m("poLine", 2L, "qty", 100L)));
            e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
            e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 10_000L), null);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        Doc order(String mat, long qty, Long price) {
            Map<String, Object> l = m("material", mat, "qty", qty, "uom", "EA");
            if (price != null) l.put("unitPrice", price);
            return e.create("sd", SdDocTypes.ORDER, m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(l));
        }

        Doc billed(long qty) {
            Doc o = order(goods, qty, 10_000L);
            e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", e.user);
            Doc dl = e.sdFlows.deliveryFromOrder(o.number(), null, null, e.user);
            e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", e.user);
            Doc b = e.sdFlows.billingFromDelivery(dl.number(), null, e.user);
            return e.act("sd", SdDocTypes.BILLING, b.number(), "post", e.user);
        }
    }

    @Test void marginApprovalNeedsTheSwitchTheLimitAndAKnownCost() {
        Fix f = new Fix();
        f.billed(2);   // history: cost 4,000 per unit
        Doc cheap = f.order(f.goods, 1, 4_500L), good = f.order(f.goods, 1, 10_000L), noCost = f.order(f.spare, 1, 1_100L);
        assertTrue(f.e.sdA1.approvalReasons("ORDER", "confirm", cheap).isEmpty(), "approval off");
        f.cfg(SdA1Config.APPROVAL_ENABLED, true);
        assertTrue(f.e.sdA1.approvalReasons("ORDER", "confirm", cheap).isEmpty(), "margin switch off");
        f.cfg(SdB1.CFG_MARGIN_APPROVAL, true);
        assertTrue(f.e.sdA1.approvalReasons("ORDER", "confirm", cheap).isEmpty(), "no minimum set: no rule");
        f.cfg(SdB1.CFG_MARGIN_MIN_BP, 3_000L);
        assertEquals(1, f.e.sdA1.approvalReasons("ORDER", "confirm", cheap).size());
        assertTrue(f.e.sdA1.approvalReasons("ORDER", "confirm", good).isEmpty());
        assertEquals(1, f.e.sdA1.approvalReasons("ORDER", "confirm", noCost).size(), "an unknown cost fails closed");
        f.cfg(SdB1.CFG_MARGIN_UNKNOWN_OK, true);
        assertTrue(f.e.sdA1.approvalReasons("ORDER", "confirm", noCost).isEmpty());
        assertTrue(f.e.sdA1.needsApproval("ORDER", "confirm", cheap));
    }

    @Test void creditRiskClassCapsTheLimitHoldsOnReviewAndListsReviewsDue() {
        Fix f = new Fix();
        f.e.refs.create("sd", SdB1.CREDIT_RISK_CLASS, new Change("C", true, Map.of("name", "Class C", "maxLimit", 50_000L, "reviewMonths", 6L)), f.e.user);
        f.e.refs.create("sd", SdDocTypes.CREDIT_PROFILE, new Change(f.customer, true, Map.of("limit", 1_000_000L, "mode", "BLOCK", "riskClass", "C", "reviewedOn", "2026-01-01")), f.e.user);
        Doc o = f.order(f.goods, 10, 10_000L);   // 100,000: above the class cap of 50,000, under the profile limit
        assertEquals("OK", f.e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", f.e.user).data().get("creditStatus"), "switch off: the profile alone decides");
        f.cfg(SdB1.CFG_CREDIT_RULES, true);
        Doc o2 = f.e.act("sd", SdDocTypes.ORDER, f.order(f.goods, 1, 10_000L).number(), "confirm", f.e.user);
        assertEquals("BLOCKED", o2.data().get("creditStatus"));
        assertTrue(((List<?>) o2.data().get("creditReasons")).size() >= 1);
        List<Map<String, Object>> due = f.e.salesOrders.creditRules().reviewsDue(LocalDate.parse("2026-11-19"));
        assertEquals(1, due.size());
        assertEquals("2026-07-01", due.get(0).get("dueOn"));
        // a profile that names a class that does not exist is refused when it is saved (fail closed)
        assertThrows(PlatformException.Invalid.class, () -> f.e.refs.create("sd", SdDocTypes.CREDIT_PROFILE, new Change(f.e.partner("CUSTOMER"), true, Map.of("limit", 1_000_000L, "mode", "BLOCK", "riskClass", "MISSING")), f.e.user));
    }

    @Test void orderChangeAddsALinePricedFromTheConditionsOnlyWhenSwitchedOn() {
        Fix f = new Fix();
        Doc o = f.order(f.goods, 10, 10_000L);
        f.e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", f.e.user);
        f.cfg(SdA1Config.AMEND_ENABLED, true);
        f.e.workflow.createChain(new WorkflowService.ChainIn("sd.SOCHANGE", "*", "INR", 0L, null, List.of(new WorkflowService.StepIn(1, "sd.sochange.apply", "Step")), "test", true), "admin");
        Map<String, Object> hdr = m("order", o.number(), "reason", "One more item");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdA1Types.SOCHANGE, hdr, List.of(m("newLine", true, "material", f.goods, "uom", "EA", "qty", 2L))), "switched off");
        f.cfg(SdB1.CFG_AMEND_ADD_LINES, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdA1Types.SOCHANGE, hdr, List.of(m("newLine", true, "material", f.goods, "qty", 2L))), "a new line needs a unit");
        Doc c = f.e.create("sd", SdA1Types.SOCHANGE, hdr, List.of(m("newLine", true, "material", f.goods, "uom", "EA", "qty", 2L)));
        assertEquals(20_000L, Data.lng(c.data(), "valueDelta"));
        f.e.act("sd", SdA1Types.SOCHANGE, c.number(), "apply", f.e.user);
        f.e.approve("sd", SdA1Types.SOCHANGE, c.number());
        Doc after = f.e.engine.get("sd", SdDocTypes.ORDER, o.number(), f.e.user);
        assertEquals(120_000L, after.amount());
        assertEquals(2, Data.lines(after.data()).size());
        assertEquals(2L, Data.lng(Data.lines(after.data()).get(1), "lineNo"));
    }

    @Test void salesReportsReadPostedBillingAndTheOpenBacklog() {
        Fix f = new Fix();
        f.billed(3);
        Doc open = f.order(f.goods, 4, 10_000L);
        f.e.act("sd", SdDocTypes.ORDER, open.number(), "confirm", f.e.user);
        SdReportsService r = new SdReportsService(f.e.p.records());
        Map<String, Object> backlog = r.backlog("1000", null, "INR");
        assertEquals(40_000L, backlog.get("totalOpenValue"));
        assertEquals(1, r.billingList("1000", null, null).size());
        Map<String, Object> byCustomer = r.sales("1000", "CUSTOMER", null, null, "INR");
        assertEquals(30_000L, byCustomer.get("total"));
        assertEquals("2026-11", ((Map<?, ?>) ((List<?>) r.sales("1000", "MONTH", null, null, "INR").get("rows")).get(0)).get("key"));
        assertThrows(PlatformException.Invalid.class, () -> r.sales("1000", "BOGUS", null, null, "INR"));
    }

    @Test void openQuotationsAndOrdersAreLoadedAsDraftsThroughTheEngine() {
        Fix f = new Fix();
        var md = f.e.p.md();
        MigrationService svc = new MigrationService(new InMemoryMigrationStore(), List.<com.alphaxine.alphavyne.platform.migration.api.ImportHandler>of(new SdB1Importers.OrderImporter(f.e.engine, md, f.e.p.org()), new SdB1Importers.QuotationImporter(f.e.engine, md, f.e.p.org())), f.e.p.audit(), f.e.p.clock());
        ImportRunner runner = new ImportRunner(svc);
        Set<String> perms = new HashSet<>(f.e.user.permissions());
        perms.addAll(Set.of("migration.import.read", "migration.import.stage", "migration.import.commit", "migration.import.rollback", SdB1.P_IMPORT_ORDER, SdB1.P_IMPORT_QUOTATION));
        Principal u = new Principal("u-mig", "migrator", "Migrator", perms, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        String csv = "legacyId,companyCode,customer,plant,docDate,material,qty,uom,unitPrice,storageLocation\nO-1,1000," + f.customer + ",1010,2026-11-01," + f.goods + ",5,EA,100.00,0001\n";
        BatchView b = svc.stage(new StageRequest("SD_ORDER", csv, "f.csv", null, null, null), u).batch();
        assertEquals(1, b.valid(), svc.rows(b.id(), null, 10, u).toString());
        assertEquals("COMMITTED", runner.commit(b.id(), "ALL", 0, u).status());
        Doc d = f.e.engine.get("sd", SdDocTypes.ORDER, svc.rows(b.id(), null, 10, u).get(0).ref(), f.e.user);
        assertEquals("DRAFT", d.status());
        assertEquals(50_000L, d.amount());
        BatchView bad = svc.stage(new StageRequest("SD_QUOTATION", "legacyId,companyCode,customer,plant,docDate,material,qty,uom\nQ-1,1000," + f.vendor + ",1010,2026-11-01," + f.goods + ",5,EA\n", "q.csv", null, null, null), u).batch();
        assertEquals(1, bad.invalid(), "a vendor is not a customer");
    }
}
