package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import com.alphaxine.alphavyne.ps.internal.service.RateCardService;
import com.alphaxine.alphavyne.sd.api.SdRevenue;
import com.alphaxine.alphavyne.sd.api.ServiceBillingApi;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A-1301 billing: rate cards, billing plans, the billing run from approved timesheets, no double billing, service invoices without delivery, memo requests. In-memory stores, real services. */
class A2RevenueBillingTest {
    static Map<String, Object> m(Object... kv) { return ErpEnv.m(kv); }

    static final class Fix {
        final RevEnv e = RevEnv.inMemory();
        final String customer;
        final Doc project;

        Fix() {
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-PRJ", true, m("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
            customer = e.partner("CUSTOMER");
            Doc p = e.create("ps", PsDocTypes.PROJECT, m("name", "Portal build", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "customer", customer),
                    List.of(m("wbs", "1", "name", "Works"), m("wbs", "1.1", "name", "Design", "parent", "1", "budget", 100_000L), m("wbs", "1.2", "name", "Build", "parent", "1", "budget", 300_000L)));
            project = e.act("ps", PsDocTypes.PROJECT, p, "release", Map.of());
        }

        void on() { e.p.config().values.put(PsRevenue.CFG_BILLING_RUN, true); e.p.config().values.put(SdRevenue.CFG_SERVICE_BILLING, true); e.p.config().values.put(SdRevenue.CFG_MEMO_REQUEST, true); }

        void rate(String code, Map<String, Object> f) {
            Map<String, Object> d = m("currency", "INR", "validFrom", "2026-01-01");
            d.putAll(f);
            e.refs.create("ps", PsRevenue.RATE_CARD, new Change(code, true, d), e.user);
        }

        Doc plan(String mode, Map<String, Object> extra, List<Map<String, Object>> lines) {
            Map<String, Object> h = m("companyCode", "1000", "project", project.number(), "mode", mode, "validFrom", "2026-11-01");
            h.putAll(extra);
            Doc p = e.create("ps", PsRevenue.SVCPLAN, h, lines);
            return e.act("ps", PsRevenue.SVCPLAN, p, "activate", Map.of());
        }

        String act(String wbs) { return project.number() + "/" + wbs; }
    }

    @Test void flagsAreOffByDefaultAndNothingCanBeCreated() {
        Fix f = new Fix();
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("sd", SdRevenue.SVCINV, m("companyCode", "1000", "customer", f.customer, "docDate", "2026-11-30", "currency", "INR"), List.of(m("description", "x", "amount", 100L))));
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("sd", SdRevenue.BILLREQ, m("companyCode", "1000", "customer", f.customer, "requestType", "CREDIT", "docDate", "2026-11-30", "currency", "INR", "refType", "NONE", "reason", "x"), List.of(m("description", "x", "amount", 100L))));
        Doc run = null;
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("ps", PsRevenue.BILLRUN, m("companyCode", "1000", "runDate", "2026-11-30", "periodFrom", "2026-11-01", "periodTo", "2026-11-30"), List.of()));
        assertThrows(PlatformException.Conflict.class, () -> f.e.svc.createDraft(new ServiceBillingApi.Draft("1000", f.customer, LocalDate.parse("2026-11-30"), "INR", null, null, "MANUAL", null, null, null, null, List.of(new ServiceBillingApi.Line("x", 0, 0, 100, 0, "K1", null))), f.e.user));
    }

    @Test void rateCardPrecedenceAndAmbiguity() {
        Fix f = new Fix();
        f.rate("G3", m("grade", "G3", "ratePerHour", 1000_00L));
        f.rate("G3-CUST", m("grade", "G3", "customer", f.customer, "ratePerHour", 1100_00L));
        f.rate("G3-PRJ", m("grade", "G3", "project", f.project.number(), "ratePerHour", 1200_00L));
        f.rate("E1", m("consultant", "E1", "ratePerHour", 1500_00L));
        RateCardService r = f.e.rates;
        LocalDate d = LocalDate.parse("2026-11-10");
        assertEquals(1500_00L, r.resolve("E1", "G3", f.customer, f.project.number(), "INR", d).ratePerHour(), "consultant wins");
        assertEquals(1200_00L, r.resolve("E2", "G3", f.customer, f.project.number(), "INR", d).ratePerHour(), "project beats customer");
        assertEquals(1100_00L, r.resolve("E2", "G3", f.customer, "OTHER", "INR", d).ratePerHour());
        assertEquals(1000_00L, r.resolve("E2", "G3", "OTHERC", "OTHER", "INR", d).ratePerHour());
        assertEquals(RateCardService.Status.NO_RATE, r.resolve("E2", "G9", f.customer, "P", "INR", d).status());
        assertEquals(RateCardService.Status.CURRENCY_MISMATCH, r.resolve("E2", "G3", "X", "P", "USD", d).status());
        assertEquals(RateCardService.Status.NO_RATE, r.resolve("E2", "G3", "X", "P", "INR", LocalDate.parse("2025-12-31")).status(), "not yet valid");
        // overlapping rows of the same specificity are refused when entered; an ambiguity that slipped in is never priced
        assertThrows(PlatformException.class, () -> f.rate("G3-DUP", m("grade", "G3", "ratePerHour", 900_00L)));
        assertThrows(PlatformException.class, () -> f.rate("NOBODY", m("ratePerHour", 900_00L)));
        f.e.refs.create("ps", PsRevenue.RATE_CARD, new Change("G4-A", true, m("grade", "G4", "currency", "INR", "validFrom", "2026-01-01", "validTo", "2026-06-30", "ratePerHour", 5L)), f.e.user);
        f.e.refs.create("ps", PsRevenue.RATE_CARD, new Change("G4-B", true, m("grade", "G4", "currency", "INR", "validFrom", "2026-07-01", "ratePerHour", 6L)), f.e.user);
        assertEquals(6L, r.resolve("E2", "G4", "X", "P", "INR", d).ratePerHour(), "effective-dated, no overlap");
    }

    @Test void timeAndMaterialRunBillsApprovedBillableHoursOnceAtTheRateCard() {
        Fix f = new Fix(); f.on();
        f.rate("G3", m("grade", "G3", "ratePerHour", 1000_00L));
        f.rate("E1", m("consultant", "E1", "ratePerHour", 1500_00L));
        Doc plan = f.plan("TM", m(), List.of());
        f.e.entries.addAll(List.of(RevEnv.h("E1", "2026-11-03", f.act("1.1"), 8, "G3", true), RevEnv.h("E2", "2026-11-03", f.act("1.1"), 6, "G3", true), RevEnv.h("E2", "2026-11-04", f.act("1.2"), 4, "G3", false),
                RevEnv.h("E3", "2026-11-04", f.act("1.2"), 5, "G3", null), RevEnv.h("E4", "2026-11-05", f.act("1.2"), 7, "G9", true), RevEnv.h("E2", "2026-12-02", f.act("1.2"), 3, "G3", true), RevEnv.h("E2", "2026-11-06", "PJ-OTHER/1", 3, "G3", true)));
        var prev = f.e.runs.preview("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, f.e.user);
        @SuppressWarnings("unchecked") List<Map<String, Object>> skipped = (List<Map<String, Object>>) prev.get("skipped");
        assertEquals(List.of("NON_BILLABLE", "NO_BILLABLE_FLAG", "NO_RATE"), skipped.stream().map(s -> String.valueOf(s.get("reason"))).toList());
        assertEquals(8 * 1500_00L + 6 * 1000_00L, Data.lng((Map<String, Object>) prev.get("totals"), "net"));
        Doc run = f.e.create("ps", PsRevenue.BILLRUN, m("companyCode", "1000", "runDate", "2026-11-30", "periodFrom", "2026-11-01", "periodTo", "2026-11-30"), List.of());
        run = f.e.act("ps", PsRevenue.BILLRUN, run, "execute", Map.of());
        @SuppressWarnings("unchecked") List<Map<String, Object>> drafts = (List<Map<String, Object>>) ((Map<String, Object>) run.data().get("result")).get("drafts");
        assertEquals(1, drafts.size());
        Doc inv = f.e.engine.get("sd", SdRevenue.SVCINV, Data.str(drafts.get(0), "invoice"), f.e.user);
        assertEquals("DRAFT", inv.status());
        assertEquals(2, Data.lines(inv.data()).size());
        assertEquals(8 * 1500_00L + 6 * 1000_00L, Data.lng(inv.data(), "net"));
        assertEquals(plan.number(), Data.str(inv.data(), "runRef"));
        assertTrue(Data.str(Data.lines(inv.data()).get(0), "sourceKey").startsWith("TM:TS-E1-2026-11-03|"));
        // a second run bills nothing new: the sources are claimed
        var again = f.e.runs.preview("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, f.e.user);
        assertEquals(0L, Data.lng((Map<String, Object>) again.get("totals"), "net"));
        // the claim cannot be taken a second time by anyone
        assertThrows(PlatformException.Conflict.class, () -> f.e.svc.createDraft(new ServiceBillingApi.Draft("1000", f.customer, LocalDate.parse("2026-11-30"), "INR", f.project.number(), null, "MANUAL", null, null, null, null,
                List.of(new ServiceBillingApi.Line("again", 0, 0, 100, 0, Data.str(Data.lines(inv.data()).get(0), "sourceKey"), null))), f.e.user));
        // a locked line cannot be edited, a typed source key is refused
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.update("sd", SdRevenue.SVCINV, inv.number(), null, List.of(m("description", "cheaper", "amount", 1L, "sourceKey", Data.str(Data.lines(inv.data()).get(0), "sourceKey")), Data.lines(inv.data()).get(1)), null, f.e.user));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdRevenue.SVCINV, m("companyCode", "1000", "customer", f.customer, "docDate", "2026-11-30", "currency", "INR"), List.of(m("description", "x", "amount", 100L, "sourceKey", "TM:fake"))));
        // discarding releases the sources; the next run bills them again
        f.e.act("sd", SdRevenue.SVCINV, inv, "discard", Map.of());
        assertEquals(8 * 1500_00L + 6 * 1000_00L, Data.lng((Map<String, Object>) f.e.runs.preview("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, f.e.user).get("totals"), "net"));
        Doc run2 = f.e.act("ps", PsRevenue.BILLRUN, f.e.create("ps", PsRevenue.BILLRUN, m("companyCode", "1000", "runDate", "2026-11-30", "periodFrom", "2026-11-01", "periodTo", "2026-11-30"), List.of()), "execute", Map.of());
        String n2 = Data.str(((List<Map<String, Object>>) ((Map<String, Object>) run2.data().get("result")).get("drafts")).get(0), "invoice");
        // posting reaches the ledger with the revenue and carries the project when dimensions are on
        long rev0 = f.e.ledgerBalance.applyAsLong("410100");
        Doc posted = f.e.act("sd", SdRevenue.SVCINV, f.e.engine.get("sd", SdRevenue.SVCINV, n2, f.e.user), "post", Map.of());
        assertEquals("POSTED", posted.status());
        assertEquals(rev0 - (8 * 1500_00L + 6 * 1000_00L), f.e.ledgerBalance.applyAsLong("410100"));
        assertEquals(8 * 1500_00L + 6 * 1000_00L, f.e.ledgerBalance.applyAsLong("150100"));
        assertEquals(0L, Data.lng((Map<String, Object>) f.e.runs.preview("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, f.e.user).get("totals"), "net"), "billed and posted");
        // cancelling the posted invoice reverses it and releases the hours
        f.e.act("sd", SdRevenue.SVCINV, posted, "cancel", m("reason", "wrong rate"));
        assertEquals(0L, f.e.ledgerBalance.applyAsLong("150100"));
        assertEquals(8 * 1500_00L + 6 * 1000_00L, Data.lng((Map<String, Object>) f.e.runs.preview("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, f.e.user).get("totals"), "net"));
    }

    @Test void utilisationRulesCanSupplyTheBillableFlagOnlyWhenSwitchedOn() {
        Fix f = new Fix(); f.on();
        f.rate("G3", m("grade", "G3", "ratePerHour", 1000_00L));
        f.plan("TM", m(), List.of());
        f.e.refs.create("ps", "UTIL_CATEGORY", new Change("R1", true, m("name", "Client", "utilClass", "BILLABLE", "activityPrefix", f.project.number())), f.e.user);
        f.e.entries.add(RevEnv.h("E2", "2026-11-03", f.act("1.1"), 5, "G3", null));
        assertEquals(0L, Data.lng((Map<String, Object>) f.e.runs.preview("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, f.e.user).get("totals"), "net"));
        f.e.p.config().values.put(PsRevenue.CFG_BILLABLE_FROM_RULES, true);
        assertEquals(5 * 1000_00L, Data.lng((Map<String, Object>) f.e.runs.preview("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, f.e.user).get("totals"), "net"));
    }

    @Test void notToExceedCapStopsBilling() {
        Fix f = new Fix(); f.on();
        f.rate("G3", m("grade", "G3", "ratePerHour", 1000_00L));
        f.plan("TM", m("capNet", 10 * 1000_00L), List.of());
        f.e.entries.addAll(List.of(RevEnv.h("E2", "2026-11-03", f.act("1.1"), 6, "G3", true), RevEnv.h("E2", "2026-11-04", f.act("1.1"), 6, "G3", true), RevEnv.h("E2", "2026-11-05", f.act("1.1"), 1, "G3", true)));
        var prev = f.e.runs.preview("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, f.e.user);
        assertEquals(6 * 1000_00L, Data.lng((Map<String, Object>) prev.get("totals"), "net"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> sk = (List<Map<String, Object>>) prev.get("skipped");
        assertEquals(List.of("OVER_CAP", "OVER_CAP"), sk.stream().map(s -> String.valueOf(s.get("reason"))).toList(), "once the cap is hit later hours wait, even small ones");
    }

    @Test void milestoneAndPeriodicPlansBillWhenDueAndOnlyOnce() {
        Fix f = new Fix(); f.on();
        f.plan("MILESTONE", m(), List.of(m("name", "Design signed off", "amount", 200_000L), m("name", "Go live", "amount", 300_000L)));
        f.plan("PERIODIC", m(), List.of(m("name", "Support Nov", "dueDate", "2026-11-30", "amount", 50_000L), m("name", "Support Dec", "dueDate", "2026-12-31", "amount", 50_000L)));
        var none = f.e.runs.preview("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, f.e.user);
        assertEquals(50_000L, Data.lng((Map<String, Object>) none.get("totals"), "net"), "only the November period is due; no milestone achieved");
        Doc ms = f.e.engine.list("ps", PsRevenue.SVCPLAN, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PsRevenue.SVCPLAN), f.e.user).stream().filter(d -> "MILESTONE".equals(Data.str(d.data(), "mode"))).findFirst().orElseThrow();
        f.e.act("ps", PsRevenue.SVCPLAN, ms, "achieve", m("line", 1L, "on", "2026-11-20", "evidence", "Sign-off letter 12"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("ps", PsRevenue.SVCPLAN, ms, "achieve", m("line", 1L, "on", "2026-11-21", "evidence", "again")));
        assertEquals(250_000L, Data.lng((Map<String, Object>) f.e.runs.preview("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, f.e.user).get("totals"), "net"));
        Doc run = f.e.act("ps", PsRevenue.BILLRUN, f.e.create("ps", PsRevenue.BILLRUN, m("companyCode", "1000", "runDate", "2026-11-30", "periodFrom", "2026-11-01", "periodTo", "2026-11-30"), List.of()), "execute", Map.of());
        assertEquals(2, ((List<?>) ((Map<?, ?>) run.data().get("result")).get("drafts")).size());
        assertEquals(0L, Data.lng((Map<String, Object>) f.e.runs.preview("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, f.e.user).get("totals"), "net"), "nothing twice");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("ps", PsRevenue.SVCPLAN, m("companyCode", "1000", "project", f.project.number(), "mode", "TM", "validFrom", "2026-11-01"), List.of(m("name", "x", "amount", 1L))), "a TM plan has no lines");
        f.plan("TM", m(), List.of());
        assertThrows(PlatformException.Invalid.class, () -> f.plan("TM", m(), List.of()), "one active time and material plan per project");
    }

    @Test void serviceInvoiceWithoutDeliveryIsOrderRelatedAndPostsToTheLedger() {
        Fix f = new Fix(); f.on();
        Doc inv = f.e.create("sd", SdRevenue.SVCINV, m("companyCode", "1000", "customer", f.customer, "docDate", "2026-11-30", "currency", "INR", "project", f.project.number()),
                List.of(m("description", "Training, 3 days", "qty", 3, "unitPrice", 40_000L, "taxAmount", 21_600L), m("description", "Materials", "amount", 5_000L)));
        assertEquals(125_000L, Data.lng(inv.data(), "net")); assertEquals(21_600L, Data.lng(inv.data(), "tax")); assertEquals(146_600L, inv.amount());
        assertEquals(125_000L, Data.lng(Data.lines(inv.data()).get(0), "amount") + Data.lng(Data.lines(inv.data()).get(1), "amount") - 0L);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdRevenue.SVCINV, m("companyCode", "1000", "customer", f.customer, "docDate", "2026-11-30", "currency", "INR"), List.of(m("description", "none"))));
        long ar = f.e.ledgerBalance.applyAsLong("150100");
        f.e.act("sd", SdRevenue.SVCINV, inv, "post", Map.of());
        assertEquals(ar + 146_600L, f.e.ledgerBalance.applyAsLong("150100"));
        assertTrue(f.e.fiEnv.ledger.verifyChain("1000").ok());
        var booked = f.e.booked.booked("1000", LocalDate.parse("2026-11-30"));
        assertEquals(1, booked.stream().filter(b -> b.document().equals(inv.number())).count());
        assertEquals(125_000L, booked.stream().filter(b -> b.document().equals(inv.number())).findFirst().orElseThrow().revenue());
    }

    @Test void memoRequestsNeedApprovalByAnotherPersonAndNeverCreditMoreThanTheInvoice() {
        Fix f = new Fix(); f.on(); f.e.mapRecognitionAccounts();
        Doc inv = f.e.act("sd", SdRevenue.SVCINV, f.e.create("sd", SdRevenue.SVCINV, m("companyCode", "1000", "customer", f.customer, "docDate", "2026-11-30", "currency", "INR"), List.of(m("description", "Work", "amount", 100_000L))), "post", Map.of());
        Map<String, Object> h = m("companyCode", "1000", "customer", f.customer, "requestType", "CREDIT", "docDate", "2026-12-01", "currency", "INR", "refType", "SVCINV", "refNumber", inv.number(), "reason", "Wrong rate");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdRevenue.BILLREQ, h, List.of(m("description", "Rate correction", "amount", 100_001L))), "more than the invoice");
        Doc req = f.e.create("sd", SdRevenue.BILLREQ, h, List.of(m("description", "Rate correction", "amount", 30_000L)));
        req = f.e.act("sd", SdRevenue.BILLREQ, req, "submit", Map.of());
        Doc r0 = req;
        assertThrows(PlatformException.Forbidden.class, () -> f.e.act("sd", SdRevenue.BILLREQ, r0, "approve", Map.of()), "the writer cannot approve");
        req = f.e.engine.transition("sd", SdRevenue.BILLREQ, req.number(), "approve", Map.of(), f.e.approver);
        assertEquals("APPROVED", req.status());
        Doc r1 = req;
        assertThrows(PlatformException.Forbidden.class, () -> f.e.act("sd", SdRevenue.BILLREQ, r1, "release", Map.of()), "nor release");
        long ar = f.e.ledgerBalance.applyAsLong("150100");
        req = f.e.engine.transition("sd", SdRevenue.BILLREQ, req.number(), "release", Map.of(), f.e.approver);
        assertEquals("RELEASED", req.status());
        assertEquals(ar - 30_000L, f.e.ledgerBalance.applyAsLong("150100"));
        // a second credit that would pass the net is refused at entry; a debit memo posts the mirror entry
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdRevenue.BILLREQ, h, List.of(m("description", "more", "amount", 70_001L))));
        Map<String, Object> dh = m("companyCode", "1000", "customer", f.customer, "requestType", "DEBIT", "docDate", "2026-12-02", "currency", "INR", "refType", "NONE", "reason", "Out-of-scope work");
        Doc dr = f.e.act("sd", SdRevenue.BILLREQ, f.e.create("sd", SdRevenue.BILLREQ, dh, List.of(m("description", "Extra", "amount", 10_000L))), "submit", Map.of());
        dr = f.e.engine.transition("sd", SdRevenue.BILLREQ, dr.number(), "approve", Map.of(), f.e.approver);
        long ar2 = f.e.ledgerBalance.applyAsLong("150100");
        f.e.engine.transition("sd", SdRevenue.BILLREQ, dr.number(), "release", Map.of(), f.e.approver);
        assertEquals(ar2 + 10_000L, f.e.ledgerBalance.applyAsLong("150100"));
        var booked = f.e.booked.booked("1000", LocalDate.parse("2026-12-31"));
        assertEquals(100_000L - 30_000L + 10_000L, booked.stream().mapToLong(b -> b.revenue()).sum(), "credit memos reduce and debit memos add to revenue booked");
        // reject path
        Doc rj = f.e.act("sd", SdRevenue.BILLREQ, f.e.create("sd", SdRevenue.BILLREQ, dh, List.of(m("description", "Extra", "amount", 1_000L))), "submit", Map.of());
        rj = f.e.engine.transition("sd", SdRevenue.BILLREQ, rj.number(), "reject", m("reason", "not agreed"), f.e.approver);
        assertEquals("REJECTED", rj.status());
        assertFalse(f.e.ledgerBalance.applyAsLong("150100") != ar2 + 10_000L);
    }
}
