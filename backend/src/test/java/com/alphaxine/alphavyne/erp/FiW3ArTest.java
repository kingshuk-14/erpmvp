package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiW3Ar;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.internal.domain.NewAccount;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-089 customer advance as a special G/L item, FI-159 payroll journal by component. Account numbers are the test's own mapping; none ships. */
class FiW3ArTest {
    static FiW3Env env() {
        FiW3Env e = FiW3AssetsTest.env();
        e.fiEnv.ledger.addAccount(new NewAccount("150200", "Customer advances (special G/L)", "TRADE_REC", "G_AR", "AR"), "1000", "t");
        e.fiEnv.ledger.addAccount(new NewAccount("230900", "Tax on advances payable", "OTHER_CL", "G_ACCRUED"), "1000", "t");
        e.fiEnv.ledger.addAccount(new NewAccount("231000", "Tax on advances clearing", "OTHER_CL", "G_ACCRUED"), "1000", "t");
        e.fiEnv.ledger.addAccount(new NewAccount("231100", "Payroll payable", "OTHER_CL", "G_ACCRUED"), "1000", "t");
        e.fiEnv.ledger.addAccount(new NewAccount("231200", "Statutory dues payable", "OTHER_CL", "G_ACCRUED"), "1000", "t");
        e.rule("CUSTOMER_ADVANCE", "BANK", "160200", null); e.rule("CUSTOMER_ADVANCE", "ADVANCE_RECON", "150200", null);
        e.rule("CUSTOMER_ADVANCE", "ADVANCE_TAX_CLEARING", "231000", null); e.rule("CUSTOMER_ADVANCE", "ADVANCE_TAX_PAYABLE", "230900", null);
        e.rule("CUSTOMER_ADVANCE_TAX_ADJUST", "ADVANCE_TAX_PAYABLE", "230900", null); e.rule("CUSTOMER_ADVANCE_TAX_ADJUST", "ADVANCE_TAX_CLEARING", "231000", null);
        e.rule("CUSTOMER_ADVANCE_REFUND", "BANK", "160200", null); e.rule("CUSTOMER_ADVANCE_REFUND", "ADVANCE_RECON", "150200", null);
        e.rule("CUSTOMER_ADVANCE_REFUND", "ADVANCE_TAX_CLEARING", "231000", null); e.rule("CUSTOMER_ADVANCE_REFUND", "ADVANCE_TAX_PAYABLE", "230900", null);
        e.rule("PARTNER_NETTING", "AP_RECON", "220100", null); e.rule("PARTNER_NETTING", "AR_RECON", "150100", null);
        e.rule("PAYROLL_JOURNAL", "PAYROLL_EXPENSE", "550100", null); e.rule("PAYROLL_JOURNAL", "PAYROLL_EMPLOYER_COST", "550100", null);
        e.rule("PAYROLL_JOURNAL", "PAYROLL_NET_PAYABLE", "231100", null); e.rule("PAYROLL_JOURNAL", "PAYROLL_STATUTORY_PAYABLE", "231200", null);
        e.rule("PAYROLL_JOURNAL", "PAYROLL_EMPLOYER_PAYABLE", "231200", null); e.rule("PAYROLL_JOURNAL", "PAYROLL_OTHER_PAYABLE", "231200", null);
        return e;
    }

    static Doc advance(FiW3Env e, String customer, long amount, long tax) {
        Map<String, Object> h = m("companyCode", "1000", "customer", customer, "postingDate", "2026-12-01", "amount", amount, "currency", "INR", "bankReference", "UTR1");
        if (tax > 0) h.put("taxAmount", tax);
        return e.doc(FiW3Ar.ADVANCE, h);
    }

    static String invoice(FiW3Env e, String customer, long gross) {
        return e.fiEnv.posting.post(new PostingRequest("SALES_BILLING", "1000", LocalDate.parse("2026-12-05"), "INR", "sd", "SD_BILL", "B-" + gross, customer, "Invoice", null, Map.of(),
                List.of(new PostingRequest.Item("GROSS", gross), new PostingRequest.Item("NET", gross)), List.of(), "t")).documentNumber();
    }

    @Test void anAdvanceIsRefusedWhileOffThenPostsToItsOwnAccountAndAppliesToAnInvoice() {
        FiW3Env e = env();
        String c = e.fiEnv.partner("CUSTOMER");
        Doc a = advance(e, c, 118_000, 18_000);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.act(FiW3Ar.ADVANCE, a.number(), "post", Map.of())).getMessage().contains("switched off"));
        e.on(FiW3Ar.CFG_ADVANCE);
        Doc p = e.act(FiW3Ar.ADVANCE, a.number(), "post", Map.of());
        assertEquals(118_000L, Data.lng(p.data(), "unapplied"));
        assertEquals(-118_000, FiW3AssetsTest.bal(e, "150200"), "credit on the advance account, not on trade receivables");
        assertEquals(-18_000, FiW3AssetsTest.bal(e, "230900")); assertEquals(18_000, FiW3AssetsTest.bal(e, "231000"));
        assertEquals(0, FiW3AssetsTest.bal(e, "150100"));
        String inv = invoice(e, c, 100_000);
        Doc ap = e.act(FiW3Ar.ADVANCE, a.number(), "apply", Map.of("documents", inv));
        assertEquals(18_000L, Data.lng(ap.data(), "unapplied"));
        assertThrows(PlatformException.class, () -> e.act(FiW3Ar.ADVANCE, a.number(), "apply", Map.of("documents", "NOSUCH")));
    }

    @Test void taxIsSetOffAgainstTheInvoiceAndTheUnappliedRestIsRefundedWithItsShareOfTax() {
        FiW3Env e = env(); e.on(FiW3Ar.CFG_ADVANCE);
        String c = e.fiEnv.partner("CUSTOMER");
        Doc a = advance(e, c, 100_000, 10_000);
        e.act(FiW3Ar.ADVANCE, a.number(), "post", Map.of());
        assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Ar.ADVANCE, a.number(), "taxadjust", Map.of("taxAmount", 10_001L, "invoice", "X", "postingDate", "2026-12-06")));
        Doc t = e.act(FiW3Ar.ADVANCE, a.number(), "taxadjust", Map.of("taxAmount", 4_000L, "invoice", "INV-9", "postingDate", "2026-12-06"));
        assertEquals(6_000L, Data.lng(t.data(), "taxOutstanding")); assertEquals(-6_000, FiW3AssetsTest.bal(e, "230900"));
        String inv = invoice(e, c, 40_000);
        e.act(FiW3Ar.ADVANCE, a.number(), "apply", Map.of("documents", inv));
        Doc r = e.act(FiW3Ar.ADVANCE, a.number(), "refund", Map.of("postingDate", "2026-12-10"));
        assertEquals(60_000L, Data.lng(r.data(), "refunded")); assertEquals(0L, Data.lng(r.data(), "unapplied"));
        assertEquals(0L, Data.lng(r.data(), "taxOutstanding"), "the refund reverses the tax share of 60 percent of 10000, which is the 6000 still outstanding");
        assertEquals(0, FiW3AssetsTest.bal(e, "230900")); assertEquals(0, FiW3AssetsTest.bal(e, "231000"));
        assertThrows(PlatformException.Conflict.class, () -> e.act(FiW3Ar.ADVANCE, a.number(), "refund", Map.of("postingDate", "2026-12-11")));
    }

    @Test void theAdvanceNeedsItsAccountMappingAndTheLedgerStaysAloneWhileOff() {
        FiW3Env e = FiW3AssetsTest.env();   // no advance mapping
        e.on(FiW3Ar.CFG_ADVANCE);
        String c = e.fiEnv.partner("CUSTOMER");
        Doc a = advance(e, c, 1000, 0);
        var before = e.ledgerChain.get();
        assertThrows(RuntimeException.class, () -> e.act(FiW3Ar.ADVANCE, a.number(), "post", Map.of()));
        assertEquals(before, e.ledgerChain.get());
        assertThrows(PlatformException.Invalid.class, () -> advance(e, c, 1000, 1000));
    }

    @Test void aPayrollJournalMustBalancePostsOnceByComponentAndIsRefusedWhileOff() {
        FiW3Env e = env();
        Map<String, Object> h = m("companyCode", "1000", "postingDate", "2026-12-28", "period", "2026-12", "payrollRun", "PR-12", "currency", "INR");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("fi", FiW3Ar.PAYROLL, h, List.of(m("component", "EXPENSE", "amount", 100_000L), m("component", "NET_PAY", "amount", 90_000L)), e.user));
        Doc d = e.engine.create("fi", FiW3Ar.PAYROLL, h, List.of(m("component", "EXPENSE", "amount", 100_000L, "costCentre", "CC1"), m("component", "EMPLOYER_COST", "amount", 12_000L), m("component", "NET_PAY", "amount", 85_000L),
                m("component", "STATUTORY", "amount", 15_000L), m("component", "EMPLOYER_PAYABLE", "amount", 12_000L)), e.user);
        assertEquals(112_000L, d.amount());
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.act(FiW3Ar.PAYROLL, d.number(), "post", Map.of())).getMessage().contains("switched off"));
        e.on(FiW3Ar.CFG_PAYROLL);
        Doc p = e.act(FiW3Ar.PAYROLL, d.number(), "post", Map.of());
        assertEquals("POSTED", p.status());
        assertEquals(112_000, FiW3AssetsTest.bal(e, "550100")); assertEquals(-85_000, FiW3AssetsTest.bal(e, "231100")); assertEquals(-27_000, FiW3AssetsTest.bal(e, "231200"));
        assertThrows(RuntimeException.class, () -> e.act(FiW3Ar.PAYROLL, d.number(), "post", Map.of()));
    }

    static String bill(FiW3Env e, String vendor, long gross) {
        return e.fiEnv.posting.post(new PostingRequest("INVOICE_RECEIPT", "1000", LocalDate.parse("2026-12-05"), "INR", "mm", "MM_INV", "V-" + gross, vendor, "Bill", null, Map.of(),
                List.of(new PostingRequest.Item("NET", gross), new PostingRequest.Item("GROSS", gross)), List.of(), "t")).documentNumber();
    }

    @Test void aPartnerThatIsCustomerAndVendorNetsTheSmallerSideAndClearsBothSides() {
        FiW3Env e = env();
        String bp = e.fiEnv.masterData.createPartner(new com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService.PartnerRequest("ORGANISATION", "Both Co", null, "IN", null, null, null, null, List.of("CUSTOMER", "VENDOR"), null, null), "t").number();
        String inv = invoice(e, bp, 100_000), bill = bill(e, bp, 70_000);
        Doc n = e.doc(FiW3Ar.NETTING, m("companyCode", "1000", "partner", bp, "postingDate", "2026-12-20", "currency", "INR", "receivables", inv, "payables", bill, "reference", "agreement 1"));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.act(FiW3Ar.NETTING, n.number(), "post", Map.of())).getMessage().contains("switched off"));
        e.on(FiW3Ar.CFG_NETTING);
        Doc p = e.act(FiW3Ar.NETTING, n.number(), "post", Map.of());
        assertEquals(70_000L, Data.lng(p.data(), "netted")); assertEquals(30_000L, Data.lng(p.data(), "receivableOpen")); assertEquals(0L, Data.lng(p.data(), "payableOpen"));
        assertEquals(30_000, FiW3AssetsTest.bal(e, "150100")); assertEquals(0, FiW3AssetsTest.bal(e, "220100"));
        Doc bad = e.doc(FiW3Ar.NETTING, m("companyCode", "1000", "partner", bp, "postingDate", "2026-12-20", "currency", "INR", "receivables", "X", "payables", "Y"));
        assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Ar.NETTING, bad.number(), "post", Map.of()));
    }
}
