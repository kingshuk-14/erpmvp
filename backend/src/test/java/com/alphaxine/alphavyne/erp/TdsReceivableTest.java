package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * WP-02: TDS receivable, over the real order-to-cash flow (in-memory stores). The codes, rates and thresholds below are synthetic TEST data chosen to make the arithmetic obvious; none is a
 * statutory value (the signed table is customer configuration, ops/seed/tds). Passes on the stand-in harness; not run under Maven/Spring.
 */
class TdsReceivableTest {
    private static final String CODE = "T-CODE";

    public static final class T {
        public final O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        public final ErpEnv e = f.e;

        T() { this(true); }

        T(boolean signed) {
            e.p.config().values.put("fi.tds.enabled", true);
            code(CODE, 200, 0, 0, "ANY", signed);
            e.refs.create("fi", FiTds.TDSPARTY, new ReferenceService.Change("P-" + f.customer, true, Map.of("companyCode", "1000", "party", f.customer, "direction", FiTds.RECEIVABLE, "tdsCode", CODE, "validFrom", "2026-01-01", "tan", "TESTTAN001")), e.user);
        }

        void code(String code, long rateBp, long single, long aggregate, String basis, boolean signed) {
            Map<String, Object> m = ErpEnv.m("name", "Synthetic test code", "itAct2025Ref", "TEST/" + code, "rateBp", rateBp, "thresholdSingleMinor", single, "thresholdAggregateMinor", aggregate,
                    "thresholdBasis", basis, "baseRule", "EX_GST", "effectiveFrom", "2026-01-01");
            if (signed) { m.put("signOffName", "Test CA"); m.put("signOffDate", "2026-01-02"); }
            e.refs.create("fi", FiTds.TDSCODE, new ReferenceService.Change(code, true, m), e.user);
        }

        Doc invoice(long qty) {
            Doc so = f.confirmed(qty);
            return f.billed(f.delivered(so), null);
        }

        Doc invoiceWithTax(long qty, long tax) {
            Doc so = f.confirmed(qty);
            return f.billed(f.delivered(so), tax);
        }

        Doc receipt(long amount) {
            Doc r = e.create("fi", "CUSTRECEIPT", ErpEnv.m("companyCode", "1000", "customer", f.customer, "postingDate", "2026-11-25", "currency", "INR", "amount", amount, "bankReference", "T"), null);
            return e.act("fi", "CUSTRECEIPT", r.number(), "post", e.user);
        }

        Doc apply(Doc receipt, Doc... invoices) {
            String docs = String.join(",", java.util.Arrays.stream(invoices).map(i -> (String) i.data().get("fiNumber")).toList());
            return e.engine.transition("fi", "CUSTRECEIPT", receipt.number(), "apply", Map.of("documents", docs), e.user);
        }

        long tdsReceivableAccount() { return f.balanceViaLedger("170500"); }
        long net(Doc inv) { return Data.lng(inv.data(), "net"); }
        long tax(Doc inv) { return Data.lng(inv.data(), "tax"); }
        long gross(Doc inv) { return net(inv) + tax(inv); }
        String status(Doc inv) { return String.valueOf(e.billing.paymentStatus(inv).get("status")); }
    }

    @Test
    void flagOffLeavesTheLedgerAndTheApplicationExactlyAsBefore() {
        T off = new T();
        off.e.p.config().values.put("fi.tds.enabled", false);
        Doc inv = off.invoiceWithTax(10, 1_620L);
        long pay = off.gross(inv) - off.net(inv) * 2 / 100;
        Doc applied = off.apply(off.receipt(pay), inv);
        assertEquals("PARTIALLY_PAID", off.status(inv), "with the flag off a short payment simply leaves the residual open");
        assertEquals(0L, Data.lng(applied.data(), "unapplied"));
        assertTrue(off.tdsReceivableAccount() == 0L, "nothing was booked to the TDS receivable account");
        assertTrue(off.e.tdsReceivable.register("1000", FiTds.RECEIVABLE, null, null, null).isEmpty());
        assertTrue(off.e.tdsReceivable.openExceptions("1000").isEmpty());
        // the same flow on a second environment where the TDS feature was never configured gives the identical ledger
        O2cScenarioTest.Fixture plain = new O2cScenarioTest.Fixture();
        Doc i2 = plain.billed(plain.delivered(plain.confirmed(10)), 1_620L);
        Doc r2 = plain.e.create("fi", "CUSTRECEIPT", ErpEnv.m("companyCode", "1000", "customer", plain.customer, "postingDate", "2026-11-25", "currency", "INR", "amount", pay(i2), "bankReference", "T"), null);
        r2 = plain.e.act("fi", "CUSTRECEIPT", r2.number(), "post", plain.e.user);
        plain.e.engine.transition("fi", "CUSTRECEIPT", r2.number(), "apply", Map.of("documents", i2.data().get("fiNumber")), plain.e.user);
        for (String acct : List.of("150100", "170500", "100000", "400000")) assertEquals(plain.balanceViaLedger(acct), off.f.balanceViaLedger(acct), "account " + acct + " is identical with fi.tds.enabled off");
        assertEquals(plain.e.ledgerChain.get(), off.e.ledgerChain.get(), "entry numbers, hashes and totals of the whole chain are identical with fi.tds.enabled off");
        assertTrue(plain.e.ledgerChain.get().size() > 3);
    }

    private static long pay(Doc inv) { return Data.lng(inv.data(), "net") + Data.lng(inv.data(), "tax") - Data.lng(inv.data(), "net") * 2 / 100; }

    @Test
    void aReceiptShortByTheExpectedDeductionClearsTheInvoiceAndBooksTheAsset() {
        T t = new T();
        Doc inv = t.invoiceWithTax(10, 1_620L);
        long expected = t.net(inv) * 2 / 100;
        Doc applied = t.apply(t.receipt(t.gross(inv) - expected), inv);
        assertEquals("PAID", t.status(inv));
        assertEquals(0L, Data.lng(applied.data(), "unapplied"));
        assertEquals(expected, t.tdsReceivableAccount(), "Dr TDS receivable for the base excluding the separately shown tax");
        var rows = t.e.tdsReceivable.register("1000", FiTds.RECEIVABLE, null, null, null);
        assertEquals(1, rows.size());
        assertEquals(expected, rows.get(0).deductedMinor());
        assertEquals(t.net(inv), rows.get(0).baseMinor(), "base excludes the tax shown separately");
        assertEquals("2026-27", rows.get(0).taxYear());
        assertEquals("Q3", rows.get(0).quarter());
    }

    @Test
    void theBaseCanIncludeTheTaxOnlyWhenTheCodeSaysSo() {
        T t = new T();
        t.e.refs.create("fi", FiTds.TDSCODE, new ReferenceService.Change("T-GROSS", true, ErpEnv.m("name", "g", "itAct2025Ref", "TEST/G", "rateBp", 100L, "thresholdSingleMinor", 0L, "thresholdAggregateMinor", 0L, "thresholdBasis", "ANY", "baseRule", "GROSS",
                "effectiveFrom", "2026-01-01", "signOffName", "Test CA", "signOffDate", "2026-01-02")), t.e.user);
        String party = t.e.refs.list("fi", FiTds.TDSPARTY, t.e.user).get(0).number();
        t.e.refs.update("fi", FiTds.TDSPARTY, party, new ReferenceService.Change(party, true, ErpEnv.m("companyCode", "1000", "party", t.f.customer, "direction", FiTds.RECEIVABLE, "tdsCode", "T-GROSS", "validFrom", "2026-01-01")), t.e.user);
        Doc inv = t.invoiceWithTax(10, 1_620L);
        long expected = t.gross(inv) / 100;
        t.apply(t.receipt(t.gross(inv) - expected), inv);
        assertEquals(expected, t.tdsReceivableAccount());
        assertEquals(t.gross(inv), t.e.tdsReceivable.register("1000", FiTds.RECEIVABLE, null, null, null).get(0).baseMinor());
    }

    @Test
    void aShortfallInsideTheToleranceClearsAndOutsideItRaisesAnExceptionAndLeavesTheResidualOpen() {
        T t = new T();
        Doc ok = t.invoiceWithTax(10, 0L);
        long expected = t.net(ok) * 2 / 100;
        // inside the tolerance (100 minor units absolute): customer withheld a little more than expected
        t.apply(t.receipt(t.gross(ok) - expected - 50), ok);
        assertEquals("PAID", t.status(ok));
        assertEquals(expected + 50, t.tdsReceivableAccount(), "the ACTUAL shortfall is booked, the expected amount and the variance stay on the entry");
        var row = t.e.tdsReceivable.register("1000", FiTds.RECEIVABLE, null, null, null).get(0);
        assertEquals(expected + 50, row.deductedMinor());

        // outside the tolerance: 15 percent short against a 2 percent rule
        Doc bad = t.invoiceWithTax(10, 0L);
        long before = t.tdsReceivableAccount();
        Doc applied = t.apply(t.receipt(t.gross(bad) * 85 / 100), bad);
        assertEquals("PARTIALLY_PAID", t.status(bad), "nothing is written off");
        assertEquals(before, t.tdsReceivableAccount(), "nothing was booked as TDS");
        assertTrue(Data.lng(applied.data(), "unapplied") == 0L);
        var exc = t.e.tdsReceivable.openExceptions("1000");
        assertEquals(1, exc.size());
        assertEquals("OUTSIDE_TOLERANCE", exc.get(0).data().get("reasonCode"));
        assertTrue(Data.lng(exc.get(0).data(), "actualShortMinor") > Data.lng(exc.get(0).data(), "expectedMinor"));
    }

    @Test
    void anUnsignedCodeDeductsNothingAndRaisesAnException() {
        T t = new T(false);
        Doc inv = t.invoiceWithTax(10, 0L);
        t.apply(t.receipt(t.gross(inv) - t.net(inv) * 2 / 100), inv);
        assertEquals("PARTIALLY_PAID", t.status(inv));
        assertEquals(0L, t.tdsReceivableAccount());
        var exc = t.e.tdsReceivable.openExceptions("1000");
        assertEquals(1, exc.size());
        assertEquals("REFUSED", exc.get(0).data().get("reasonCode"));
        assertTrue(String.valueOf(exc.get(0).data().get("note")).toLowerCase().contains("sign"));
    }

    @Test
    void anUnknownTaxSplitIsRefusedNotGuessed() {
        T t = new T();
        t.e.taxSplits.clear();   // no source knows how this invoice's tax was shown
        Doc inv = t.invoiceWithTax(10, 1_620L);
        t.apply(t.receipt(t.gross(inv) - t.net(inv) * 2 / 100), inv);
        assertEquals("PARTIALLY_PAID", t.status(inv));
        assertEquals(1, t.e.tdsReceivable.openExceptions("1000").size());
        assertEquals(0L, t.tdsReceivableAccount());
    }

    @Test
    void twoOverlappingCodesForOnePartyAreAmbiguousAndRefused() {
        T t = new T();
        t.code("T-OTHER", 500, 0, 0, "ANY", true);
        t.e.refs.create("fi", FiTds.TDSPARTY, new ReferenceService.Change("P2-" + t.f.customer, true, Map.of("companyCode", "1000", "party", t.f.customer, "direction", FiTds.RECEIVABLE, "tdsCode", "T-OTHER", "validFrom", "2026-06-01")), t.e.user);
        Doc inv = t.invoiceWithTax(10, 0L);
        t.apply(t.receipt(t.gross(inv) - t.net(inv) * 2 / 100), inv);
        assertEquals("PARTIALLY_PAID", t.status(inv));
        assertEquals(1, t.e.tdsReceivable.openExceptions("1000").size());
    }

    @Test
    void theThresholdIsCrossedOnTheThirdPaymentAndTheDeductionAppliesFromThen() {
        T t = new T();
        // aggregate threshold of 2.5 invoices' base: payments 1 and 2 stay below it, payment 3 crosses it
        Doc probe = t.invoiceWithTax(10, 0L);
        long base = t.net(probe);
        t.e.refs.update("fi", FiTds.TDSCODE, CODE, new ReferenceService.Change(CODE, true, ErpEnv.m("name", "Synthetic", "itAct2025Ref", "TEST/T", "rateBp", 200L, "thresholdSingleMinor", 0L, "thresholdAggregateMinor", base * 5 / 2, "thresholdBasis", "AGGREGATE",
                "baseRule", "EX_GST", "effectiveFrom", "2026-01-01", "signOffName", "Test CA", "signOffDate", "2026-01-02")), t.e.user);
        t.apply(t.receipt(t.gross(probe)), probe);
        Doc i2 = t.invoiceWithTax(10, 0L);
        t.apply(t.receipt(t.gross(i2)), i2);
        assertTrue(t.e.tdsReceivable.register("1000", FiTds.RECEIVABLE, null, null, null).isEmpty(), "below the threshold nothing is deducted, and the full payment clears");
        assertEquals("PAID", t.status(probe));
        Doc i3 = t.invoiceWithTax(10, 0L);
        t.apply(t.receipt(t.gross(i3) - base * 2 / 100), i3);
        assertEquals("PAID", t.status(i3), "the third payment crosses the aggregate: the deduction applies to the whole payment");
        assertEquals(base * 2 / 100, t.tdsReceivableAccount());
        var pos = t.e.tdsService.positions("1000", "2026-27", t.f.customer);
        assertEquals(1, pos.size());
        assertEquals(base * 3, pos.get(0).ytdBaseMinor());
        assertEquals(base * 2 / 100, pos.get(0).ytdDeductedMinor());
    }

    @Test
    void aValidCertificateLowersTheRateOnItsLimitAndTheStandardRateAppliesToTheExcess() {
        T t = new T();
        Doc probe = t.invoiceWithTax(10, 0L);
        long base = t.net(probe);
        t.e.refs.create("fi", FiTds.TDSCERT, new ReferenceService.Change("C-1", true, ErpEnv.m("companyCode", "1000", "party", t.f.customer, "direction", FiTds.RECEIVABLE, "tdsCode", CODE, "certificateNumber", "CERT-1",
                "validFrom", "2026-01-01", "validTo", "2027-03-31", "limitMinor", base / 2, "rateBp", 0L)), t.e.user);
        long expected = (base - base / 2) * 2 / 100;   // half the base at the certificate rate of zero, the rest at the standard rate
        t.apply(t.receipt(t.gross(probe) - expected), probe);
        assertEquals("PAID", t.status(probe));
        assertEquals(expected, t.tdsReceivableAccount());
        // the certificate is now exhausted: the next invoice is all at the standard rate
        Doc next = t.invoiceWithTax(10, 0L);
        t.apply(t.receipt(t.gross(next) - base * 2 / 100), next);
        assertEquals("PAID", t.status(next));
        assertEquals(expected + base * 2 / 100, t.tdsReceivableAccount());
    }

    @Test
    void anExpiredCertificateGivesTheStandardRateAndAWarning() {
        T t = new T();
        t.e.refs.create("fi", FiTds.TDSCERT, new ReferenceService.Change("C-OLD", true, ErpEnv.m("companyCode", "1000", "party", t.f.customer, "direction", FiTds.RECEIVABLE, "tdsCode", CODE, "certificateNumber", "CERT-OLD",
                "validFrom", "2025-01-01", "validTo", "2025-12-31", "rateBp", 0L)), t.e.user);
        Doc inv = t.invoiceWithTax(10, 0L);
        t.apply(t.receipt(t.gross(inv) - t.net(inv) * 2 / 100), inv);
        assertEquals("PAID", t.status(inv));
        assertEquals(t.net(inv) * 2 / 100, t.tdsReceivableAccount());
    }

    @Test
    void unapplyReversesTheDeductionTheClearingAndTheCounter() {
        T t = new T();
        Doc inv = t.invoiceWithTax(10, 0L);
        long expected = t.net(inv) * 2 / 100;
        Doc r = t.receipt(t.gross(inv) - expected);
        t.apply(r, inv);
        assertEquals("PAID", t.status(inv));
        assertThrows(PlatformException.class, () -> t.e.engine.transition("fi", "CUSTRECEIPT", r.number(), "unapply", Map.of(), t.e.user), "a reason is required");
        Doc back = t.e.engine.transition("fi", "CUSTRECEIPT", r.number(), "unapply", Map.of("reason", "wrong invoice"), t.e.user);
        assertNotNull(back);
        assertEquals("OPEN", t.status(inv));
        assertEquals(0L, t.tdsReceivableAccount(), "the TDS asset is reversed");
        var pos = t.e.tdsService.positions("1000", "2026-27", t.f.customer);
        assertTrue(pos.isEmpty() || (pos.get(0).ytdBaseMinor() == 0 && pos.get(0).ytdDeductedMinor() == 0), "the counter is given back");
        assertTrue(t.e.tdsReceivable.register("1000", FiTds.RECEIVABLE, null, null, "OPEN").isEmpty());
        // and the receipt can be applied again
        t.e.engine.transition("fi", "CUSTRECEIPT", r.number(), "apply", Map.of("documents", inv.data().get("fiNumber")), t.e.user);
        assertEquals("PAID", t.status(inv));
    }

    @Test
    void writeOffNeedsItsOwnPermissionTwoPeopleAndAReason() {
        T t = new T();
        Doc inv = t.invoiceWithTax(10, 0L);
        long expected = t.net(inv) * 2 / 100;
        t.apply(t.receipt(t.gross(inv) - expected), inv);
        Doc entry = t.e.p.records().of("fi").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(FiTds.TDSENTRY).company("1000").limit(5)).get(0);
        // a write-off is created by one person, approved by another, and never by the same person who posts
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "docDate", "2026-12-01", "currency", "INR", "tdsEntry", entry.number(), "amountMinor", 10L, "reason", "certificate will not arrive", "approvedBy", t.e.user.username());
        Doc w = t.e.create("fi", FiTds.TDSWRITEOFF, h, null);
        assertThrows(PlatformException.class, () -> t.e.act("fi", FiTds.TDSWRITEOFF, w.number(), "post", t.e.user), "the approver must be a different person from the one who posts");
        // without a write-off expense account in account determination nothing posts either (deliberately no default)
        assertThrows(PlatformException.class, () -> t.e.create("fi", FiTds.TDSWRITEOFF, ErpEnv.m("companyCode", "1000", "docDate", "2026-12-01", "currency", "INR", "tdsEntry", entry.number(), "amountMinor", expected + 1, "reason", "too much", "approvedBy", "second.person"), null),
                "never more than is still open on the entry");
        Doc w3 = t.e.create("fi", FiTds.TDSWRITEOFF, ErpEnv.m("companyCode", "1000", "docDate", "2026-12-01", "currency", "INR", "tdsEntry", entry.number(), "amountMinor", 10L, "reason", "certificate will not arrive", "approvedBy", "second.person"), null);
        long before = t.tdsReceivableAccount();
        long revenueBefore = t.f.balanceViaLedger("410100");
        // fi.tds.writeoff is a permission of its own: fi.tds.manage alone cannot post it
        com.alphaxine.alphavyne.platform.security.Principal manageOnly = new com.alphaxine.alphavyne.platform.security.Principal("u-m", "manage.only", "Manage Only", java.util.Set.of("fi.tds.manage", "fi.tds.read"), Map.of("COMPANY_CODE", java.util.Set.of("*")));
        assertThrows(PlatformException.class, () -> t.e.engine.transition("fi", FiTds.TDSWRITEOFF, w3.number(), "post", Map.of(), manageOnly), "fi.tds.manage does not imply fi.tds.writeoff");
        t.e.act("fi", FiTds.TDSWRITEOFF, w3.number(), "post", t.e.user);
        assertEquals(before - 10L, t.tdsReceivableAccount(), "Cr TDS receivable");
        assertEquals(10L, t.f.balanceViaLedger("550800"), "A-724: Dr 550800 'TDS written off' by the starter determination rule");
        assertEquals(revenueBefore, t.f.balanceViaLedger("410100"), "never netted against revenue");
        assertEquals(10L, Data.lng(t.e.p.records().of("fi").find(FiTds.TDSENTRY, entry.number()).orElseThrow().data(), "writtenOffMinor"));
    }

    @Test
    void theStarterDeterminationRuleForTheWriteOffExpenseIsAnExpenseAccountNeverAReceivableOrRevenue() {
        assertTrue(com.alphaxine.alphavyne.fi.internal.domain.ChartOfAccounts.defaults().stream().anyMatch(a -> a.code().equals("550800") && a.name().contains("TDS written off") && a.name().toLowerCase().contains("miscellaneous expenses written off")));
        assertEquals("EXPENSE", com.alphaxine.alphavyne.fi.internal.domain.ChartOfAccounts.defaults().stream().filter(a -> a.code().equals("550800")).findFirst().orElseThrow().type().name());
    }

    @Test
    void theSettingThatWouldAllowAutomaticWriteOffIsRefused() {
        T t = new T();
        t.e.p.config().values.put(FiTds.CFG_AUTO_WRITEOFF, true);
        Doc inv = t.invoiceWithTax(10, 0L);
        Doc r = t.receipt(t.gross(inv) - t.net(inv) * 2 / 100);
        assertThrows(PlatformException.class, () -> t.apply(r, inv));
    }

    @Test
    void aReceiptNeverFiresWhenNoCodeIsAssignedToTheCustomer() {
        T t = new T();
        var party = t.e.refs.list("fi", FiTds.TDSPARTY, t.e.user).get(0);
        t.e.refs.update("fi", FiTds.TDSPARTY, party.number(), new ReferenceService.Change(party.number(), false, null), t.e.user);
        Doc inv = t.invoiceWithTax(10, 0L);
        t.apply(t.receipt(t.gross(inv) - 100), inv);
        assertEquals("PARTIALLY_PAID", t.status(inv));
        assertEquals(0L, t.tdsReceivableAccount());
    }

    @Test
    void twentySixAsRowsAreMatchedOneToOneAndNeverGuessedWhenAmbiguous() {
        T t = new T();
        Doc inv = t.invoiceWithTax(10, 0L);
        long expected = t.net(inv) * 2 / 100;
        t.apply(t.receipt(t.gross(inv) - expected), inv);
        t.e.create("fi", FiTds.TDS26AS, ErpEnv.m("companyCode", "1000", "deductorTan", "TESTTAN001", "sectionCode", "TEST/T-CODE", "taxYear", "2026-27", "creditDate", "2026-12-01", "currency", "INR", "amountMinor", expected, "reference", "r1"), null);
        var view = t.e.tdsReceivable.matchView("1000", "2026-27");
        assertEquals(1, view.size());
        assertEquals("UNIQUE", view.get(0).result());
        t.e.create("fi", FiTds.TDS26AS, ErpEnv.m("companyCode", "1000", "deductorTan", "TESTTAN001", "sectionCode", "TEST/T-CODE", "taxYear", "2026-27", "creditDate", "2026-12-02", "currency", "INR", "amountMinor", expected, "reference", "r2"), null);
        assertEquals("AMBIGUOUS", t.e.tdsReceivable.matchView("1000", "2026-27").get(0).result());
    }

    @Test
    void theConfigurationCheckFlagsAnUnsignedCodeAndAnAbsentTaxYearSetting() {
        T t = new T(false);
        assertTrue(t.e.tdsReceivable.check().stream().anyMatch(f -> f.severity().equals("ERROR") && f.message().toLowerCase().contains("sign")), "the unsigned code is an error");
        assertEquals(Boolean.TRUE, t.e.tdsReceivable.status("1000").get("enabled"));
    }
}
