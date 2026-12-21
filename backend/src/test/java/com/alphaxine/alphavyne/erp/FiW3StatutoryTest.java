package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiW3Statutory;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * FI-127, 126, 167, 070, 129 statutory workings. Every rate, threshold and date below is an ILLUSTRATIVE TEST VALUE chosen to exercise the arithmetic; none of them is a statutory rate and none is in the shipped code.
 */
class FiW3StatutoryTest {
    static Map<String, Object> rule(String engine, Object... more) {
        Map<String, Object> r = m("name", engine, "engine", engine, "section", "TEST-SECTION");
        for (int i = 0; i < more.length; i += 2) r.put((String) more[i], more[i + 1]);
        return r;
    }

    static Map<String, Object> signed(Map<String, Object> r) { r.put("signOffName", "A. Adviser"); r.put("signOffMembership", "000000"); r.put("signOffDate", "2026-04-01"); return r; }

    static FiW3Env env() { FiW3Env e = FiW3AssetsTest.env(); e.on(FiW3Statutory.CFG_ENABLED); return e; }

    static LocalDate d(String s) { return LocalDate.parse(s); }

    @Test void everythingIsRefusedWhileOffAndAnUnsignedRuleIsRefused() {
        FiW3Env e = FiW3AssetsTest.env();
        e.ref(FiW3Statutory.RULE, "T1", rule("TCS", "rateBp", 100));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.statutory.tcs("1000", "T1", "C1", d("2026-06-01"), 1000, false, false)).getMessage().contains("switched off"));
        e.on(FiW3Statutory.CFG_ENABLED);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.statutory.tcs("1000", "T1", "C1", d("2026-06-01"), 1000, false, false)).getMessage().contains("not signed off"));
        e.on(FiW3Statutory.CFG_ALLOW_UNSIGNED);
        assertEquals(10, Data.lng(e.statutory.tcs("1000", "T1", "C1", d("2026-06-01"), 1000, false, false), "tax"));
        assertThrows(PlatformException.class, () -> e.ref(FiW3Statutory.RULE, "BAD", rule("NOSUCH")));
        assertThrows(PlatformException.class, () -> e.ref(FiW3Statutory.RULE, "BAD2", rule("TCS", "rateBp", 20000)));
        assertThrows(PlatformException.class, () -> e.ref(FiW3Statutory.RULE, "BAD3", rule("TCS", "signOffName", "x")));
    }

    @Test void tcsAppliesOnlyAboveTheCumulativeThresholdAndSavedWorkingsCount() {
        FiW3Env e = env();
        e.ref(FiW3Statutory.RULE, "T1", signed(rule("TCS", "rateBp", 100, "rateAltBp", 500, "thresholdMinor", 5000, "excludesTds", true)));
        Map<String, Object> w1 = e.statutory.tcs("1000", "T1", "C1", d("2026-06-01"), 3000, false, false);
        assertEquals(0, Data.lng(w1, "tax"));
        w1.put("reference", "INV-1"); e.statutory.commit(w1, e.user);
        Map<String, Object> w2 = e.statutory.tcs("1000", "T1", "C1", d("2026-07-01"), 4000, false, false);
        assertEquals(2000, Data.lng(w2, "taxableAmount"), "only the part above the 5000 threshold");
        assertEquals(20, Data.lng(w2, "tax"));
        assertEquals(100, Data.lng(e.statutory.tcs("1000", "T1", "C1", d("2026-07-01"), 4000, false, true), "tax"), "alternative rate on the same base: 2000 x 5 percent");
        assertEquals(0, Data.lng(e.statutory.tcs("1000", "T1", "C1", d("2026-07-01"), 4000, true, false), "tax"), "TDS on the same document excludes TCS");
        assertEquals(40, Data.lng(e.statutory.tcs("1000", "T1", "C2", d("2026-07-01"), 9000, false, false), "tax"), "another customer starts at zero");
        assertEquals(0, Data.lng(e.statutory.tcs("1000", "T1", "C1", d("2027-04-10"), 3000, false, false), "tax"), "a new fiscal year restarts the cumulative value");
        assertThrows(PlatformException.Invalid.class, () -> e.statutory.tcs("1000", "NOPE", "C1", d("2026-07-01"), 1, false, false));
    }

    @Test void gstOnAdvanceInclusiveAndExclusiveWithTheSplitAddingUpAndTheInvoiceSetOff() {
        FiW3Env e = env();
        e.ref(FiW3Statutory.RULE, "G1", signed(rule("GST_ADVANCE", "rateBp", 1800, "taxInclusive", true)));
        e.ref(FiW3Statutory.RULE, "G2", signed(rule("GST_ADVANCE", "rateBp", 1800)));
        Map<String, Object> w = e.statutory.gstAdvance("1000", "G1", d("2026-06-01"), 11_800, true);
        assertEquals(1800, Data.lng(w, "tax")); assertEquals(10_000, Data.lng(w, "taxableValue")); assertEquals(900, Data.lng(w, "centralTax")); assertEquals(900, Data.lng(w, "stateTax"));
        Map<String, Object> x = e.statutory.gstAdvance("1000", "G2", d("2026-06-01"), 10_001, true);
        assertEquals(1800, Data.lng(x, "tax")); assertEquals(Data.lng(x, "tax"), Data.lng(x, "centralTax") + Data.lng(x, "stateTax"));
        Map<String, Object> y = e.statutory.gstAdvance("1000", "G2", d("2026-06-01"), 10_000, false);
        assertEquals(1800, Data.lng(y, "integratedTax")); assertEquals(0, Data.lng(y, "centralTax"));
        Map<String, Object> adj = e.statutory.gstAdjust(3000, 1800);
        assertEquals(1200, Data.lng(adj, "payableOnInvoice")); assertEquals(0, Data.lng(adj, "advanceTaxUnadjusted"));
        assertEquals(500, Data.lng(e.statutory.gstAdjust(1000, 1500), "advanceTaxUnadjusted"));
    }

    @Test void interestByMonthAndByDayWithGraceAndFeeCap() {
        FiW3Env e = env();
        e.ref(FiW3Statutory.RULE, "I1", signed(rule("LATE_INTEREST", "rateBp", 100, "period", "MONTH", "monthConvention", "PART_IS_FULL", "feePerDayMinor", 50, "feeCapMinor", 400)));
        e.ref(FiW3Statutory.RULE, "I2", signed(rule("LATE_INTEREST", "rateBp", 100, "period", "MONTH", "monthConvention", "COMPLETE_ONLY")));
        e.ref(FiW3Statutory.RULE, "I3", signed(rule("LATE_INTEREST", "rateBp", 1000, "period", "YEAR_DAILY", "dayBasis", 365, "graceDays", 5)));
        Map<String, Object> a = e.statutory.lateInterest("1000", "I1", 100_000, d("2026-06-20"), d("2026-08-25"), true);
        assertEquals(3, Data.lng(a, "periods")); assertEquals(3000, Data.lng(a, "interest")); assertEquals(400, Data.lng(a, "lateFee"), "capped"); assertEquals(3400, Data.lng(a, "total"));
        assertEquals(2, Data.lng(e.statutory.lateInterest("1000", "I2", 100_000, d("2026-06-20"), d("2026-08-25"), false), "periods"));
        assertEquals(0, Data.lng(e.statutory.lateInterest("1000", "I1", 100_000, d("2026-06-20"), d("2026-06-20"), false), "interest"));
        Map<String, Object> c = e.statutory.lateInterest("1000", "I3", 3_650_000, d("2026-06-01"), d("2026-06-16"), false);
        assertEquals(10, Data.lng(c, "daysLate")); assertEquals(10_000, Data.lng(c, "interest"), "3,650,000 x 10 percent x 10 / 365");
        assertThrows(PlatformException.Invalid.class, () -> e.statutory.lateInterest("1000", "I1", 1, d("2026-06-20"), d("2026-06-19"), false));
    }

    @Test void remittanceWorkingsAndTheCertificateFlag() {
        FiW3Env e = env();
        e.ref(FiW3Statutory.RULE, "R1", signed(rule("REMITTANCE", "rateBp", 1000, "thresholdMinor", 50_000, "grossUp", true)));
        e.ref(FiW3Statutory.RULE, "R2", signed(rule("REMITTANCE", "rateBp", 1000, "thresholdMinor", 50_000)));
        Map<String, Object> g = e.statutory.remittance("1000", "R1", d("2026-06-01"), 90_000, "Acme GmbH", "DE", "P0000");
        assertEquals(10_000, Data.lng(g, "tax")); assertEquals(90_000, Data.lng(g, "netToBeneficiary")); assertEquals(100_000, Data.lng(g, "totalCostToPayer")); assertEquals(true, g.get("caCertificateRequired"));
        Map<String, Object> n = e.statutory.remittance("1000", "R2", d("2026-06-01"), 40_000, "Acme GmbH", "DE", null);
        assertEquals(4_000, Data.lng(n, "tax")); assertEquals(36_000, Data.lng(n, "netToBeneficiary")); assertEquals(false, n.get("caCertificateRequired"));
        assertThrows(PlatformException.Invalid.class, () -> e.statutory.remittance("1000", "R2", d("2026-06-01"), 40_000, "", "DE", null));
    }

    @Test void advanceAndDeferredTaxWorkings() {
        FiW3Env e = env();
        e.ref(FiW3Statutory.RULE, "A1", signed(rule("ADVANCE_TAX", "installments", "06-15:1500,09-15:4500,12-15:7500,03-15:10000")));
        e.ref(FiW3Statutory.RULE, "D1", signed(rule("DEFERRED_TAX", "rateBp", 2500)));
        Map<String, Object> a = e.statutory.advanceTax("1000", "A1", 2026, 1_000_000, 100_000, d("2026-10-01"));
        assertEquals(450_000, Data.lng(a, "dueByAsOf")); assertEquals(350_000, Data.lng(a, "shortfall"));
        assertEquals(4, ((List<?>) a.get("installments")).size()); assertEquals("2027-03-15", ((Map<?, ?>) ((List<?>) a.get("installments")).get(3)).get("dueDate"));
        Map<String, Object> t = e.statutory.deferredTax("1000", "D1", d("2027-03-31"), List.of(m("description", "Machinery", "kind", "ASSET", "carrying", 800_000, "taxBase", 600_000),
                m("description", "Provision", "kind", "LIABILITY", "carrying", 100_000, "taxBase", 0)));
        assertEquals(50_000, Data.lng(t, "deferredTaxLiability")); assertEquals(25_000, Data.lng(t, "deferredTaxAsset")); assertEquals(25_000, Data.lng(t, "net"));
        assertThrows(PlatformException.class, () -> e.statutory.deferredTax("1000", "D1", d("2027-03-31"), List.of(m("kind", "X"))));
    }

    @Test void aSavedWorkingIsHashedIdempotentAndLeavesTheLedgerAlone() {
        FiW3Env e = env();
        e.ref(FiW3Statutory.RULE, "G2", signed(rule("GST_ADVANCE", "rateBp", 1800)));
        var before = e.ledgerChain.get();
        Map<String, Object> w = e.statutory.gstAdvance("1000", "G2", d("2026-06-01"), 10_000, false);
        assertThrows(PlatformException.Invalid.class, () -> e.statutory.commit(w, e.user));
        w.put("reference", "ADV-1");
        Doc s = e.statutory.commit(w, e.user);
        assertEquals(s.number(), e.statutory.commit(w, e.user).number());
        assertEquals(64, Data.str(s.data(), "sha256").length());
        assertEquals(1, e.statutory.list("1000", "GST_ADVANCE").size());
        assertEquals(before, e.ledgerChain.get(), "no posting");
    }
}
