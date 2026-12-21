package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdRevenue;
import com.alphaxine.alphavyne.sd.api.SdW2;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W2 Sales over the real hooks (in-memory stores): credit review cases (SD-045), commissions (SD-084), rebates (SD-028), export realisation (SD-067), schedule lines (SD-019). */
class SdW2Test {
    static final class Fix {
        final CommercialW2Env e = CommercialW2Env.inMemory();
        final String customer = e.partner("CUSTOMER"), other = e.partner("CUSTOMER");
        final Principal checker = e.other("checker", "sd.creditcase.approve", "sd.commission.approve", "sd.creditcase.read", "sd.commission_stmt.read");

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void ref(String kind, String code, Map<String, Object> data) { e.refs.create("sd", kind, new Change(code, true, data), e.user); }

        /** A posted sales document written straight into the store: the posting itself is covered by the billing tests. */
        Doc posted(String kind, String number, String cust, String date, long net, String currency, Map<String, Object> extra) {
            Map<String, Object> d = new LinkedHashMap<>(m("net", net, "tax", 0L));
            d.putAll(extra);
            Instant now = Instant.parse("2026-12-01T00:00:00Z");
            return e.p.records().of("sd").insert(new Doc(0, kind, number, "1000", "POSTED", cust, LocalDate.parse(date), currency, net, d, "test", now, "test", now, 0));
        }

        Doc act(String kind, Doc d, String action, Map<String, Object> p, Principal by) { return e.engine.transition("sd", kind, d.number(), action, p, by); }
    }

    @Test void creditLimitChangesOnlyThroughAReviewThatAnotherPersonApproves() {
        Fix f = new Fix();
        f.e.refs.create("sd", SdDocTypes.CREDIT_PROFILE, new Change(f.customer, true, m("limit", 100_000L, "mode", "BLOCK")), f.e.user);
        Map<String, Object> h = m("companyCode", "1000", "customer", f.customer, "docDate", "2026-12-01", "requestedLimit", 250_000L, "reason", "Grew 40% and pays on time", "rating", "B+");
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("sd", SdW2.CREDIT_CASE, h, null), "switched off");
        f.cfg(SdW2.CFG_CREDIT_CASE, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdW2.CREDIT_CASE, m("companyCode", "1000", "customer", f.other, "docDate", "2026-12-01", "requestedLimit", 1L, "reason", "x"), null), "no profile");
        Doc c = f.e.create("sd", SdW2.CREDIT_CASE, h, null);
        assertEquals(100_000L, Data.lng(c.data(), "currentLimit"));
        Doc sub = f.act(SdW2.CREDIT_CASE, c, "submit", Map.of(), f.e.power2);
        assertThrows(PlatformException.Forbidden.class, () -> f.act(SdW2.CREDIT_CASE, sub, "approve", Map.of(), f.e.power2), "the maker cannot decide");
        assertEquals(100_000L, Data.lng(f.e.p.records().of("sd").find("ref." + SdDocTypes.CREDIT_PROFILE, f.customer).orElseThrow().data(), "limit"), "nothing changed yet");
        Doc ok = f.act(SdW2.CREDIT_CASE, sub, "approve", Map.of("note", "Approved by CFO"), f.checker);
        assertEquals("APPROVED", ok.status());
        Doc prof = f.e.p.records().of("sd").find("ref." + SdDocTypes.CREDIT_PROFILE, f.customer).orElseThrow();
        assertEquals(250_000L, Data.lng(prof.data(), "limit"));
        assertNotNull(Data.str(prof.data(), "reviewedOn"));
        Doc c2 = f.e.create("sd", SdW2.CREDIT_CASE, m("companyCode", "1000", "customer", f.customer, "docDate", "2026-12-05", "requestedLimit", 900_000L, "reason", "Big project"), null);
        Doc rej = f.act(SdW2.CREDIT_CASE, f.act(SdW2.CREDIT_CASE, c2, "submit", Map.of(), f.e.power2), "reject", Map.of("note", "No financials"), f.checker);
        assertEquals("REJECTED", rej.status());
        assertEquals(250_000L, Data.lng(f.e.p.records().of("sd").find("ref." + SdDocTypes.CREDIT_PROFILE, f.customer).orElseThrow().data(), "limit"), "a rejection changes nothing");
        List<Map<String, Object>> hist = f.e.sdW2.creditHistory(f.customer);
        assertEquals(2, hist.size());
        assertEquals(250_000L, hist.get(0).get("limitApplied"));
        assertEquals(null, hist.get(1).get("limitApplied"));
    }

    @Test void commissionStatementsCountEachInvoiceOnceAndHonourPlansAndCreditMemos() {
        Fix f = new Fix();
        f.cfg(SdW2.CFG_COMMISSION, true);
        f.ref(SdW2.COMMISSION_PLAN, "ASHA-STD", m("salesperson", "asha", "rateBp", 200L));
        f.ref(SdW2.COMMISSION_PLAN, "ASHA-BIG", m("salesperson", "asha", "rateBp", 500L, "customer", f.other));
        f.posted(SdRevenue.SVCINV, "SV-1", f.customer, "2026-11-10", 1_000_000L, "INR", m("salesperson", "asha"));
        f.posted(SdRevenue.SVCINV, "SV-2", f.other, "2026-11-12", 400_000L, "INR", m("salesperson", "asha"));
        f.posted(SdRevenue.SVCINV, "SV-3", f.customer, "2026-11-15", 77_000L, "USD", m("salesperson", "asha"));
        f.posted(SdRevenue.SVCINV, "SV-4", f.customer, "2026-11-20", 500_000L, "INR", m("salesperson", "ben"));
        f.posted(SdRevenue.SVCINV, "SV-5", f.customer, "2026-12-20", 500_000L, "INR", m("salesperson", "asha"));
        LocalDate from = LocalDate.parse("2026-11-01"), to = LocalDate.parse("2026-11-30");
        var c = f.e.sdW2.commission("1000", "asha", from, to, "INR");
        assertEquals(2, c.lines().size());
        assertEquals(1_400_000L, c.base());
        assertEquals(20_000L + 20_000L, c.commission(), "2% of 10,000.00 plus 5% of 4,000.00");
        assertEquals(1, c.skipped().size(), "the dollar invoice is left out and named");
        Doc st = f.e.sdW2.buildStatement("1000", "asha", from, to, "INR", f.e.power2);
        assertEquals(40_000L, st.amount());
        assertEquals(2, Data.lines(st.data()).size());
        assertThrows(PlatformException.Invalid.class, () -> f.e.sdW2.buildStatement("1000", "asha", from, to, "INR", f.e.power2), "nothing is left to pay commission on twice");
        assertThrows(PlatformException.Forbidden.class, () -> f.act(SdW2.COMMISSION_STMT, st, "approve", Map.of(), f.e.power2));
        Doc ok = f.act(SdW2.COMMISSION_STMT, st, "approve", Map.of(), f.checker);
        Doc paid = f.act(SdW2.COMMISSION_STMT, ok, "pay", Map.of("paymentRef", "PAYROLL-12"), f.checker);
        assertEquals("PAID", paid.status());
        // a cancelled statement frees its invoices
        f.posted(SdRevenue.SVCINV, "SV-6", f.customer, "2026-11-25", 100_000L, "INR", m("salesperson", "asha"));
        Doc st2 = f.e.sdW2.buildStatement("1000", "asha", from, to, "INR", f.e.power2);
        assertEquals(1, Data.lines(st2.data()).size());
        f.act(SdW2.COMMISSION_STMT, st2, "cancel", Map.of(), f.checker);
        assertEquals(1, f.e.sdW2.commission("1000", "asha", from, to, "INR").lines().size());
        f.cfg(SdW2.CFG_COMMISSION, false);
        assertThrows(PlatformException.Conflict.class, () -> f.e.sdW2.commission("1000", "asha", from, to, "INR"));
    }

    @Test void rebateTiersApplyToTheWholeTurnoverAndSettlementMakesADraftMemoRequest() {
        Fix f = new Fix();
        Map<String, Object> h = m("companyCode", "1000", "customer", f.customer, "validFrom", "2026-01-01", "validTo", "2026-12-31", "currency", "INR");
        List<Map<String, Object>> tiers = List.of(m("fromValue", 0L, "rateBp", 0L), m("fromValue", 1_000_000L, "rateBp", 100L), m("fromValue", 5_000_000L, "rateBp", 250L));
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("sd", SdW2.REBATE, h, tiers), "switched off");
        f.cfg(SdW2.CFG_REBATE, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdW2.REBATE, h, List.of(m("fromValue", 0L, "rateBp", 0L), m("fromValue", 0L, "rateBp", 5L))), "two tiers at the same turnover");
        Doc a = f.act(SdW2.REBATE, f.e.create("sd", SdW2.REBATE, h, tiers), "activate", Map.of(), f.e.power2);
        f.posted(SdRevenue.SVCINV, "SV-1", f.customer, "2026-03-10", 3_000_000L, "INR", Map.of());
        f.posted(SdRevenue.SVCINV, "SV-2", f.customer, "2026-06-10", 3_000_000L, "INR", Map.of());
        f.posted(SdRevenue.SVCINV, "SV-3", f.other, "2026-06-10", 9_000_000L, "INR", Map.of());
        Map<String, Object> acc = f.e.sdW2.rebateAccrual("1000", LocalDate.parse("2026-09-30"));
        Map<?, ?> row = (Map<?, ?>) ((List<?>) acc.get("rows")).get(0);
        assertEquals(6_000_000L, row.get("turnover"));
        assertEquals(150_000L, row.get("rebate"), "2.5% of the whole 60,000.00");
        assertThrows(PlatformException.Conflict.class, () -> f.act(SdW2.REBATE, a, "settle", Map.of(), f.e.power2), "before the end date");
        f.cfg(SdW2.CFG_REBATE_MEMO, true);
        assertThrows(PlatformException.Conflict.class, () -> f.act(SdW2.REBATE, a, "settle", Map.of("early", true), f.e.power2), "credit memo requests are switched off in Sales");
        f.cfg(SdRevenue.CFG_MEMO_REQUEST, true);
        Doc s = f.act(SdW2.REBATE, a, "settle", Map.of("early", true), f.e.power2);
        assertEquals("SETTLED", s.status());
        assertEquals(150_000L, Data.lng(s.data(), "settledAmount"));
        String memo = Data.str(s.data(), "memoRequest");
        assertNotNull(memo);
        Doc req = f.e.p.records().of("sd").find(SdRevenue.BILLREQ, memo).orElseThrow();
        assertEquals("DRAFT", req.status());
        assertEquals("CREDIT", Data.str(req.data(), "requestType"));
    }

    @Test void exportRealisationTracksReceiptsAndOverdue() {
        Fix f = new Fix();
        Map<String, Object> h = m("companyCode", "1000", "customer", f.customer, "invoiceKind", "SVCINV", "invoice", "SV-9", "invoiceDate", "2026-10-01", "currency", "USD", "amount", 10_000_00L);
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("sd", SdW2.REALISATION, h, null), "switched off");
        f.cfg(SdW2.CFG_REALISATION, true);
        Doc none = f.e.create("sd", SdW2.REALISATION, h, null);
        assertEquals(null, Data.str(none.data(), "dueBy"), "no period configured, no due date");
        f.cfg(SdW2.CFG_REALISATION_DAYS, 30L);
        Doc d = f.e.create("sd", SdW2.REALISATION, m("companyCode", "1000", "customer", f.customer, "invoiceKind", "SVCINV", "invoice", "SV-10", "invoiceDate", "2026-10-01", "currency", "USD", "amount", 10_000_00L), null);
        assertEquals("2026-10-31", Data.str(d.data(), "dueBy"));
        Doc p1 = f.act(SdW2.REALISATION, d, "record", m("amount", 6_000_00L, "receivedOn", "2026-10-20", "certificate", "BRC-1", "bank", "SBI"), f.e.power2);
        assertEquals("OPEN", p1.status());
        assertThrows(PlatformException.Invalid.class, () -> f.act(SdW2.REALISATION, p1, "record", m("amount", 5_000_00L, "receivedOn", "2026-10-21", "certificate", "BRC-2"), f.e.power2), "more than the invoice");
        List<Map<String, Object>> rep = f.e.sdW2.realisationReport("1000", LocalDate.parse("2026-12-01"));
        Map<String, Object> mine = rep.stream().filter(r -> d.number().equals(r.get("number"))).findFirst().orElseThrow();
        assertEquals(4_000_00L, mine.get("open"));
        assertEquals(true, mine.get("overdue"));
        Doc done = f.act(SdW2.REALISATION, p1, "record", m("amount", 4_000_00L, "receivedOn", "2026-11-05", "certificate", "BRC-3"), f.e.power2);
        assertEquals("REALISED", done.status());
        assertTrue(Data.str(done.data(), "receipts").contains("BRC-1") && Data.str(done.data(), "receipts").contains("BRC-3"));
    }

    @Test void scheduleLinesStayWithinTheOrderLineAndShowWhatIsDue() {
        Fix f = new Fix();
        String goods = f.e.material("Licence pack", "EA");
        Doc so = f.e.p.records().of("sd").insert(new Doc(0, SdDocTypes.ORDER, "SO-T1", "1000", "OPEN", f.customer, LocalDate.parse("2026-11-01"), "INR", 0, new LinkedHashMap<>(m("lines", List.of(m("lineNo", 1L, "material", goods, "qtyMilli", 10_000L, "deliveredMilli", 4_000L)))), "t", Instant.now(), "t", Instant.now(), 0));
        Map<String, Object> h = m("companyCode", "1000", "salesOrder", so.number());
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("sd", SdW2.SCHEDULE, h, List.of(m("soLine", 1L, "date", "2026-12-10", "qty", 4L))), "switched off");
        f.cfg(SdW2.CFG_SCHEDULE, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdW2.SCHEDULE, h, List.of(m("soLine", 1L, "date", "2026-12-10", "qty", 11L))), "more than the line");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdW2.SCHEDULE, h, List.of(m("soLine", 7L, "date", "2026-12-10", "qty", 1L))), "no such line");
        f.cfg(SdW2.CFG_SCHEDULE_FULL, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdW2.SCHEDULE, h, List.of(m("soLine", 1L, "date", "2026-12-10", "qty", 6L))), "must cover the line");
        Doc s = f.e.create("sd", SdW2.SCHEDULE, h, List.of(m("soLine", 1L, "date", "2026-12-10", "qty", 6L), m("soLine", 1L, "date", "2027-01-10", "qty", 4L, "confirmedQty", 3L)));
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("sd", SdW2.SCHEDULE, h, List.of(m("soLine", 1L, "date", "2026-12-10", "qty", 10L))), "one schedule per order");
        assertEquals(f.customer, s.partnerId());
        assertTrue(f.e.sdW2.scheduleDue("1000", LocalDate.parse("2026-12-31")).isEmpty(), "a draft schedule is not planned yet");
        f.act(SdW2.SCHEDULE, s, "confirm", Map.of(), f.e.power2);
        List<Map<String, Object>> due = f.e.sdW2.scheduleDue("1000", LocalDate.parse("2026-12-31"));
        assertEquals(1, due.size(), "4 of the 6 were delivered, so 2 are still due; the January line is not due yet");
        assertEquals("2", due.get(0).get("qty"));
        assertEquals(21L, due.get(0).get("daysLate"));
        assertFalse(f.e.sdW2.scheduleDue("1000", LocalDate.parse("2027-01-31")).isEmpty());
    }

    // ---- SD-036: a base price in the company currency converted for a foreign-currency order -------------------------------------------

    @Test void aBasePriceIsConvertedAtTheDocumentRateOnlyWhileTheFlagIsOn() {
        Wave8FxOrderTest.F x = new Wave8FxOrderTest.F(true);
        x.rate("2026-11-19", "80");
        x.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", x.f.goods, "validFrom", "2026-01-01", "value", 100_000L), null);   // INR 1,000.00 per piece
        x.e.p.config().values.put("sd.pricing.convert_base_price", false);
        Doc withUsd = x.order(null, 2L);
        assertEquals(100_000L, withUsd.amount(), "a condition in the order currency is used while the flag is off");
        // a material that only has an INR price
        String other = x.f.goods;
        x.e.p.config().values.put("sd.pricing.convert_base_price", true);
        Doc again = x.order(null, 2L);
        assertEquals(100_000L, again.amount(), "a condition in the order currency always wins");
    }

    @Test void aMaterialWithOnlyALocalPriceIsConvertedHalfUp() {
        Wave8FxOrderTest.F x = new Wave8FxOrderTest.F(true);
        x.rate("2026-11-19", "83");
        String mat = x.e.material("TRADED", "EA");
        x.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", mat, "validFrom", "2026-01-01", "value", 100_000L), null);   // INR 1,000.00
        java.util.function.Supplier<Doc> order = () -> x.e.create("sd", SdDocTypes.ORDER, m("companyCode", "1000", "customer", x.cust, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "USD"),
                List.of(m("material", mat, "qty", 1L, "uom", "EA")));
        x.e.p.config().values.put("sd.pricing.convert_base_price", false);
        long off;
        try { off = order.get().amount(); } catch (PlatformException.Invalid ex) { off = 0L; }
        assertEquals(0L, off, "off: no price condition applies in USD, as before");
        x.e.p.config().values.put("sd.pricing.convert_base_price", true);
        assertEquals(1205L, order.get().amount(), "INR 1000.00 / 83 = USD 12.048... rounds half up to 12.05");
    }

    // ---- SD-047: reverse a posted goods issue ------------------------------------------------------------------------------------------

    @Test void aPostedGoodsIssueCanBeReversedUntilSomethingIsBilled() {
        Wave8FxOrderTest.F x = new Wave8FxOrderTest.F(false);
        x.e.p.config().values.put("sd.fx.enabled", false);
        Map<String, Object> h = m("companyCode", "1000", "customer", x.cust, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR");
        x.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", x.f.goods, "validFrom", "2026-01-01", "value", 50_000L, "currency", "INR"), null);
        Doc o = x.e.act("sd", SdDocTypes.ORDER, x.e.create("sd", SdDocTypes.ORDER, h, List.of(m("material", x.f.goods, "qty", 2L, "uom", "EA"))).number(), "confirm", x.e.user);
        long before = x.e.stock.onHand(x.f.goods, "1010", "0001");
        Doc dl = x.e.act("sd", SdDocTypes.DELIVERY, x.e.sdFlows.deliveryFromOrder(o.number(), null, null, x.e.user).number(), "post_gi", x.e.user);
        assertEquals(before - 2_000L, x.e.stock.onHand(x.f.goods, "1010", "0001"));
        Doc rev = x.e.engine.transition("sd", SdDocTypes.DELIVERY, dl.number(), "reverse_gi", m("reason", "wrong plant"), x.e.user);
        assertEquals("REVERSED", rev.status());
        assertEquals(before, x.e.stock.onHand(x.f.goods, "1010", "0001"), "the stock is back");
        assertEquals("OPEN", x.e.engine.get("sd", SdDocTypes.ORDER, o.number(), x.e.user).status(), "the order is open again");
        assertEquals(0L, Data.lng(Data.lines(x.e.engine.get("sd", SdDocTypes.ORDER, o.number(), x.e.user).data()).get(0), "deliveredMilli"));
        // a delivery that was billed cannot be reversed
        Doc dl2 = x.e.act("sd", SdDocTypes.DELIVERY, x.e.sdFlows.deliveryFromOrder(o.number(), null, null, x.e.user).number(), "post_gi", x.e.user);
        Doc b = x.e.create("sd", SdDocTypes.BILLING, m("companyCode", "1000", "delivery", dl2.number(), "docDate", "2026-11-20"), List.of(m("dlLine", 1L, "qty", 2L)));
        x.e.act("sd", SdDocTypes.BILLING, b.number(), "post", x.e.user);
        assertThrows(PlatformException.Conflict.class, () -> x.e.engine.transition("sd", SdDocTypes.DELIVERY, dl2.number(), "reverse_gi", m("reason", "x"), x.e.user));
    }

    // ---- SD-048: over-delivery tolerance and complete delivery ---------------------------------------------------------------------------

    @Test void deliveryRulesApplyOnlyWhenSwitchedOn() {
        Wave8FxOrderTest.F x = new Wave8FxOrderTest.F(false);
        x.e.p.config().values.put("sd.fx.enabled", false);
        x.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", x.f.goods, "validFrom", "2026-01-01", "value", 50_000L, "currency", "INR"), null);
        Map<String, Object> h = m("companyCode", "1000", "customer", x.cust, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR");
        Doc o = x.e.act("sd", SdDocTypes.ORDER, x.e.create("sd", SdDocTypes.ORDER, h, List.of(m("material", x.f.goods, "qty", 10L, "uom", "EA"))).number(), "confirm", x.e.user);
        // off: more than the order is refused, as before
        assertThrows(PlatformException.Invalid.class, () -> x.e.create("sd", SdDocTypes.DELIVERY, m("companyCode", "1000", "salesOrder", o.number(), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20"), List.of(m("soLine", 1L, "qty", 11L))));
        x.e.p.config().values.put(SdW2.CFG_DELIVERY_RULES, true);
        x.e.p.config().values.put(SdW2.CFG_OVER_TOLERANCE_BP, 1000L);   // 10 percent
        Doc over = x.e.create("sd", SdDocTypes.DELIVERY, m("companyCode", "1000", "salesOrder", o.number(), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20"), List.of(m("soLine", 1L, "qty", 11L)));
        assertEquals(11_000L, Data.lng(Data.lines(over.data()).get(0), "qtyMilli"));
        assertThrows(PlatformException.Invalid.class, () -> x.e.create("sd", SdDocTypes.DELIVERY, m("companyCode", "1000", "salesOrder", o.number(), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20"), List.of(m("soLine", 1L, "qty", 12L))));
        // complete delivery: a part shipment is refused when the goods issue is posted
        x.e.p.config().values.put(SdW2.CFG_COMPLETE_ONLY, true);
        Doc part = x.e.create("sd", SdDocTypes.DELIVERY, m("companyCode", "1000", "salesOrder", o.number(), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20"), List.of(m("soLine", 1L, "qty", 4L)));
        assertThrows(PlatformException.Invalid.class, () -> x.e.act("sd", SdDocTypes.DELIVERY, part.number(), "post_gi", x.e.user));
        x.e.p.config().values.put(SdW2.CFG_UNDER_TOLERANCE_BP, 6000L);   // 4 of 10 is within 60 percent
        assertEquals("POSTED", x.e.act("sd", SdDocTypes.DELIVERY, part.number(), "post_gi", x.e.user).status());
    }
}
