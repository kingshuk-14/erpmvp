package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * WP-05 (A-400): service purchase order lines booked to cost objects at receipt, with a GR/IR accrual; real services over in-memory stores and ledger, hand-computed figures.
 * A service line: 10 units at 200.00 (20,000 minor) = 200,000. The expense account of the default rule is 550400, GR/IR clearing 230600 (the ledger balance below is debit minus credit).
 */
class Wave8ServiceAccrualTest {
    static final class Fix {
        final SalesExtFixture f = new SalesExtFixture();
        final SalesExtEnv e = f.e;
        final String svc = e.material("Cloud subscription", "EA");

        Fix() {
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-IT", true, Map.of("name", "IT (demo)", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
            e.p.config().values.put("mm.service_accrual_enabled", true);
        }

        Map<String, Object> line(long qty, long price, String type, String obj) {
            Map<String, Object> l = ErpEnv.m("material", svc, "qty", qty, "uom", "EA", "unitPrice", price, "lineKind", "SERVICE", "serviceType", "SOFTWARE");
            if (type != null) { l.put("costObjectType", type); l.put("costObject", obj); }
            return l;
        }

        Doc po(Map<String, Object> line) {
            Doc p = e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", f.vendor, "docDate", "2026-10-01", "currency", "INR"), List.of(line));
            return e.act("mm", MmDocTypes.PO, p.number(), "release", e.user);
        }

        Doc gr(Doc po, long qty, String date) {
            Doc g = e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", date), List.of(ErpEnv.m("poLine", 1L, "qty", qty)));
            return e.act("mm", MmDocTypes.GR, g.number(), "post", e.user);
        }

        Doc iv(Doc po, long qty, long price, String date, String no) {
            long net = Qty.value(Qty.milli(qty), price);
            Doc i = e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po.number(), "vendor", f.vendor, "invoiceNumber", no, "invoiceDate", date, "docDate", date, "currency", "INR", "grossAmount", net), List.of(ErpEnv.m("poLine", 1L, "qty", qty, "unitPrice", price)));
            return e.act("mm", MmDocTypes.IV, i.number(), "post", e.user);
        }

        long bal(String account) { return e.ledgerBalance.applyAsLong(account); }

        long ccActual() { return ((Number) ((ErpEnv) e).costing.actuals("1000", null, null, "CC-IT").get("total")).longValue(); }
    }

    @Test void withTheFlagOffServiceLinesAreRefusedAndGoodsAreUnchanged() {
        Fix x = new Fix();
        x.e.p.config().values.put("mm.service_accrual_enabled", false);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> x.po(x.line(10, 20_000, "COST_CENTER", "CC-IT")));
        assertTrue(ex.getMessage().contains("mm.service_accrual_enabled"), ex.getMessage());
        assertEquals(100_000L, x.e.stock.onHand(x.f.goods, "1010", "0001"), "the goods receipt of the fixture is untouched (100 pieces in thousandths)");
        assertEquals(-500_000L, x.bal("230600"), "GR/IR of the goods receipt: 100 x 40.00 + 100 x 10.00");
        assertEquals(0L, x.bal("550400"));
    }

    @Test void aServiceLineNeedsAValidCostObjectAndGoodsLinesMayNotCarryOne() {
        Fix x = new Fix();
        assertThrows(PlatformException.Invalid.class, () -> x.po(x.line(10, 20_000, null, null)), "no cost object");
        assertThrows(PlatformException.Invalid.class, () -> x.po(x.line(10, 20_000, "PROJECT", "PJ-NOPE")), "the project does not exist");
        assertThrows(PlatformException.Invalid.class, () -> x.po(x.line(10, 20_000, "PROJECT", "PJ-NOPE")).number());
        Map<String, Object> goods = ErpEnv.m("material", x.f.goods, "qty", 1L, "uom", "EA", "unitPrice", 4_000L, "costObjectType", "COST_CENTER", "costObject", "CC-IT");
        assertThrows(PlatformException.Invalid.class, () -> x.e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", x.f.vendor, "docDate", "2026-10-01", "currency", "INR"), List.of(goods)), "only service lines carry a cost object");
    }

    @Test void serviceReceiptBooksExpenseAgainstGrIrAndTheActualToTheCostCentreThenTheInvoiceClearsGrIr() {
        Fix x = new Fix();
        Doc po = x.po(x.line(10, 20_000, "COST_CENTER", "CC-IT"));
        long grir0 = x.bal("230600");
        Doc gr = x.gr(po, 10, "2026-11-19");
        assertEquals(200_000L, x.bal("550400"), "expense by service type (default rule)");
        assertEquals(grir0 - 200_000L, x.bal("230600"), "GR/IR equals the line value");
        assertEquals(200_000L, x.ccActual(), "the actual is on the cost centre");
        assertEquals(200_000L, Data.lng(gr.data(), "costBooked"));
        assertTrue(Data.str(gr.data(), "fiNumberSvc") != null);
        assertEquals(100_000L, x.e.stock.onHand(x.f.goods, "1010", "0001"), "no stock moved for the service");
        assertEquals("RECEIVED", x.e.engine.get("mm", MmDocTypes.PO, po.number(), x.e.user).status());
        Doc iv = x.iv(po, 10, 20_000, "2026-11-20", "SUB-1");
        assertEquals("POSTED", iv.status());
        assertEquals(grir0, x.bal("230600"), "the invoice clears GR/IR");
        assertEquals(200_000L, x.ccActual(), "the cost is not booked a second time");
        assertEquals("CLOSED", x.e.engine.get("mm", MmDocTypes.PO, po.number(), x.e.user).status());
    }

    @Test void theExistingThreeWayMatchStillRefusesAnOverInvoiceAndAnInvoiceBeforeReceiptIsBlockedNotPosted() {
        Fix x = new Fix();
        Doc po = x.po(x.line(10, 20_000, "COST_CENTER", "CC-IT"));
        Doc early = x.e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po.number(), "vendor", x.f.vendor, "invoiceNumber", "E-1", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 200_000L), List.of(ErpEnv.m("poLine", 1L, "qty", 10L, "unitPrice", 20_000L)));
        assertThrows(PlatformException.Invalid.class, () -> x.e.act("mm", MmDocTypes.IV, early.number(), "post", x.e.user), "nothing received yet");
        assertEquals("BLOCKED", x.e.act("mm", MmDocTypes.IV, early.number(), "park", x.e.user).status(), "the existing blocked path");
        x.gr(po, 10, "2026-11-19");
        assertThrows(PlatformException.Invalid.class, () -> x.iv(po, 11, 20_000, "2026-11-20", "OVER-Q"), "more than received");
        assertThrows(PlatformException.Invalid.class, () -> x.iv(po, 10, 21_000, "2026-11-20", "OVER-P"), "price above the order with zero tolerance");
        assertEquals(-200_000L - 500_000L, x.bal("230600"), "GR/IR untouched by the refused invoices");
    }

    @Test void aServiceReceiptToAProjectBooksTheWbsElementAndAServiceReceiptIsNotReversed() {
        Fix x = new Fix();
        Doc prj = x.e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Cloud project (demo)", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-IT"),
                List.of(ErpEnv.m("wbs", "1", "name", "Work"), ErpEnv.m("wbs", "1.1", "name", "Run", "parent", "1", "budget", 5_000_000L)));
        x.e.act("ps", PsDocTypes.PROJECT, prj.number(), "release", x.e.user);
        Map<String, Object> noWbs = x.line(10, 20_000, "PROJECT", prj.number());
        assertThrows(PlatformException.Invalid.class, () -> x.po(noWbs), "a project line names the WBS element");
        Map<String, Object> l = x.line(10, 20_000, "PROJECT", prj.number()); l.put("wbs", "1.1");
        Doc gr = x.gr(x.po(l), 10, "2026-11-19");
        List<Doc> costs = x.e.p.records().of("ps").list(RecordStore.Query.of(PsDocTypes.COST).data("project", prj.number()));
        assertEquals(1, costs.size()); assertEquals(200_000L, costs.get(0).amount()); assertEquals("1.1", Data.str(costs.get(0).data(), "wbs"));
        assertEquals(200_000L, Data.lng(x.e.projects.budgetVsActual(prj.number()), "totalActual"));
        String head = x.e.ledgerHead.get();
        assertThrows(PlatformException.Invalid.class, () -> x.e.act("mm", MmDocTypes.GR, gr.number(), "reverse", x.e.user), "needs a reason, and a service receipt is not reversed here");
        assertThrows(PlatformException.Invalid.class, () -> x.e.engine.transition("mm", MmDocTypes.GR, gr.number(), "reverse", Map.of("reason", "oops"), x.e.user));
        assertEquals(head, x.e.ledgerHead.get(), "the refusal changed nothing");
    }

    @Test void theGrIrReportAgesTheBalancePerVendorAndLineAndPostsNothing() {
        Fix x = new Fix();
        Doc a = x.po(x.line(10, 20_000, "COST_CENTER", "CC-IT")), b = x.po(x.line(5, 20_000, "COST_CENTER", "CC-IT"));
        x.gr(a, 10, "2026-10-05");
        x.gr(b, 5, "2026-11-19");
        x.iv(a, 4, 20_000, "2026-11-20", "A-1");
        String head = x.e.ledgerHead.get();
        LocalDate asOf = LocalDate.parse("2026-11-30");
        @SuppressWarnings("unchecked") Map<String, Object> r = x.e.grir.report("1000", asOf, null, "SERVICE", x.e.user);
        assertEquals(220_000L, Data.lng(r, "total"), "6 of line A (120,000) and 5 of line B (100,000)");
        assertEquals(100_000L, Data.lng(r, "b0"), "received 11 days ago");
        assertEquals(120_000L, Data.lng(r, "b1"), "received 56 days ago: the invoice of 4 cleared the oldest receipt first, the rest stays 56 days old");
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        assertEquals(2, rows.size());
        assertEquals(56L, Data.lng(rows.get(0), "ageDays")); assertEquals(6_000L, Data.lng(rows.get(0), "openMilli")); assertEquals("SERVICE", rows.get(0).get("lineKind"));
        assertEquals(1, ((List<?>) r.get("vendors")).size());
        assertEquals(720_000L, Data.lng(x.e.grir.report("1000", asOf, null, null, x.e.user), "total"), "with goods: + 500,000 from the fixture receipt (11 days)");
        assertEquals(0L, Data.lng(x.e.grir.report("1000", LocalDate.parse("2026-10-01"), null, "SERVICE", x.e.user), "total"), "nothing was received by then");
        assertEquals(0L, Data.lng(x.e.grir.report("1000", asOf, "NO-SUCH-VENDOR", null, x.e.user), "total"));
        assertEquals(head, x.e.ledgerHead.get(), "no automatic reversal, nothing posted");
        assertEquals(false, r.get("posts"));
        assertThrows(PlatformException.Invalid.class, () -> x.e.grir.report("1000", null, null, null, x.e.user));
    }
}
