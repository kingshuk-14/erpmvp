package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave 8 closure rows (stand-in harness evidence only, not Maven). Clock 2026-11-19. */
class Wave8ClosureTest {
    private static Doc po(SrcCloseEnv e, Principal by, String vendor, String material, long price, String reason) {
        Map<String, Object> line = ErpEnv.m("material", material, "qty", 10, "uom", "KG", "unitPrice", price);
        if (reason != null) line.put("priceOverrideReason", reason);
        return e.engine.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(line), by);
    }

    // ---- A-342: manual PO price against the purchasing price condition ------------------------------------------------------------------

    @Test void aManualPoPriceDifferentFromThePriceConditionNeedsThePermissionAndAReason() {
        SrcCloseEnv e = SrcCloseEnv.inMemory();
        String v = e.partner("VENDOR"), steel = e.material("Steel", "KG");
        e.engine.create("mm", MmAwardTypes.PRICECOND, ErpEnv.m("companyCode", "1000", "vendor", v, "material", steel, "currency", "INR", "unitPrice", 4_700L, "validFrom", "2026-11-01", "validTo", "2027-06-30"), null, e.user);
        Set<String> few = new HashSet<>(e.user.permissions()); few.remove("mm.po.price_override");
        Principal buyer = new Principal("u-buyer", "buyer", "Buyer", few, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        assertEquals(4_700L, Data.lng(Data.lines(po(e, buyer, v, steel, 4_700L, null).data()).get(0), "unitPrice"), "the condition price is the default source: no permission needed");
        PlatformException.Invalid no = assertThrows(PlatformException.Invalid.class, () -> po(e, buyer, v, steel, 4_000L, "negotiated"));
        assertTrue(no.errors().get(0).contains("mm.po.price_override"), no.errors().toString());
        PlatformException.Invalid noReason = assertThrows(PlatformException.Invalid.class, () -> po(e, e.user, v, steel, 4_000L, null));
        assertTrue(noReason.errors().get(0).contains("reason"), noReason.errors().toString());
        assertThrows(PlatformException.Invalid.class, () -> po(e, e.user, v, steel, 4_000L, "  "), "a blank reason is no reason");
        Map<String, Object> l = Data.lines(po(e, e.user, v, steel, 4_000L, "Spot quote 19-Nov").data()).get(0);
        assertEquals("sales.user", l.get("priceOverrideBy")); assertEquals(4_700L, Data.lng(l, "conditionPrice"));
        String other = e.material("Copper", "KG");
        assertEquals(1, Data.lines(po(e, buyer, v, other, 123L, null).data()).size(), "no condition for this material: nothing to override");
    }

    // ---- FI-002: invoice review queue, blocked-invoice release, payment proposal review ---------------------------------------------------

    private static Doc invoiceDoc(ErpEnv e, String po, String vendor, String no, long qty, long price) {
        return e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po, "vendor", vendor, "invoiceNumber", no, "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", qty * price),
                List.of(ErpEnv.m("poLine", 1L, "qty", qty, "unitPrice", price)));
    }

    @Test void theInvoiceReviewRowShowsTheMatchTheDifferencesAndAMatchThatCannotBeMade() {
        PaymentRunDepthTest.F f = new PaymentRunDepthTest.F();
        Doc clean = invoiceDoc(f.e, f.po, f.vendor, "V-CLEAN", 10, 1_000L);
        Doc dear = invoiceDoc(f.e, f.po, f.vendor, "V-DEAR", 10, 1_500L);
        Map<String, Object> a = f.e.invoices.reviewRow(clean), b = f.e.invoices.reviewRow(dear);
        assertEquals(Boolean.TRUE, a.get("clean")); assertEquals(Boolean.FALSE, b.get("clean"));
        assertTrue(((List<?>) b.get("codes")).contains("PRICE_VARIANCE")); assertEquals(5_000L, ((Number) b.get("variance")).longValue());
        assertEquals(null, a.get("error"));
        // blocked for review, then rejected with a reason or released; both leave the queue
        Doc blocked = f.e.act("mm", MmDocTypes.IV, dear.number(), "park", f.e.user);
        assertEquals("BLOCKED", blocked.status()); assertEquals("BLOCKED", f.e.invoices.reviewRow(blocked).get("status"));
        Doc released = f.e.act("mm", MmDocTypes.IV, dear.number(), "release", f.e.user);
        assertEquals("POSTED", released.status()); assertEquals("sales.user", released.data().get("releasedBy"), "who released the difference is kept");
        // an invoice for a different total cannot even be matched: reported, not hidden
        Doc wrong = f.e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", f.po, "vendor", f.vendor, "invoiceNumber", "V-WRONG", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 1L),
                List.of(ErpEnv.m("poLine", 1L, "qty", 5L, "unitPrice", 1_000L)));
        String err = (String) f.e.invoices.reviewRow(wrong).get("error");
        assertTrue(err != null && err.contains("does not equal"), String.valueOf(err));
    }

    @Test void thePaymentProposalReviewListsTheItemsAndCatchesALateBlockOrAChangedItemWithoutPosting() {
        PaymentRunDepthTest.F f = new PaymentRunDepthTest.F();
        f.invoice("V-1", 10); f.invoice("V-2", 5);
        Doc run = f.run();
        Map<String, Object> r = f.e.payruns.review(run);
        assertEquals(15_000L, ((Number) r.get("totalGross")).longValue()); assertEquals(Boolean.TRUE, r.get("readyToPost")); assertEquals(2L, ((Number) r.get("invoices")).longValue());
        @SuppressWarnings("unchecked") List<Map<String, Object>> vendors = (List<Map<String, Object>>) r.get("vendors");
        assertEquals(1, vendors.size()); assertEquals(2, ((List<?>) vendors.get(0).get("items")).size());
        f.e.refs.create("fi", com.alphaxine.alphavyne.fi.api.FiDocTypes.VENDOR_BLOCK, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change(f.vendor, true, Map.of("reason", "Disputed")), f.e.user);
        Map<String, Object> late = f.e.payruns.review(run);
        assertEquals(Boolean.FALSE, late.get("readyToPost")); assertTrue(String.valueOf(late.get("problems")).contains("Disputed"), String.valueOf(late.get("problems")));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> f.e.act("fi", com.alphaxine.alphavyne.fi.api.FiDocTypes.PAYRUN, run.number(), "post", f.e.user)).getMessage().contains("Disputed"), "posting refuses what the review flagged");
    }

    // ---- FI-011: purchase commitments feed the cash forecast -------------------------------------------------------------------------------

    @Test void purchaseCommitmentsAreTheOrderedAndNotYetInvoicedValueOfReleasedOrders() {
        PaymentRunDepthTest.F f = new PaymentRunDepthTest.F();
        var c = new com.alphaxine.alphavyne.mm.internal.service.PurchaseCommitments(f.e.p.records());
        var before = c.open("1000", java.time.LocalDate.parse("2026-11-26"));
        assertEquals(1, before.size()); assertEquals(30_000L, before.get(0).amountMinor()); assertEquals("OUT", before.get(0).direction()); assertEquals(java.time.LocalDate.parse("2026-11-19"), before.get(0).expected(), "no delivery date: the order date");
        f.invoice("V-1", 10);
        assertEquals(20_000L, c.open("1000", java.time.LocalDate.parse("2026-11-26")).get(0).amountMinor(), "invoiced quantity is a vendor item now, not a commitment");
        f.invoice("V-2", 20);
        assertTrue(c.open("1000", java.time.LocalDate.parse("2026-11-26")).isEmpty(), "fully invoiced: nothing committed");
        assertTrue(c.open("2000", java.time.LocalDate.parse("2026-11-26")).isEmpty(), "another company code");
    }

    // ---- FI-005: CSV only, never post from reconciliation ----------------------------------------------------------------------------------

    @Test void bankReconciliationNeverPostsAndRefusesBankFormatsOtherThanCsv() {
        BankReconciliationTest.F f = new BankReconciliationTest.F();
        String head = f.e.ledgerHead.get();
        Doc mt940 = f.statement("2026-12-20", 0L, 30_000L, ":20:STATEMENT\n:25:123456\n:61:2612191219C300,00NTRFNONREF");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.act(mt940, "import", Map.of())).getMessage().contains("A-28"));
        String text = "2026-12-19,NEFT-1,Remittance " + f.receipt.number() + ",300.00\n2026-12-20,CHG,Bank charge,-5.00\n2026-12-20,INT,Interest credited,2.00\n";
        Doc s = f.act(f.statement("2026-12-20", 1_000_000L, 1_000_000L + 30_000 - 500 + 200, text), "import", Map.of());
        s = f.act(s, "automatch", Map.of());
        s = f.act(s, "park", Map.of("line", 2L, "reason", "Bank charge, accountant books it"));
        s = f.act(s, "park", Map.of("line", 3L, "reason", "Interest, accountant books it"));
        s = f.act(s, "reconcile", Map.of());
        assertEquals("RECONCILED", s.status());
        assertEquals(head, f.e.ledgerHead.get(), "import, matching, parking and reconciling changed no ledger: charges and interest stay parked for the accountant (A-409)");
        assertTrue(f.e.bank.position("1000").containsKey("outstandingBookItems"));
    }

    // ---- CO-005: the FY plan is loaded as the first plan, monthly only ---------------------------------------------------------------------

    @Test void theFiscalYearBudgetLoadsFromCsvAsTheFirstMonthlyPlanAndNonMonthlyOrMultiYearInputIsRefused() {
        ErpEnv e = CoPlanDepthTest.env();
        String csv = "costCentre,costElement,driver,driverQty,rate,fixed,fromMonth,toMonth\nCC-ASM,Salaries,,,,5000000,1,12\nCC-QA,Rent,,,,1000000,1,12\nCC-ADM,Travel,,,,500000,1,12\n";
        Doc plan = e.create("co", "COPLAN", ErpEnv.m("name", "FY 2027 cost-centre budget (UAT)", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR"), e.planning.parseCsv(csv));
        assertEquals("DRAFT", plan.status());
        assertEquals(12 * 5_000_000L + 12 * 1_000_000L + 12 * 500_000L, Data.lng(plan.data(), "total"), "twelve monthly amounts per line");
        assertEquals("APPROVED", e.act("co", "COPLAN", plan.number(), "approve", e.user).status());
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", "COPLAN", ErpEnv.m("name", "Quarterly", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR"),
                e.planning.parseCsv("costCentre,costElement,driver,driverQty,rate,fixed,fromMonth,toMonth\nCC-ASM,Salaries,,,,100,1,13\n")), "months run 1 to 12: no multi-year or non-monthly horizon (A-404)");
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", "COPLAN", ErpEnv.m("name", "Two years", "companyCode", "1000", "year", "2027-28", "planKind", "BUDGET", "currency", "INR"), e.planning.parseCsv(csv)));
        Map<String, Object> fc = e.planning.forecastAsPlan("1000", plan.number(), "2027-02", null, null);
        assertEquals("FORECAST", ((Map<?, ?>) fc.get("header")).get("planKind"));
    }

    // ---- HCM-003: HR approvals through the generic chains, behind a flag ---------------------------------------------------------------------

    @Test void leaveApprovalGoesThroughTheGenericChainOnlyWhenTheFlagIsOnAndRunsImmediatelyWhenNoChainExists() {
        HcmFix f = new HcmFix();
        f.ref("LEAVE_TYPE", "UP", HcmFix.m("name", "Upfront (test)", "annualDays", 12L));
        Doc boss = f.emp("Boss", "CC-1", null, "boss", HcmFix.m());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", HcmFix.m());
        Principal bossU = f.user("boss"), annaU = f.user("anna");
        java.util.function.Function<String, Doc> leave = from -> {
            Doc l = f.doc("LEAVEREQUEST", HcmFix.m("employee", anna.number(), "leaveType", "UP", "fromDate", from, "toDate", from));
            return f.act("LEAVEREQUEST", l, "submit", annaU);
        };
        Doc a = leave.apply("2026-12-21");
        assertEquals("APPROVED", f.act("LEAVEREQUEST", a, "approve", bossU).status(), "flag off (default): the HR approver decides directly");
        ((com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig) f.e.hcmCore.config()).values.put("hcm.approvals.use_chains", Boolean.TRUE);
        Doc b = leave.apply("2026-12-22");
        assertEquals("APPROVED", f.act("LEAVEREQUEST", b, "approve", bossU).status(), "flag on but no chain configured: still runs at once");
        f.e.chain("hcm.LEAVEREQUEST", "hcm.leaverequest.decide");
        Doc c = leave.apply("2026-12-23");
        assertEquals("IN_APPROVAL", f.act("LEAVEREQUEST", c, "approve", bossU).status(), "flag on with a chain: the approval waits in the chain");
        assertEquals("APPROVED", f.e.approve("hcm", "LEAVEREQUEST", c.number()).status());
        ((com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig) f.e.hcmCore.config()).values.put("hcm.approvals.use_chains", Boolean.FALSE);
        Doc d = leave.apply("2026-12-24");
        assertEquals("APPROVED", f.act("LEAVEREQUEST", d, "approve", bossU).status(), "flag off again: chain ignored");
    }

    // ---- HCM-005 (A-600): HR posts manually and records the URL and cost against the requisition --------------------------------------------------

    @Test void aManualJobPostingIsRecordedWithUrlAndCostAndTheOutboundRecordStaysNotTransmitted() {
        HcmFix f = new HcmFix();
        Doc boss = f.emp("Boss", "CC-1", null, "boss", HcmFix.m());
        Doc req = f.doc("REQUISITION", HcmFix.m("title", "Analyst", "companyCode", "1000", "costCentre", "CC-1", "openings", 1L, "hiringManager", boss.number(), "employmentType", "PERMANENT", "publicDescription", "Analyse things (public text)."));
        f.act("REQUISITION", req, "submit", f.e.user);
        f.act("REQUISITION", req, "approve", f.e.approver);
        Doc open = f.act("REQUISITION", f.get("REQUISITION", req.number()), "post", HcmFix.m("jobBoard", true), f.e.user);
        assertTrue(Data.str(open.data(), "externalPublishing").startsWith("NOT_TRANSMITTED"));
        assertThrows(PlatformException.Invalid.class, () -> f.act("REQUISITION", open, "recordposting", HcmFix.m("board", "NAUKRI", "url", "naukri.com/job/1"), f.e.user), "a URL is required");
        Doc one = f.act("REQUISITION", f.get("REQUISITION", req.number()), "recordposting", HcmFix.m("board", "NAUKRI", "url", "https://www.naukri.com/job/1", "cost", 150_000L), f.e.user);
        Doc two = f.act("REQUISITION", one, "recordposting", HcmFix.m("board", "LINKEDIN", "url", "https://www.linkedin.com/jobs/2", "cost", 50_000L), f.e.user);
        assertEquals("OPEN", two.status());
        assertEquals(200_000L, Data.lng(two.data(), "manualPostingCost"));
        assertEquals(2, ((List<?>) two.data().get("manualPostings")).size());
        assertTrue(f.all("OUTBOUND").stream().allMatch(o -> "NOT_TRANSMITTED".equals(Data.str(o.data(), "delivery"))), "the audit-trail record stays NOT_TRANSMITTED");
    }
}
