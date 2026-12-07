package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-003: AP / AR sub-ledger skeleton (open items, clearing, reconciliation) and the basic FX revaluation. */
class SubledgerRevaluationTest {
    private static final String C = "1000";
    private final FiEnv env = new FiEnv().company(C, "INR", null, 2026);
    private final String cust = env.partner("CUSTOMER");
    private final String vendor = env.partner("VENDOR");

    private PostingResult bill(String id, String ccy, String date, long amount) {
        return env.posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, C, LocalDate.parse(date), ccy, "sd", "SD_BILLING", id, cust, null, null,
                Map.of(), List.of(new PostingRequest.Item("GROSS", amount), new PostingRequest.Item("NET", amount)), List.of(), "sd"));
    }

    private PostingResult receipt(String id, String ccy, String date, long amount) {
        return env.posting.post(new PostingRequest(BusinessEvents.CUSTOMER_RECEIPT, C, LocalDate.parse(date), ccy, "sd", "SD_RECEIPT", id, cust, null, null,
                Map.of(), List.of(new PostingRequest.Item("AMOUNT", amount)), List.of(), "sd"));
    }

    private PostingResult invoiceIn(String id, String ccy, String date, long amount) {
        return env.posting.post(new PostingRequest(BusinessEvents.INVOICE_RECEIPT, C, LocalDate.parse(date), ccy, "mm", "MM_INV", id, vendor, null, null,
                Map.of(), List.of(new PostingRequest.Item("NET", amount), new PostingRequest.Item("GROSS", amount)), List.of(), "mm"));
    }

    private long itemId(List<OpenItem> items, String entry) { return items.stream().filter(i -> i.entryNumber().equals(entry)).findFirst().orElseThrow().id(); }

    @Test void postingsToReceivablesCreateSignedOpenItemsPerPartner() {
        PostingResult b = bill("B1", "INR", "2026-06-01", 1_000_00);
        PostingResult r = receipt("R1", "INR", "2026-06-10", 400_00);
        List<OpenItem> items = env.subledger.openItems(C, "AR", cust, true);
        assertEquals(2, items.size());
        assertEquals(1_000_00, items.stream().filter(i -> i.entryNumber().equals(b.documentNumber())).findFirst().orElseThrow().residualLocal());
        assertEquals(-400_00, items.stream().filter(i -> i.entryNumber().equals(r.documentNumber())).findFirst().orElseThrow().residualLocal());
        assertEquals(0, env.subledger.openItems(C, "AR", vendor, true).size());
        assertEquals(0, env.subledger.openItems(C, "AP", null, true).size());
    }

    @Test void payablesAreCreditPositive() {
        PostingResult i = invoiceIn("I1", "INR", "2026-06-01", 500_00);
        List<OpenItem> items = env.subledger.openItems(C, "AP", vendor, true);
        assertEquals(1, items.size());
        assertEquals(500_00, items.get(0).residualLocal());
        assertEquals(i.documentNumber(), items.get(0).entryNumber());
    }

    @Test void clearingAnInvoiceAgainstItsPaymentClosesBothAndLinksTheDocuments() {
        PostingResult b = bill("B1", "INR", "2026-06-01", 1_000_00);
        PostingResult r = receipt("R1", "INR", "2026-06-10", 1_000_00);
        List<OpenItem> items = env.subledger.openItems(C, "AR", cust, true);
        env.subledger.clear(C, List.of(itemId(items, b.documentNumber()), itemId(items, r.documentNumber())), "bank statement 12", "fin");
        assertEquals(0, env.subledger.openItems(C, "AR", cust, true).size());
        assertEquals(2, env.subledger.openItems(C, "AR", cust, false).size());
        assertTrue(env.subledger.openItems(C, "AR", cust, false).stream().allMatch(i -> i.status().equals("CLEARED") && i.clearingId() != null));
        assertTrue(env.links.flow(new DocumentRef("FI_DOC", C + ":" + b.documentNumber()), 20).stream().anyMatch(l -> l.kind().name().equals("CLEARING")));
        assertTrue(env.subledger.reconciliation(C).stream().allMatch(x -> x.difference() == 0));
    }

    @Test void partialPaymentLeavesTheResidualOnTheLargerItem() {
        PostingResult b = bill("B1", "INR", "2026-06-01", 1_000_00);
        PostingResult r = receipt("R1", "INR", "2026-06-10", 300_00);
        List<OpenItem> items = env.subledger.openItems(C, "AR", cust, true);
        env.subledger.clear(C, List.of(itemId(items, b.documentNumber()), itemId(items, r.documentNumber())), "part payment", "fin");
        List<OpenItem> open = env.subledger.openItems(C, "AR", cust, true);
        assertEquals(1, open.size());
        assertEquals(700_00, open.get(0).residualLocal());
        assertEquals(b.documentNumber(), open.get(0).entryNumber());
        assertEquals(1_000_00, open.get(0).amountLocal(), "the original amount is kept; only the residual moves");
        assertTrue(env.subledger.reconciliation(C).stream().allMatch(x -> x.difference() == 0));
    }

    @Test void clearingRulesRefuseBadSelections() {
        PostingResult b1 = bill("B1", "INR", "2026-06-01", 100_00);
        PostingResult b2 = bill("B2", "INR", "2026-06-02", 100_00);
        List<OpenItem> items = env.subledger.openItems(C, "AR", cust, true);
        long i1 = itemId(items, b1.documentNumber()), i2 = itemId(items, b2.documentNumber());
        assertTrue(assertThrows(LedgerException.class, () -> env.subledger.clear(C, List.of(i1), "x", "u")).getMessage().contains("at least two"));
        assertTrue(assertThrows(LedgerException.class, () -> env.subledger.clear(C, List.of(i1, i1), "x", "u")).getMessage().contains("twice"));
        assertTrue(assertThrows(LedgerException.class, () -> env.subledger.clear(C, List.of(i1, i2), "x", "u")).getMessage().contains("same sign"));
        assertTrue(assertThrows(LedgerException.class, () -> env.subledger.clear(C, List.of(i1, 9999L), "x", "u")).getMessage().contains("do not exist"));
        // another partner's payment
        String other = env.partner("CUSTOMER");
        env.posting.post(new PostingRequest(BusinessEvents.CUSTOMER_RECEIPT, C, LocalDate.parse("2026-06-10"), "INR", "sd", "SD_RECEIPT", "R9", other, null, null,
                Map.of(), List.of(new PostingRequest.Item("AMOUNT", 100_00)), List.of(), "sd"));
        long foreign = env.subledger.openItems(C, "AR", other, true).get(0).id();
        assertTrue(assertThrows(LedgerException.class, () -> env.subledger.clear(C, List.of(i1, foreign), "x", "u")).getMessage().contains("different business partners"));
        // already cleared
        PostingResult r = receipt("R1", "INR", "2026-06-10", 100_00);
        long ri = itemId(env.subledger.openItems(C, "AR", cust, true), r.documentNumber());
        env.subledger.clear(C, List.of(i1, ri), "ok", "u");
        assertTrue(assertThrows(LedgerException.class, () -> env.subledger.clear(C, List.of(i1, i2), "x", "u")).getMessage().contains("already cleared"));
    }

    @Test void manualJournalsCannotTouchReconciliationAccountsButSystemPostingsCan() {
        LedgerException ex = assertThrows(LedgerException.class, () -> env.ledger.post(new Draft(C, LocalDate.parse("2026-06-01"), EntryType.STANDARD, EntryScope.ALL, "x", "",
                List.of(new Draft.DraftLine("150100", 10L, null, ""), new Draft.DraftLine("310100", null, 10L, "")), null), "u"));
        assertTrue(ex.getMessage().toLowerCase().contains("reconciliation"), ex.getMessage());
        // the trusted path needs a partner on the line
        LedgerException noPartner = assertThrows(LedgerException.class, () -> env.ledger.postFromModule(new Draft(C, LocalDate.parse("2026-06-01"), EntryType.STANDARD, EntryScope.ALL, "x", "",
                List.of(new Draft.DraftLine("150100", 10L, null, ""), new Draft.DraftLine("310100", null, 10L, "")), null), "u"));
        assertTrue(noPartner.getMessage().toLowerCase().contains("partner"), noPartner.getMessage());
        // a partner without the customer role is refused on an AR account
        assertThrows(LedgerException.class, () -> env.ledger.postFromModule(new Draft(C, LocalDate.parse("2026-06-01"), EntryType.STANDARD, EntryScope.ALL, "x", "",
                List.of(new Draft.DraftLine("150100", 10L, null, "", null, null, vendor), new Draft.DraftLine("310100", null, 10L, "")), null), "u"));
        assertEquals(0, env.store.entries(C).size());
    }

    @Test void reversalClearsTheOriginalAndItsOffsettingItemAndIsBlockedOnceCleared() {
        PostingResult b = bill("B1", "INR", "2026-06-01", 100_00);
        PostingResult rev = env.posting.reverse(new ReversalRequest(C, b.documentNumber(), null, "wrong customer", "sd", "u"));
        assertEquals(0, env.subledger.openItems(C, "AR", cust, true).size());
        assertEquals(2, env.subledger.openItems(C, "AR", cust, false).size());
        assertTrue(rev.documentNumber().startsWith("RV/"));
        assertTrue(env.subledger.reconciliation(C).stream().allMatch(x -> x.difference() == 0));
        // a cleared invoice cannot be reversed
        PostingResult b2 = bill("B2", "INR", "2026-06-01", 100_00);
        PostingResult r2 = receipt("R2", "INR", "2026-06-02", 100_00);
        List<OpenItem> items = env.subledger.openItems(C, "AR", cust, true);
        env.subledger.clear(C, List.of(itemId(items, b2.documentNumber()), itemId(items, r2.documentNumber())), "x", "u");
        assertTrue(assertThrows(LedgerException.class, () -> env.posting.reverse(new ReversalRequest(C, b2.documentNumber(), null, "x", "sd", "u"))).getMessage().contains("already cleared"));
    }

    @Test void reconciliationShowsTheGeneralLedgerAgainstTheOpenItems() {
        bill("B1", "INR", "2026-06-01", 100_00);
        invoiceIn("I1", "INR", "2026-06-01", 70_00);
        List<SubledgerService.ReconRow> rows = env.subledger.reconciliation(C);
        SubledgerService.ReconRow ar = rows.stream().filter(r -> r.account().equals("150100")).findFirst().orElseThrow();
        SubledgerService.ReconRow ap = rows.stream().filter(r -> r.account().equals("220100")).findFirst().orElseThrow();
        assertEquals(100_00, ar.glBalance());
        assertEquals(100_00, ar.subledgerBalance());
        assertEquals(-70_00, ap.glBalance());           // GL net is debit minus credit
        assertEquals(-70_00, ap.subledgerBalance());
        assertTrue(rows.stream().allMatch(r -> r.difference() == 0));
    }

    @Test void foreignCurrencyItemsClearAtTheSameRateWithoutAnExchangeDifference() {
        env.rate("USD", "INR", "2026-04-01", "80");
        PostingResult b = bill("B1", "USD", "2026-06-01", 100_00);
        PostingResult p1 = receipt("R1", "USD", "2026-06-05", 40_00);
        PostingResult p2 = receipt("R2", "USD", "2026-06-06", 60_00);
        List<OpenItem> all = env.subledger.openItems(C, "AR", cust, true);
        env.subledger.clear(C, List.of(itemId(all, b.documentNumber()), itemId(all, p1.documentNumber()), itemId(all, p2.documentNumber())), "full", "u");
        assertEquals(0, env.subledger.openItems(C, "AR", cust, true).size());
        assertEquals(0, balanceCredit("420500") + balanceCredit("550900"), "same rate: no exchange difference posted");
    }

    @Test void foreignPartialClearingKeepsTheCarriersRateAndReconciles() {
        env.rate("USD", "INR", "2026-04-01", "80");
        PostingResult b = bill("B1", "USD", "2026-06-01", 100_00);       // 8,000.00 INR
        PostingResult p1 = receipt("R1", "USD", "2026-06-05", 40_00);    // 3,200.00 INR at the same rate
        List<OpenItem> items = env.subledger.openItems(C, "AR", cust, true);
        env.subledger.clear(C, List.of(itemId(items, b.documentNumber()), itemId(items, p1.documentNumber())), "part", "u");
        OpenItem left = env.subledger.openItems(C, "AR", cust, true).get(0);
        assertEquals(60_00, left.residualTxn());
        assertEquals(4_800_00, left.residualLocal(), "residual keeps the invoice rate 80");
        assertTrue(env.subledger.reconciliation(C).stream().allMatch(r -> r.difference() == 0));
    }

    @Test void realisedGainOnAReceivableIsPostedAndTheSubledgerStillAgreesWithTheLedger() {
        env.rate("USD", "INR", "2026-04-01", "80");
        env.rate("USD", "INR", "2026-06-20", "90");
        PostingResult b = bill("B3", "USD", "2026-06-01", 100_00);       // 8,000.00 INR
        PostingResult p = receipt("R3", "USD", "2026-06-21", 100_00);    // 9,000.00 INR collected
        List<OpenItem> again = env.subledger.openItems(C, "AR", cust, true);
        env.subledger.clear(C, List.of(itemId(again, b.documentNumber()), itemId(again, p.documentNumber())), "x", "u");
        assertEquals(0, env.subledger.openItems(C, "AR", cust, true).size());
        assertEquals(1_000_00, balanceCredit("420500"), "realised gain 1,000.00 INR (Cr 420500)");
        assertTrue(env.subledger.reconciliation(C).stream().allMatch(r -> r.difference() == 0), "sub-ledger = GL after the balancing posting");
        assertEquals(0, balanceCredit("150100"), "the receivable account nets to zero");
    }

    @Test void realisedLossOnAPayableAndPartialForeignClearingWithADifference() {
        env.rate("USD", "INR", "2026-04-01", "80");
        env.rate("USD", "INR", "2026-06-20", "90");
        PostingResult inv = invoiceIn("V1", "USD", "2026-06-01", 100_00);   // owed 8,000.00 INR
        // pay 100.00 USD when the rate is 90: we pay 9,000.00 INR, a loss of 1,000.00
        PostingResult pay = env.posting.post(new PostingRequest(BusinessEvents.VENDOR_PAYMENT, C, LocalDate.parse("2026-06-21"), "USD", "fi", "FI_PAY", "P1", vendor, null, null,
                Map.of(), List.of(new PostingRequest.Item("AMOUNT", 100_00)), List.of(), "fi"));
        List<OpenItem> items = env.subledger.openItems(C, "AP", vendor, true);
        env.subledger.clear(C, List.of(itemId(items, inv.documentNumber()), itemId(items, pay.documentNumber())), "x", "u");
        assertEquals(1_000_00, balanceDebit("550900"), "realised loss 1,000.00 INR (Dr 550900)");
        assertEquals(0, env.subledger.openItems(C, "AP", vendor, true).size());
        assertTrue(env.subledger.reconciliation(C).stream().allMatch(r -> r.difference() == 0));
        // a partial payment of 40.00 USD at 90 against a new 100.00 USD invoice booked at 80
        PostingResult inv2 = invoiceIn("V2", "USD", "2026-06-01", 100_00);
        PostingResult pay2 = env.posting.post(new PostingRequest(BusinessEvents.VENDOR_PAYMENT, C, LocalDate.parse("2026-06-22"), "USD", "fi", "FI_PAY", "P2", vendor, null, null,
                Map.of(), List.of(new PostingRequest.Item("AMOUNT", 40_00)), List.of(), "fi"));
        List<OpenItem> i2 = env.subledger.openItems(C, "AP", vendor, true);
        env.subledger.clear(C, List.of(itemId(i2, inv2.documentNumber()), itemId(i2, pay2.documentNumber())), "part", "u");
        OpenItem left = env.subledger.openItems(C, "AP", vendor, true).get(0);
        assertEquals(60_00, left.residualTxn());
        assertEquals(4_800_00, left.residualLocal());
        assertEquals(1_000_00 + 400_00, balanceDebit("550900"), "40.00 USD cleared: 3,200 booked vs 3,600 paid = 400.00 more loss");
        assertTrue(env.subledger.reconciliation(C).stream().allMatch(r -> r.difference() == 0));
    }

    private long balanceCredit(String account) {
        return env.reports.trialBalance(C, com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream()
                .filter(r -> r.code().equals(account)).mapToLong(r -> r.credit() - r.debit()).sum();
    }

    private long balanceDebit(String account) { return -balanceCredit(account); }

    // ---- revaluation ----------------------------------------------------------------------------------------------

    @Test void revaluationBooksTheUnrealisedGainOnForeignReceivablesAndReversesItTheNextDay() {
        env.rate("USD", "INR", "2026-04-01", "80");
        bill("B1", "USD", "2026-06-01", 100_00);          // 8,000.00 INR
        env.rate("USD", "INR", "2026-06-30", "85");
        var pre = env.revaluation.preview(C, LocalDate.parse("2026-06-30"));
        assertEquals(500_00, pre.arDifference());
        assertEquals(1, pre.rows().size());
        var res = env.revaluation.run(C, LocalDate.parse("2026-06-30"), "fin");
        assertNotNullStr(res.entryNumber());
        assertNotNullStr(res.reversalNumber());
        var e = env.store.findEntry(C, res.entryNumber()).orElseThrow();
        assertEquals("170600", e.lines().get(0).account());      // AR revaluation adjustment (not a reconciliation account)
        assertEquals(500_00, e.lines().get(0).debit());
        assertEquals("420300", e.lines().get(1).account());      // unrealised gain
        assertEquals(500_00, e.lines().get(1).credit());
        // reversed: net effect on the gain account is zero after the next day
        long net = env.reports.trialBalance(C, com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream()
                .filter(r -> r.code().equals("420300")).mapToLong(r -> r.credit() - r.debit()).sum();
        assertEquals(0, net);
        // the sub-ledger is untouched, so reconciliation still agrees
        assertTrue(env.subledger.reconciliation(C).stream().allMatch(r -> r.difference() == 0));
        assertTrue(env.ledger.verifyChain(C).ok());
        // one run per key date
        assertThrows(PlatformException.Conflict.class, () -> env.revaluation.run(C, LocalDate.parse("2026-06-30"), "fin"));
    }

    @Test void revaluationHandlesLossesOnPayablesAndSkipsLocalCurrencyItems() {
        env.rate("USD", "INR", "2026-04-01", "80");
        invoiceIn("I1", "USD", "2026-06-01", 100_00);     // owe 8,000.00
        invoiceIn("I2", "INR", "2026-06-01", 999_00);     // local: not revalued
        env.rate("USD", "INR", "2026-06-30", "82");
        var pre = env.revaluation.preview(C, LocalDate.parse("2026-06-30"));
        assertEquals(1, pre.rows().size());
        assertEquals(200_00, pre.apDifference());
        var res = env.revaluation.run(C, LocalDate.parse("2026-06-30"), "fin");
        var e = env.store.findEntry(C, res.entryNumber()).orElseThrow();
        assertEquals("550600", e.lines().get(0).account());      // unrealised loss debited
        assertEquals("230700", e.lines().get(1).account());      // AP adjustment credited
    }

    @Test void nothingToRevalueIsReportedAndRevaluationNeedsRatesAndADate() {
        assertTrue(assertThrows(LedgerException.class, () -> env.revaluation.run(C, LocalDate.parse("2026-06-30"), "fin")).getMessage().contains("Nothing to revalue"));
        env.rate("USD", "INR", "2026-04-01", "80");
        bill("B1", "USD", "2026-06-01", 100_00);
        assertTrue(assertThrows(LedgerException.class, () -> env.revaluation.preview(C, null)).getMessage().contains("Key date"));
        assertTrue(assertThrows(LedgerException.class, () -> env.revaluation.run(C, LocalDate.parse("2026-06-30"), "fin")).getMessage().contains("Nothing to revalue"));   // rate unchanged
    }

    private static void assertNotNullStr(String s) { assertFalse(s == null || s.isBlank()); }
}
