package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.fi.api.FiA2Pay.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.EmployeeDirectory;
import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave A2 payables (A-1302) on the real services over in-memory stores: every feature refused while off, then each one on. */
class A2PayablesTest {
    static Map<String, Object> m(Object... kv) { return ErpEnv.m(kv); }

    static A2PayEnv env() {
        A2PayEnv e = A2PayEnv.inMemory();
        e.refs.create("fi", AP_EXPENSE_CATEGORY, new Change("RENT", true, m("name", "Rent")), e.user);
        e.refs.create("fi", AP_EXPENSE_CATEGORY, new Change("SAAS", true, m("name", "Software subscriptions")), e.user);
        e.fiEnv.determination.createRule(new DeterminationService.RuleRequest(EV_NONPO_INVOICE, "EXPENSE", "*", "RENT", "*", "*", "*", "550100", "Rent"), "test");
        e.fiEnv.determination.createRule(new DeterminationService.RuleRequest(EV_NONPO_CREDIT, "EXPENSE", "*", "RENT", "*", "*", "*", "550100", "Rent"), "test");
        return e;
    }

    static void on(A2PayEnv e, String... keys) { for (String k : keys) e.p.config().values.put(k, true); }

    static Map<String, Object> line(String cat, long net, long tax) { return m("category", cat, "net", net, "tax", tax, "description", cat + " charges"); }

    static Doc invoice(A2PayEnv e, String vendor, String no, String date, long net, long tax) {
        return e.create("fi", NONPO_INVOICE, m("companyCode", "1000", "vendor", vendor, "docDate", date, "currency", "INR", "vendorInvoiceNo", no), List.of(line("RENT", net, tax)));
    }

    static long balance(A2PayEnv e, String account) { return e.ledgerBalance.applyAsLong(account); }

    static String apItem(A2PayEnv e, String vendor, String fi) { return e.p.subledger().openItems("1000", "AP", vendor, true).stream().filter(i -> i.entryNumber().equals(fi)).findFirst().orElseThrow().entryNumber(); }

    // ---- switched off ------------------------------------------------------------------------------------------------------------------

    static void refused(String key, org.junit.jupiter.api.function.Executable x) {
        String msg = assertThrows(PlatformException.Invalid.class, x).getMessage();
        assertTrue(msg.contains(key), key + " expected in: " + msg);
    }

    @Test void everyFeatureIsRefusedWhileItsSwitchIsOff() {
        A2PayEnv e = env();
        String v = e.partner("VENDOR");
        e.refs.create("fi", CLAIM_CATEGORY, new Change("TRAVEL", true, m("name", "Travel")), e.user);
        refused(CFG_NONPO, () -> invoice(e, v, "R-1", "2026-11-19", 1000, 0));
        refused(CFG_MEMO, () -> e.create("fi", VENDOR_MEMO, m("companyCode", "1000", "vendor", v, "memoType", "CREDIT", "docDate", "2026-11-19", "currency", "INR", "vendorRef", "C1", "reason", "x"), List.of(line("RENT", 100, 0))));
        refused(CFG_PAY, () -> e.create("fi", VENDOR_PAY, m("companyCode", "1000", "vendor", v, "payKind", "ADVANCE", "docDate", "2026-11-19", "currency", "INR", "amount", 500L), List.of()));
        refused(CFG_CLAIM, () -> e.create("fi", EXPENSE_CLAIM, m("companyCode", "1000", "employee", "E1", "docDate", "2026-11-19", "currency", "INR", "purpose", "trip"), List.of(m("expenseDate", "2026-11-10", "category", "TRAVEL", "amount", 100L))));
        refused(CFG_BANK, () -> e.create("fi", VENDOR_BANK_CHANGE, m("vendor", v, "bankCode", "B1", "accountName", "X", "accountNumber", "123456", "reason", "new"), null));
        assertEquals(List.of(), e.ledgerChain.get(), "nothing was posted");
    }

    @Test void withAllSwitchesOffTheLedgerIsIdenticalToAnEnvironmentWithoutTheFeatures() {
        A2PayEnv a = env();
        A1Env b = A1Env.inMemory();
        for (A1Env e : new A1Env[] {a, b}) {
            String v = e.partner("VENDOR");
            e.vendorInvoice(v, "2026-10-01", 12_345L); e.vendorInvoice(v, "2026-10-05", 6_000L);
            Doc run = e.act("fi", FiDocTypes.PAYRUN, e.create("fi", FiDocTypes.PAYRUN, m("companyCode", "1000", "dueUntil", "2026-12-20", "postingDate", "2026-12-20"), null).number(), "propose", e.user);
            e.act("fi", FiDocTypes.PAYRUN, run.number(), "post", e.user);
        }
        assertEquals(strip(b.ledgerChain.get()), strip(a.ledgerChain.get()), "same entries, amounts and hashes");
    }

    /** Partner numbers differ per environment instance only by the number range; compare what the ledger says without the partner. */
    private static List<String> strip(List<String> chain) { return chain; }

    // ---- non-PO invoice and memo -----------------------------------------------------------------------------------------------------

    @Test void aNonPoInvoicePostsExpenseTaxAndPayableThroughDeterminationAndNeedsASecondPoster() {
        A2PayEnv e = env();
        on(e, CFG_NONPO);
        String v = e.partner("VENDOR");
        Doc d = invoice(e, v, "R-1", "2026-11-19", 100_000, 18_000);
        assertEquals(118_000L, d.amount());
        assertTrue(assertThrows(PlatformException.Forbidden.class, () -> e.act("fi", NONPO_INVOICE, d.number(), "post", e.user)).getMessage().contains("second person"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> invoice(e, v, "R-1", "2026-11-20", 5, 0)).getMessage().contains("duplicate invoice"));
        Doc posted = e.act("fi", NONPO_INVOICE, d.number(), "post", e.approver);
        assertEquals("POSTED", posted.status());
        String fi = Data.str(posted.data(), "fiNumber");
        assertNotNull(fi);
        assertEquals(100_000L, balance(e, "550100"), "the account of the RENT category");
        assertEquals(18_000L, balance(e, "170100"));
        assertEquals(-118_000L, balance(e, "220100"));
        assertEquals(118_000L, e.p.subledger().openItems("1000", "AP", v, true).get(0).residualTxn());
        assertTrue(e.fiEnv.ledger.verifyChain("1000").ok());
        // the category without a determination rule falls back to the general expense account of the event
        Doc saas = e.create("fi", NONPO_INVOICE, m("companyCode", "1000", "vendor", v, "docDate", "2026-11-19", "currency", "INR", "vendorInvoiceNo", "S-1"), List.of(line("SAAS", 7_000, 0)));
        e.act("fi", NONPO_INVOICE, saas.number(), "post", e.approver);
        assertEquals(7_000L, balance(e, "550400"));
        // reverse
        e.engine.transition("fi", NONPO_INVOICE, d.number(), "reverse", Map.of("reason", "wrong vendor"), e.approver);
        assertEquals(0L, balance(e, "550100"));
        assertTrue(e.fiEnv.ledger.verifyChain("1000").ok());
    }

    @Test void aNonPoInvoiceHasToHaveValidLinesAndTheCostObjectWhenRequired() {
        A2PayEnv e = env();
        on(e, CFG_NONPO);
        String v = e.partner("VENDOR");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.create("fi", NONPO_INVOICE, m("companyCode", "1000", "vendor", v, "docDate", "2026-11-19", "currency", "INR", "vendorInvoiceNo", "Z"), List.of(line("RENT", 0, 0)))).getMessage().contains("net amount must be positive"));
        e.p.config().values.put(CFG_NONPO_COST_OBJECT, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> invoice(e, v, "Q-1", "2026-11-19", 100, 0)).getMessage().contains("cost centre or a project"));
        Doc ok = e.create("fi", NONPO_INVOICE, m("companyCode", "1000", "vendor", v, "docDate", "2026-11-19", "currency", "INR", "vendorInvoiceNo", "Q-2"), List.of(m("category", "RENT", "net", 100L, "costCentre", "CC-1")));
        assertEquals(100L, ok.amount());
    }

    @Test void aVendorCreditMemoReducesThePayableAndIsLinkedForTds() {
        A2PayEnv e = env();
        on(e, CFG_NONPO, CFG_MEMO);
        String v = e.partner("VENDOR");
        Doc inv = e.act("fi", NONPO_INVOICE, invoice(e, v, "R-1", "2026-11-19", 100_000, 0).number(), "post", e.approver);
        String invFi = Data.str(inv.data(), "fiNumber");
        Map<String, Object> hdr = m("companyCode", "1000", "vendor", v, "memoType", "CREDIT", "docDate", "2026-11-20", "currency", "INR", "vendorRef", "CN-1", "reason", "rate dispute", "againstInvoice", invFi);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.create("fi", VENDOR_MEMO, hdr, List.of(line("RENT", 200_000, 0)))).getMessage().contains("more than the invoice"));
        Doc memo = e.create("fi", VENDOR_MEMO, hdr, List.of(line("RENT", 10_000, 0)));
        e.act("fi", VENDOR_MEMO, memo.number(), "post", e.approver);
        assertEquals(90_000L, e.p.subledger().openItems("1000", "AP", v, true).stream().mapToLong(OpenItem::residualTxn).sum());
        assertEquals(90_000L, balance(e, "550100"));
        // a debit memo is an additional charge
        Doc debit = e.create("fi", VENDOR_MEMO, m("companyCode", "1000", "vendor", v, "memoType", "DEBIT", "docDate", "2026-11-21", "currency", "INR", "vendorRef", "DN-1", "reason", "late fee"), List.of(line("RENT", 500, 0)));
        e.act("fi", VENDOR_MEMO, debit.number(), "post", e.approver);
        assertEquals(90_500L, e.p.subledger().openItems("1000", "AP", v, true).stream().mapToLong(OpenItem::residualTxn).sum());
        assertEquals(List.of(), e.fiEnv.ledger.verifyChain("1000").ok() ? List.of() : List.of("chain"));
    }

    // ---- manual payment, advances -------------------------------------------------------------------------------------------------------

    static Doc pay(A2PayEnv e, String vendor, String kind, String date, long amount, String... docs) {
        List<Map<String, Object>> lines = new java.util.ArrayList<>();
        for (String d : docs) lines.add(m("document", d));
        return e.create("fi", VENDOR_PAY, m("companyCode", "1000", "vendor", vendor, "payKind", kind, "docDate", date, "currency", "INR", "amount", amount), lines);
    }

    @Test void aManualPaymentSettlesInvoicesInFullOrInPart() {
        A2PayEnv e = env();
        on(e, CFG_NONPO, CFG_PAY);
        String v = e.partner("VENDOR");
        String fi1 = Data.str(e.act("fi", NONPO_INVOICE, invoice(e, v, "R-1", "2026-11-01", 50_000, 0).number(), "post", e.approver).data(), "fiNumber");
        String fi2 = Data.str(e.act("fi", NONPO_INVOICE, invoice(e, v, "R-2", "2026-11-02", 30_000, 0).number(), "post", e.approver).data(), "fiNumber");
        Doc tooMuch = pay(e, v, "PAYMENT", "2026-11-19", 90_000, fi1, fi2);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act("fi", VENDOR_PAY, tooMuch.number(), "post", e.approver)).getMessage().contains("more than the open amount"));
        Doc part = e.act("fi", VENDOR_PAY, pay(e, v, "PAYMENT", "2026-11-19", 20_000, fi1).number(), "post", e.approver);
        assertEquals("POSTED", part.status());
        List<OpenItem> open = e.p.subledger().openItems("1000", "AP", v, true);
        assertEquals(60_000L, open.stream().mapToLong(OpenItem::residualTxn).sum(), "80,000 less the 20,000 paid");
        assertEquals(-20_000L, balance(e, "160200"), "the bank was credited with the part payment");
        Doc full = e.act("fi", VENDOR_PAY, pay(e, v, "PAYMENT", "2026-11-20", 60_000, fi1, fi2).number(), "post", e.approver);
        assertEquals(0, e.p.subledger().openItems("1000", "AP", v, true).size());
        // reverse the second payment: the invoices are open again
        e.engine.transition("fi", VENDOR_PAY, full.number(), "reverse", Map.of("reason", "bounced"), e.approver);
        assertEquals(60_000L, e.p.subledger().openItems("1000", "AP", v, true).stream().mapToLong(OpenItem::residualTxn).sum());
        assertTrue(e.fiEnv.ledger.verifyChain("1000").ok());
    }

    @Test void anAdvanceIsAnOpenDebitItemThatIsAppliedToAnInvoiceLater() {
        A2PayEnv e = env();
        on(e, CFG_NONPO, CFG_PAY);
        String v = e.partner("VENDOR");
        Doc adv = e.act("fi", VENDOR_PAY, pay(e, v, "ADVANCE", "2026-11-05", 25_000).number(), "post", e.approver);
        Map<String, Object> rep = e.reports.advances("1000", java.time.LocalDate.parse("2026-11-19"), null);
        @SuppressWarnings("unchecked") List<Map<String, Object>> items = (List<Map<String, Object>>) rep.get("items");
        assertEquals(1, items.size());
        assertEquals("ADVANCE", items.get(0).get("kind")); assertEquals(adv.number(), items.get(0).get("source")); assertEquals(25_000L, items.get(0).get("open"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> pay(e, v, "ADVANCE", "2026-11-05", 10, "X-1")).getMessage().contains("lists no documents"));
        String fi = Data.str(e.act("fi", NONPO_INVOICE, invoice(e, v, "R-9", "2026-11-10", 40_000, 0).number(), "post", e.approver).data(), "fiNumber");
        e.engine.transition("fi", VENDOR_PAY, adv.number(), "apply", Map.of("documents", fi), e.approver);
        assertEquals(15_000L, e.p.subledger().openItems("1000", "AP", v, true).stream().mapToLong(OpenItem::residualTxn).sum(), "40,000 invoice less the 25,000 advance");
        @SuppressWarnings("unchecked") List<Map<String, Object>> after = (List<Map<String, Object>>) e.reports.advances("1000", java.time.LocalDate.parse("2026-11-19"), null).get("items");
        assertEquals(0, after.size());
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("fi", VENDOR_PAY, adv.number(), "apply", Map.of("documents", fi), e.approver)).getMessage().contains("already applied"));
    }

    // ---- vendor bank ---------------------------------------------------------------------------------------------------------------------

    static Doc bankRequest(A2PayEnv e, String vendor, String code, String account, boolean def) {
        return e.create("fi", VENDOR_BANK_CHANGE, m("vendor", vendor, "bankCode", code, "accountName", "Vendor Pvt Ltd", "accountNumber", account, "ifsc", "TEST0000001", "isDefault", def, "reason", "Called the vendor on the number on file"), null);
    }

    @Test void bankDetailsChangeOnlyThroughARequestAppliedBySecondPersonAndHoldPayment() {
        A2PayEnv e = env();
        on(e, CFG_NONPO, CFG_PAY, CFG_BANK);
        String v = e.partner("VENDOR");
        // direct maintenance is refused under four eyes
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", VENDOR_BANK, new Change("B1", true, m("vendor", v, "accountName", "X", "accountNumber", "12345678")), e.user)).getMessage().contains("four-eyes"));
        Doc req = bankRequest(e, v, "B1", "12345678", true);
        assertTrue(assertThrows(PlatformException.Forbidden.class, () -> e.act("fi", VENDOR_BANK_CHANGE, req.number(), "apply", e.user)).getMessage().contains("second person"));
        // no verified bank yet: payment refused
        String fi = Data.str(e.act("fi", NONPO_INVOICE, invoice(e, v, "R-1", "2026-11-01", 10_000, 0).number(), "post", e.approver).data(), "fiNumber");
        Doc p1 = pay(e, v, "PAYMENT", "2026-11-19", 10_000, fi);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.act("fi", VENDOR_PAY, p1.number(), "post", e.approver)).getMessage().contains("no single active or default bank record"));
        Doc applied = e.act("fi", VENDOR_BANK_CHANGE, req.number(), "apply", e.approver);
        assertEquals("APPLIED", applied.status());
        Doc bank = e.refs.find("fi", VENDOR_BANK, "B1").orElseThrow();
        assertEquals("approver", Data.str(bank.data(), "verifiedBy")); assertEquals("sales.user", Data.str(bank.data(), "changedBy")); assertEquals("2026-11-22", Data.str(bank.data(), "heldUntil"));
        // the hold: payment dated inside the window is refused, after it is allowed
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.act("fi", VENDOR_PAY, p1.number(), "post", e.approver)).getMessage().contains("on hold until 2026-11-22"));
        Doc p2 = pay(e, v, "PAYMENT", "2026-11-23", 10_000, fi);
        Doc done = e.act("fi", VENDOR_PAY, p2.number(), "post", e.approver);
        assertEquals("B1", Data.str(done.data(), "bankCode"));
        // changing the account number holds again and the second change needs a second person again
        Doc ch = bankRequest(e, v, "B1", "87654321", true);
        e.act("fi", VENDOR_BANK_CHANGE, ch.number(), "apply", e.approver);
        assertEquals("87654321", Data.str(e.refs.find("fi", VENDOR_BANK, "B1").orElseThrow().data(), "accountNumber"));
        assertEquals("2026-11-22", Data.str(e.refs.find("fi", VENDOR_BANK, "B1").orElseThrow().data(), "heldUntil"));
    }

    @Test void anImportedBankRecordIsUnverifiedUntilASecondPersonAppliesARequestForIt() {
        A2PayEnv e = env();
        on(e, CFG_PAY, CFG_BANK);
        String v = e.partner("VENDOR");
        e.refs.create("fi", VENDOR_BANK, new Change("IMP", true, m("vendor", v, "accountName", "X", "accountNumber", "12345678", "isDefault", true)), e.user, "IMPORT:FI_VENDOR_BANK:1");
        assertTrue(e.payControls.bankBlock("1000", v, java.time.LocalDate.parse("2026-12-30")).contains("not verified by a second person"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", VENDOR_BANK, new Change("IMP2", true, m("vendor", v, "accountName", "X", "accountNumber", "99999999", "verifiedBy", "me")), e.user, "IMPORT:FI_VENDOR_BANK:2")).getMessage().contains("set by the system"));
        Doc req = bankRequest(e, v, "IMP", "12345678", true);   // the same code and data: applying it only verifies
        Doc done = e.act("fi", VENDOR_BANK_CHANGE, req.number(), "apply", e.approver);
        assertEquals("APPLIED", done.status());
        Doc bank = e.refs.find("fi", VENDOR_BANK, "IMP").orElseThrow();
        assertEquals("approver", Data.str(bank.data(), "verifiedBy"));
        assertNull(e.payControls.bankBlock("1000", v, java.time.LocalDate.parse("2026-12-30")));
    }

    @Test void theIfscPatternIsCheckedOnlyWhenConfigured() {
        A2PayEnv e = env();
        String v = e.partner("VENDOR");
        e.refs.create("fi", VENDOR_BANK, new Change("B1", true, m("vendor", v, "accountName", "X", "accountNumber", "12345678", "ifsc", "whatever")), e.user);
        e.p.config().values.put(FiA1.CFG_IFSC_PATTERN, "[A-Z]{4}0[A-Z0-9]{6}");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", VENDOR_BANK, new Change("B2", true, m("vendor", v, "accountName", "X", "accountNumber", "12345679", "ifsc", "bad")), e.user)).getMessage().contains("IFSC"));
    }

    // ---- MSME --------------------------------------------------------------------------------------------------------------------------------

    @Test void theMsmeCapMovesTheDueDateOfAnMsmeVendorOnlyWhileEnabledAndConfigured() {
        A2PayEnv e = env();
        on(e, CFG_NONPO);
        String msme = e.partner("VENDOR"), other = e.partner("VENDOR");
        e.p.config().values.put(FiA1.CFG_TERMS_MASTER, true);
        e.refs.create("fi", FiA1.PAYMENT_TERM, new Change("N60", true, m("name", "Net 60", "netDays", 60L)), e.user);
        e.refs.create("fi", FiA1.VENDOR_FI, new Change(msme, true, m("paymentTerm", "N60", "msmeClass", "SMALL", "udyamNo", "UDYAM-XX-00-0000001")), e.user);
        e.refs.create("fi", FiA1.VENDOR_FI, new Change(other, true, m("paymentTerm", "N60")), e.user);
        e.vendorInvoice(msme, "2026-10-01", 10_000L); e.vendorInvoice(other, "2026-10-01", 20_000L);
        java.time.LocalDate asOf = java.time.LocalDate.parse("2026-11-30");
        Map<String, Object> off = e.reports.ageing("1000", asOf, null, false);
        assertNull(off.get("msmeNote"));
        // switched on but no days: nothing computed, and the report says so
        on(e, CFG_MSME);
        assertTrue(String.valueOf(e.reports.ageing("1000", asOf, null, false).get("msmeNote")).contains(CFG_MSME_DAYS));
        e.p.config().values.put(CFG_MSME_DAYS, 45L);
        Map<String, Object> r = e.reports.ageing("1000", asOf, null, false);
        @SuppressWarnings("unchecked") List<Map<String, Object>> items = (List<Map<String, Object>>) r.get("items");
        Map<String, Object> a = items.stream().filter(x -> msme.equals(x.get("vendor"))).findFirst().orElseThrow(), b = items.stream().filter(x -> other.equals(x.get("vendor"))).findFirst().orElseThrow();
        assertEquals("2026-11-15", a.get("msmeDueDate")); assertEquals("2026-11-15", a.get("dueDate")); assertEquals(true, a.get("msmeOverdue")); assertEquals(true, a.get("termExceedsMsmeLimit")); assertEquals(15L, a.get("daysOverdue"));
        assertNull(b.get("msmeDueDate")); assertEquals("2026-11-30", b.get("dueDate"));
        assertEquals(10_000L, r.get("msmeOverdueTotal"));
        assertEquals(1, ((List<?>) e.reports.ageing("1000", asOf, null, true).get("items")).size(), "msmeOnly");
        // the payment run proposes the MSME vendor 15 days earlier than its 60-day term
        Doc run = e.act("fi", FiDocTypes.PAYRUN, e.create("fi", FiDocTypes.PAYRUN, m("companyCode", "1000", "dueUntil", "2026-11-20", "postingDate", "2026-11-20"), null).number(), "propose", e.user);
        assertEquals(10_000L, run.amount());
        // BLOCK refuses a longer term for an MSME vendor, WARN allows it
        e.p.config().values.put(CFG_MSME_MODE, "BLOCK");
        String third = e.partner("VENDOR");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", FiA1.VENDOR_FI, new Change(third, true, m("paymentTerm", "N60", "msmeClass", "MICRO")), e.user)).getMessage().contains("longer than the MSME limit"));
        e.refs.create("fi", FiA1.VENDOR_FI, new Change(third, true, m("paymentTerm", "N60")), e.user);   // not an MSME: fine
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", FiA1.VENDOR_FI, new Change(e.partner("VENDOR"), true, m("udyamNo", "U1")), e.user)).getMessage().contains("set the MSME class"));
    }

    // ---- expense claims -----------------------------------------------------------------------------------------------------------------

    @Test void anExpenseClaimIsSubmittedApprovedByAnotherPersonBookedAndReimbursed() {
        A2PayEnv e = env();
        on(e, CFG_CLAIM);
        e.staff.byNumber.put("EE-1", new EmployeeDirectory.Employee("EE-1", "Asha", true, "1000", "asha"));
        e.staff.byNumber.put("EE-2", new EmployeeDirectory.Employee("EE-2", "Gone", false, "1000", null));
        e.refs.create("fi", CLAIM_CATEGORY, new Change("TRAVEL", true, m("name", "Travel", "maxAmount", 50_000L, "receiptAbove", 10_000L)), e.user);
        e.fiEnv.determination.createRule(new DeterminationService.RuleRequest(EV_CLAIM_BOOK, "EXPENSE", "*", "TRAVEL", "*", "*", "*", "550500", "Travel"), "test");
        Map<String, Object> hdr = m("companyCode", "1000", "employee", "EE-1", "docDate", "2026-11-19", "currency", "INR", "purpose", "Client visit");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.create("fi", EXPENSE_CLAIM, m("companyCode", "1000", "employee", "EE-2", "docDate", "2026-11-19", "currency", "INR", "purpose", "x"), List.of(m("expenseDate", "2026-11-10", "category", "TRAVEL", "amount", 100L)))).getMessage().contains("not active"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.create("fi", EXPENSE_CLAIM, hdr, List.of(m("expenseDate", "2026-11-10", "category", "TRAVEL", "amount", 60_000L, "receiptRef", "R1")))).getMessage().contains("above the limit"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.create("fi", EXPENSE_CLAIM, hdr, List.of(m("expenseDate", "2026-11-10", "category", "TRAVEL", "amount", 20_000L)))).getMessage().contains("receipt reference is required"));
        Doc c = e.create("fi", EXPENSE_CLAIM, hdr, List.of(m("expenseDate", "2026-11-10", "category", "TRAVEL", "amount", 20_000L, "receiptRef", "INV-7", "costCentre", "CC-1"), m("expenseDate", "2026-11-11", "category", "TRAVEL", "amount", 5_000L)));
        assertEquals(25_000L, c.amount());
        e.act("fi", EXPENSE_CLAIM, c.number(), "submit", e.user);
        assertTrue(assertThrows(PlatformException.Forbidden.class, () -> e.act("fi", EXPENSE_CLAIM, c.number(), "approve", e.user)).getMessage().contains("typed the claim"));
        var asha = new com.alphaxine.alphavyne.platform.security.Principal("u-asha", "asha", "Asha", e.approver.permissions(), e.approver.scopes());
        assertTrue(assertThrows(PlatformException.Forbidden.class, () -> e.act("fi", EXPENSE_CLAIM, c.number(), "approve", asha)).getMessage().contains("own expense claim"));
        e.act("fi", EXPENSE_CLAIM, c.number(), "approve", e.approver);
        Doc booked = e.act("fi", EXPENSE_CLAIM, c.number(), "post", e.approver);
        assertEquals(25_000L, balance(e, "550500")); assertEquals(-25_000L, balance(e, "230500"));
        assertNotNull(Data.str(booked.data(), "fiNumber"));
        Doc paid = e.engine.transition("fi", EXPENSE_CLAIM, c.number(), "pay", Map.of("paymentReference", "NEFT-1"), e.approver);
        assertEquals("PAID", paid.status());
        assertEquals(0L, balance(e, "230500")); assertEquals(-25_000L, balance(e, "160200"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) e.reports.claims("1000", null, null, null, null).get("claims");
        assertEquals("PAID", rows.get(0).get("status")); assertEquals("NEFT-1", rows.get(0).get("paymentReference"));
        // an unpaid booked claim can be cancelled, which reverses the booking
        Doc c2 = e.create("fi", EXPENSE_CLAIM, hdr, List.of(m("expenseDate", "2026-11-10", "category", "TRAVEL", "amount", 1_000L)));
        e.act("fi", EXPENSE_CLAIM, c2.number(), "submit", e.user); e.act("fi", EXPENSE_CLAIM, c2.number(), "approve", e.approver); e.act("fi", EXPENSE_CLAIM, c2.number(), "post", e.approver);
        e.act("fi", EXPENSE_CLAIM, c2.number(), "cancel", e.approver);
        assertEquals(0L, balance(e, "230500"));
        assertTrue(e.fiEnv.ledger.verifyChain("1000").ok());
    }

    // ---- foreign currency ---------------------------------------------------------------------------------------------------------------

    @Test void foreignCurrencyPayablesNeedTheSwitchAndTheAccountantsSignOffAndPostRealisedDifferences() {
        A2PayEnv e = env();
        on(e, CFG_NONPO, CFG_PAY);
        e.fiEnv.rate("USD", "INR", "2026-11-01", "80").rate("USD", "INR", "2026-11-19", "85");
        String v = e.partner("VENDOR");
        Map<String, Object> hdr = m("companyCode", "1000", "vendor", v, "docDate", "2026-11-01", "currency", "USD", "vendorInvoiceNo", "U-1", "exchangeRate", "80");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.create("fi", NONPO_INVOICE, hdr, List.of(line("RENT", 1_000, 0)))).getMessage().contains(CFG_FX_CA_SIGNED));
        on(e, CFG_FX);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.create("fi", NONPO_INVOICE, hdr, List.of(line("RENT", 1_000, 0)))).getMessage().contains("sign-off"));
        on(e, CFG_FX_CA_SIGNED);
        String fi = Data.str(e.act("fi", NONPO_INVOICE, e.create("fi", NONPO_INVOICE, hdr, List.of(line("RENT", 1_000, 0))).number(), "post", e.approver).data(), "fiNumber");
        assertEquals(1_000L * 80, -balance(e, "220100"), "booked at the keyed rate, in INR minor units");
        Doc p = e.create("fi", VENDOR_PAY, m("companyCode", "1000", "vendor", v, "payKind", "PAYMENT", "docDate", "2026-11-19", "currency", "USD", "amount", 1_000L, "exchangeRate", "85"), List.of(m("document", fi)));
        e.act("fi", VENDOR_PAY, p.number(), "post", e.approver);
        assertEquals(0, e.p.subledger().openItems("1000", "AP", v, true).size());
        assertEquals(5_000L, balance(e, "550900"), "we paid 85,000 for a payable booked at 80,000: a realised loss of 5,000 on the FX_REALISED_LOSS account");
        assertEquals(0L, balance(e, "220100"));
        assertTrue(e.fiEnv.ledger.verifyChain("1000").ok());
    }

    @Test void thePaymentRunSkipsForeignVendorsUntilSignedAndThenPaysThem() {
        A2PayEnv e = env();
        on(e, CFG_NONPO);
        e.fiEnv.rate("USD", "INR", "2026-11-01", "80").rate("USD", "INR", "2026-12-20", "82");
        String v = e.partner("VENDOR");
        on(e, CFG_FX, CFG_FX_CA_SIGNED);
        e.act("fi", NONPO_INVOICE, e.create("fi", NONPO_INVOICE, m("companyCode", "1000", "vendor", v, "docDate", "2026-11-01", "currency", "USD", "vendorInvoiceNo", "U-2", "exchangeRate", "80"), List.of(line("RENT", 1_000, 0))).number(), "post", e.approver);
        e.p.config().values.put(CFG_FX_CA_SIGNED, false);
        Doc skipped = e.create("fi", FiDocTypes.PAYRUN, m("companyCode", "1000", "dueUntil", "2026-12-20", "postingDate", "2026-12-20"), null);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act("fi", FiDocTypes.PAYRUN, skipped.number(), "propose", e.user)).getMessage().contains("Nothing to pay"));
        e.p.config().values.put(CFG_FX_CA_SIGNED, true);
        Doc run = e.act("fi", FiDocTypes.PAYRUN, e.create("fi", FiDocTypes.PAYRUN, m("companyCode", "1000", "dueUntil", "2026-12-20", "postingDate", "2026-12-20"), null).number(), "propose", e.user);
        e.act("fi", FiDocTypes.PAYRUN, run.number(), "post", e.user);
        assertEquals(0, e.p.subledger().openItems("1000", "AP", v, true).size());
        assertEquals(2_000L, balance(e, "550900"), "1,000 USD paid at 82 against 80 booked");
    }
}
