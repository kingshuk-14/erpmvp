package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-005: bank statement import and reconciliation over real receipts and payment runs (in-memory stores, real services). */
class BankReconciliationTest {
    static final class F {
        final ErpEnv e = ErpEnv.inMemory();
        final String customer = e.partner("CUSTOMER"), vendor = e.partner("VENDOR");
        Doc receipt, receipt2;
        Doc run;

        F() {
            e.p.config().values.put("fi.bank.match_days", 3L);
            e.p.config().values.put("fi.ap.payment_terms_days", 30L);
            String goods = e.material("Widget", "EA");
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            Doc po = e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 10L, "uom", "EA", "unitPrice", 4_000L)));
            e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
            Doc gr = e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 10L)));
            e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
            Doc iv = e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po.number(), "vendor", vendor, "invoiceNumber", "V-1", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 40_000L),
                    List.of(ErpEnv.m("poLine", 1L, "qty", 10L, "unitPrice", 4_000L)));
            e.act("mm", MmDocTypes.IV, iv.number(), "post", e.user);
            run = e.create("fi", FiDocTypes.PAYRUN, ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-12-19"), null);
            e.act("fi", FiDocTypes.PAYRUN, run.number(), "propose", e.user);
            run = e.act("fi", FiDocTypes.PAYRUN, run.number(), "post", e.user);
            receipt = receipt("2026-12-18", 30_000L, "NEFT remittance");
            receipt2 = receipt("2026-12-18", 30_000L, "second remittance");   // same amount: ambiguity
        }

        Doc receipt(String date, long amount, String ref) {
            Doc r = e.create("fi", "CUSTRECEIPT", ErpEnv.m("companyCode", "1000", "customer", customer, "postingDate", date, "currency", "INR", "amount", amount, "bankReference", ref), null);
            return e.act("fi", "CUSTRECEIPT", r.number(), "post", e.user);
        }

        Doc statement(String date, long opening, long closing, String text) {
            return e.create("fi", FiDocTypes.BANKSTMT, ErpEnv.m("companyCode", "1000", "bankAccount", "160200", "statementDate", date, "currency", "INR", "openingBalance", opening, "closingBalance", closing, "statementText", text), null);
        }

        Doc act(Doc s, String action, Map<String, Object> params) { return e.engine.transition("fi", FiDocTypes.BANKSTMT, s.number(), action, params, e.user); }

        @SuppressWarnings("unchecked")
        Map<String, Object> line(Doc s, int n) { return ((List<Map<String, Object>>) s.data().get("stmtLines")).get(n - 1); }
    }

    @Test
    void importValidatesTotalsDatesAndAmounts() {
        F f = new F();
        Doc bad = f.statement("2026-12-20", 100_000L, 999L, "2026-12-19,R1,Credit,300.00");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.act(bad, "import", Map.of())).getMessage().contains("does not add up"));
        Doc baddate = f.statement("2026-12-20", 0L, 30_000L, "19/12/2026,R1,Credit,300.00");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.act(baddate, "import", Map.of())).getMessage().contains("YYYY-MM-DD"));
        Doc badamt = f.statement("2026-12-20", 0L, 30_000L, "2026-12-19,R1,Credit,300.001");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.act(badamt, "import", Map.of())).getMessage().contains("2 decimals"));
        Doc good = f.statement("2026-12-20", 100_000L, 130_000L, "date,reference,description,amount\n2026-12-19,R1,Credit received,300.00");
        Doc imp = f.act(good, "import", Map.of());
        assertEquals("IMPORTED", imp.status());
        assertEquals(1L, Data.lng(imp.data(), "lineCount"));
        assertEquals("OPEN", f.line(imp, 1).get("status"));
    }

    @Test
    void autoMatchByReferenceAmountAndDateThenReconcile() {
        F f = new F();
        String text = "2026-12-19,NEFT-1,Remittance " + f.receipt.number() + ",300.00\n"
                + "2026-12-20,RTGS-9,Vendor payment " + f.run.number() + ",-400.00\n"
                + "2026-12-20,CHG,Bank charge,-5.00\n";
        Doc s = f.act(f.statement("2026-12-20", 1_000_000L, 1_000_000L + 30_000 - 40_000 - 500, text), "import", Map.of());
        s = f.act(s, "automatch", Map.of());
        assertEquals("MATCHED", f.line(s, 1).get("status"));
        assertEquals("CUSTRECEIPT:" + f.receipt.number(), f.line(s, 1).get("item"));
        assertEquals("REFERENCE", f.line(s, 1).get("rule"));
        assertEquals("MATCHED", f.line(s, 2).get("status"));
        assertEquals("PAYRUN:" + f.run.number(), f.line(s, 2).get("item"), "the whole run is one bank debit");
        assertEquals("OPEN", f.line(s, 3).get("status"));
        assertTrue(String.valueOf(f.line(s, 3).get("hint")).contains("No posted"));
        Doc open = s;
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.act(open, "reconcile", Map.of())).getMessage().contains("neither matched nor parked"));
        assertThrows(PlatformException.Invalid.class, () -> f.act(open, "park", Map.of("line", 3L)), "a reason is required");
        s = f.act(s, "park", Map.of("line", 3L, "reason", "Bank charge, accountant books it"));
        s = f.act(s, "reconcile", Map.of());
        assertEquals("RECONCILED", s.status());
        @SuppressWarnings("unchecked") Map<String, Object> sum = (Map<String, Object>) s.data().get("summary");
        assertEquals(2L, Data.lng(sum, "matched"));
        assertEquals(1L, Data.lng(sum, "parked"));
        assertEquals(-500L, Data.lng(sum, "parkedAmount"));
    }

    @Test
    void ambiguousAndConflictingMatchesNeedAPerson() {
        F f = new F();
        Doc s = f.act(f.statement("2026-12-20", 0L, 30_000L, "2026-12-19,X1,Deposit,300.00"), "import", Map.of());
        s = f.act(s, "automatch", Map.of());
        assertEquals("OPEN", f.line(s, 1).get("status"), "two receipts of 300.00: never guess");
        assertTrue(String.valueOf(f.line(s, 1).get("hint")).contains("Ambiguous"));
        Doc amb = s;
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.act(amb, "match", Map.of("line", 1L, "item", "CUSTRECEIPT:NOPE"))).getMessage().contains("not a posted"));
        s = f.act(s, "match", Map.of("line", 1L, "item", "CUSTRECEIPT:" + f.receipt2.number()));
        assertEquals("MANUAL", f.line(s, 1).get("rule"));
        // the same book document cannot be matched on a second statement
        Doc s2 = f.act(f.statement("2026-12-21", 30_000L, 60_000L, "2026-12-19,X2,Deposit again,300.00"), "import", Map.of());
        Doc s2m = f.act(s2, "match", Map.of("line", 1L, "item", "CUSTRECEIPT:" + f.receipt.number()));
        assertEquals("MATCHED", f.line(s2m, 1).get("status"));
        assertThrows(PlatformException.Conflict.class, () -> f.act(s2, "match", Map.of("line", 1L, "item", "CUSTRECEIPT:" + f.receipt2.number())));
        // amounts must agree for a manual match
        Doc s3 = f.act(f.statement("2026-12-22", 60_000L, 60_100L, "2026-12-21,X3,Odd amount,1.00"), "import", Map.of());
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.act(s3, "match", Map.of("line", 1L, "item", "PAYRUN:" + f.run.number()))).getMessage().contains("amounts differ"));
        Doc undone = f.act(s2m, "unmatch", Map.of("line", 1L));
        assertEquals("OPEN", f.line(undone, 1).get("status"));
    }

    @Test
    void duplicateAndNonContinuousStatementsAreRefusedAndPositionShowsOutstanding() {
        F f = new F();
        Doc s = f.act(f.statement("2026-12-20", 0L, 30_000L, "2026-12-19,N1," + f.receipt.number() + ",300.00"), "import", Map.of());
        f.act(s, "automatch", Map.of());
        Doc dup = f.statement("2026-12-21", 30_000L, 60_000L, "2026-12-19,N1," + f.receipt.number() + ",300.00");
        assertThrows(PlatformException.Conflict.class, () -> f.act(dup, "import", Map.of()));
        Doc gap = f.statement("2026-12-22", 99L, 199L, "2026-12-21,N2,Other,1.00");
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> f.act(gap, "import", Map.of())).getMessage().contains("does not continue"));
        Map<String, Object> pos = f.e.bank.position("1000");
        @SuppressWarnings("unchecked") List<Map<String, Object>> out = (List<Map<String, Object>>) pos.get("outstandingBookItems");
        assertTrue(out.stream().anyMatch(o -> ("CUSTRECEIPT:" + f.receipt2.number()).equals(o.get("item"))), "the second receipt is not on any statement yet");
        assertTrue(out.stream().noneMatch(o -> ("CUSTRECEIPT:" + f.receipt.number()).equals(o.get("item"))));
        assertTrue(out.stream().anyMatch(o -> String.valueOf(o.get("item")).startsWith("PAYRUN:" + f.run.number() + "/")), "the payment is outstanding per vendor, not twice");
        assertEquals(1L, Data.lng(pos, "openLines") + 1, "the statement has no open line");
        assertEquals(30_000L, Data.lng(pos, "outstandingReceipts"));
        assertEquals(-40_000L, Data.lng(pos, "outstandingPayments"));
    }
}
