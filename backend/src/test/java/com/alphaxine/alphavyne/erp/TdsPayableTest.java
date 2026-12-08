package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * WP-03: TDS payable on vendor payments, over the real purchase-to-pay flow (in-memory stores). Codes, rates and thresholds are synthetic TEST data, none statutory. Passes on the stand-in harness; not run under Maven/Spring.
 */
class TdsPayableTest {
    static final class T {
        final ErpEnv e = ErpEnv.inMemory();
        final String vendor = e.partner("VENDOR"), goods, po;

        T(boolean enabled, long aggregate, Object panAvailable) {
            e.p.config().values.put("fi.ap.payment_terms_days", 30L);
            e.p.config().values.put("fi.tds.payable_enabled", enabled);
            goods = e.material("Widget", "EA");
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            Doc p = e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 1_000L)));
            e.act("mm", MmDocTypes.PO, p.number(), "release", e.user);
            po = p.number();
            Doc gr = e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po, "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 100L)));
            e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
            e.refs.create("fi", FiTds.TDSCODE, new ReferenceService.Change("P-CODE", true, ErpEnv.m("name", "Synthetic payable test code", "itAct2025Ref", "TEST/PAY", "natureCode", "TN1", "rateBp", 1000L, "thresholdSingleMinor", 0L, "thresholdAggregateMinor", aggregate,
                    "thresholdBasis", aggregate == 0 ? "ANY" : "AGGREGATE", "baseRule", "EX_GST", "effectiveFrom", "2026-01-01", "signOffName", "Test CA", "signOffDate", "2026-01-02")), e.user);
            Map<String, Object> party = ErpEnv.m("companyCode", "1000", "party", vendor, "direction", FiTds.PAYABLE, "tdsCode", "P-CODE", "validFrom", "2026-01-01", "pan", "TESTPAN01");
            if (panAvailable != null) party.put("panAvailable", panAvailable);
            e.refs.create("fi", FiTds.TDSPARTY, new ReferenceService.Change("PV-1", true, party), e.user);
        }

        Doc invoice(String no, long qty, long tax) {
            Doc iv = e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po, "vendor", vendor, "invoiceNumber", no, "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", qty * 1_000L + tax),
                    List.of(ErpEnv.m("poLine", 1L, "qty", qty, "unitPrice", 1_000L, "taxAmount", tax)));
            return e.act("mm", MmDocTypes.IV, iv.number(), "post", e.user);
        }

        Doc proposeRun() {
            Doc r = e.create("fi", FiDocTypes.PAYRUN, ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-12-19"), null);
            return e.act("fi", FiDocTypes.PAYRUN, r.number(), "propose", e.user);
        }

        Doc pay() { Doc r = proposeRun(); return e.act("fi", FiDocTypes.PAYRUN, r.number(), "post", e.user); }

        long bal(String account) { return e.ledgerBalance.applyAsLong(account); }

        List<Doc> entries() { return e.p.records().of("fi").list(RecordStore.Query.of(FiTds.TDSENTRY).company("1000").limit(100)); }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> first(Doc run, String key) { return ((List<Map<String, Object>>) run.data().get(key)).get(0); }

    @Test
    void flagOffLeavesTheLedgerIdenticalToAnEnvironmentWhereTheFeatureNeverExisted() {
        T off = new T(false, 0, true);
        off.invoice("V-1", 10, 1_800L);
        Doc run = off.pay();
        assertEquals(0L, Data.lng(first(run, "paid"), "tdsMinor"));
        assertEquals(0L, off.bal("230400"));
        // reference run: nothing about TDS configured at all
        ErpEnv plain = ErpEnv.inMemory();
        String vendor = plain.partner("VENDOR"), goods = plain.material("Widget", "EA");
        plain.p.config().values.put("fi.ap.payment_terms_days", 30L);
        plain.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), plain.user);
        plain.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
        Doc p = plain.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 1_000L)));
        plain.act("mm", MmDocTypes.PO, p.number(), "release", plain.user);
        Doc gr = plain.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", p.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 100L)));
        plain.act("mm", MmDocTypes.GR, gr.number(), "post", plain.user);
        Doc iv = plain.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", p.number(), "vendor", vendor, "invoiceNumber", "V-1", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 11_800L),
                List.of(ErpEnv.m("poLine", 1L, "qty", 10L, "unitPrice", 1_000L, "taxAmount", 1_800L)));
        plain.act("mm", MmDocTypes.IV, iv.number(), "post", plain.user);
        Doc r = plain.create("fi", FiDocTypes.PAYRUN, ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-12-19"), null);
        plain.act("fi", FiDocTypes.PAYRUN, plain.act("fi", FiDocTypes.PAYRUN, r.number(), "propose", plain.user).number(), "post", plain.user);
        // the partner numbers can differ between environments only by the same sequence, so the chains are comparable entry for entry
        assertEquals(plain.ledgerChain.get(), off.e.ledgerChain.get(), "entry numbers, hashes and totals are identical with fi.tds.payable_enabled off");
        assertTrue(off.e.ledgerChain.get().size() >= 2);
    }

    @Test
    void nothingIsWithheldAtInvoicePostingOnlyAtThePaymentAndThePostingBalances() {
        T t = new T(true, 0, true);
        t.invoice("V-1", 10, 1_800L);   // net 10,000, tax 1,800
        assertEquals(0L, t.bal("230400"), "an unpaid invoice creates no TDS liability");
        Doc run = t.proposeRun();
        Map<String, Object> p = first(run, "payments");
        assertEquals(1_000L, Data.lng(p, "tds"), "10 percent of the base without the separately shown tax");
        assertEquals(11_800L - 1_000L, Data.lng(p, "bank"));
        assertEquals(11_800L, run.amount(), "approval chains see the gross payment");
        assertEquals(0L, t.bal("230400"), "a proposal posts nothing");
        Doc posted = t.e.act("fi", FiDocTypes.PAYRUN, run.number(), "post", t.e.user);
        assertEquals(-1_000L, t.bal("230400"), "Cr TDS payable");
        assertEquals(1, t.entries().size());
        assertEquals(1_000L, Data.lng(t.entries().get(0).data(), "deductedMinor"));
        assertEquals("PAYABLE", t.entries().get(0).data().get("direction"));
        assertEquals("Q3", t.entries().get(0).data().get("quarter"));
        assertEquals(1_000L, Data.lng(first(posted, "paid"), "tdsMinor"));
        assertEquals(0L, t.bal("220100"), "the payable is cleared in full: Dr AP gross");
    }

    @Test
    void theThresholdIsCrossedAtThePaymentWhichCrossesItAndTheWholePaymentIsWithheld() {
        T t = new T(true, 25_000L, true);
        t.invoice("V-1", 10, 0L); t.pay();
        t.invoice("V-2", 10, 0L); t.pay();
        assertEquals(0L, t.bal("230400"), "two payments of 10,000 stay below the 25,000 aggregate");
        t.invoice("V-3", 10, 0L);
        Doc run = t.proposeRun();
        assertEquals(1_000L, Data.lng(first(run, "payments"), "tds"), "the third payment crosses the aggregate: the whole payment is withheld");
        t.e.act("fi", FiDocTypes.PAYRUN, run.number(), "post", t.e.user);
        assertEquals(-1_000L, t.bal("230400"));
        var pos = t.e.tdsService.positions("1000", "2026-27", t.vendor);
        assertEquals(30_000L, pos.get(0).ytdBaseMinor());
    }

    @Test
    void twoInvoicesOnePaymentWithholdOnTheSumOfTheirBases() {
        T t = new T(true, 0, true);
        t.invoice("V-1", 10, 1_800L); t.invoice("V-2", 20, 3_600L);
        Doc run = t.proposeRun();
        assertEquals(1, ((List<?>) run.data().get("payments")).size());
        assertEquals(3_000L, Data.lng(first(run, "payments"), "tds"), "10 percent of 30,000 net");
        t.e.act("fi", FiDocTypes.PAYRUN, run.number(), "post", t.e.user);
        assertEquals(1, t.entries().size(), "one entry per deduction");
    }

    @Test
    void aValidCertificateLowersTheRate() {
        T t = new T(true, 0, true);
        t.e.refs.create("fi", FiTds.TDSCERT, new ReferenceService.Change("PC-1", true, ErpEnv.m("companyCode", "1000", "party", t.vendor, "direction", FiTds.PAYABLE, "tdsCode", "P-CODE", "certificateNumber", "C-1", "validFrom", "2026-01-01", "validTo", "2027-03-31", "rateBp", 200L)), t.e.user);
        t.invoice("V-1", 10, 0L);
        Doc run = t.proposeRun();
        assertEquals(200L, Data.lng(first(run, "payments"), "tds"), "2 percent of 10,000 instead of 10 percent");
    }

    @Test
    void aPayeeWithoutPanGetsTheConfiguredRateOrIsRefusedNeverTheNormalRate() {
        T t = new T(true, 0, false);
        t.invoice("V-1", 10, 0L);
        Doc r = t.e.create("fi", FiDocTypes.PAYRUN, ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-12-19"), null);
        String msg = assertThrows(PlatformException.Invalid.class, () -> t.e.act("fi", FiDocTypes.PAYRUN, r.number(), "propose", t.e.user)).getMessage();
        assertTrue(msg.contains("Nothing to pay"), "refused, not paid at the normal rate: " + msg);
        assertTrue(String.valueOf(t.e.p.records().of("fi").list(RecordStore.Query.of(FiTds.TDSEXC).company("1000").limit(10)).get(0).data().get("note")).contains("higher_rate_no_pan_bp"));
        assertEquals(0L, t.bal("160200"), "no payment posted");
        assertEquals(1, t.e.p.records().of("fi").list(RecordStore.Query.of(FiTds.TDSEXC).company("1000").limit(10)).size(), "an exception was raised");
        t.e.p.config().values.put("fi.tds.higher_rate_no_pan_bp", 2000L);
        Doc run = t.proposeRun();
        assertEquals(2_000L, Data.lng(first(run, "payments"), "tds"), "the configured rate applies");
    }

    @Test
    void aCounterThatMovedAfterTheProposalMakesPostingRefuseInsteadOfWithholdingADifferentAmount() {
        T t = new T(true, 25_000L, true);
        t.invoice("V-1", 10, 0L);
        Doc run = t.proposeRun();
        assertEquals(0L, Data.lng(first(run, "payments"), "tds"), "below the threshold at the proposal");
        t.e.tdsService.lock("1000", t.vendor, FiTds.PAYABLE, "P-CODE", "2026-27");
        t.e.tdsService.record("1000", t.vendor, FiTds.PAYABLE, "P-CODE", "2026-27", 20_000L, 0, 0);   // another run paid meanwhile
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> t.e.act("fi", FiDocTypes.PAYRUN, run.number(), "post", t.e.user)).getMessage().contains("changed since the proposal"));
        assertEquals(0L, t.bal("160200"), "nothing was posted");
    }

    @Test
    void anUnrecordedPanStatusIsRefused() {
        T t = new T(true, 0, null);
        t.invoice("V-1", 10, 0L);
        Doc r = t.e.create("fi", FiDocTypes.PAYRUN, ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-12-19"), null);
        assertThrows(PlatformException.Invalid.class, () -> t.e.act("fi", FiDocTypes.PAYRUN, r.number(), "propose", t.e.user));
    }

    @Test
    void aChallanCannotExceedTheOpenPayableAndMapsToTheEntriesItDischarges() {
        T t = new T(true, 0, true);
        t.invoice("V-1", 10, 0L); t.pay();    // 1,000
        t.invoice("V-2", 20, 0L); t.pay();    // 2,000
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "tdsCode", "P-CODE", "taxYear", "2026-27", "quarter", "Q3", "challanNo", "CH-1", "bsrCode", "0000001", "depositDate", "2026-12-20", "currency", "INR");
        h.put("amountMinor", 3_001L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> t.e.create("fi", FiTds.TDSCHALLAN, h, null)).getMessage().contains("exceeds the open payable 3000"));
        h.put("amountMinor", 1_500L);
        Doc half = t.e.create("fi", FiTds.TDSCHALLAN, h, null);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> t.e.act("fi", FiTds.TDSCHALLAN, half.number(), "deposit", t.e.user)).getMessage().contains("whole entries"));
        t.e.act("fi", FiTds.TDSCHALLAN, half.number(), "cancel", t.e.user);
        h.put("amountMinor", 1_000L); h.put("challanNo", "CH-2");
        Doc c = t.e.create("fi", FiTds.TDSCHALLAN, h, null);
        Doc dep = t.e.act("fi", FiTds.TDSCHALLAN, c.number(), "deposit", t.e.user);
        assertEquals("DEPOSITED", dep.status());
        assertEquals(-2_000L, t.bal("230400"), "the deposit discharged 1,000 of the 3,000 liability");
        assertEquals(2_000L, t.e.tdsPayable.openPayable("1000", "P-CODE", "2026-27", "Q3"));
        assertEquals(1, t.entries().stream().filter(e -> c.number().equals(e.data().get("challan"))).count());
        assertEquals("TEST/PAY", dep.data().get("sectionCode"));
        // the remaining 2,000 can go in one challan, never 2,001
        h.put("amountMinor", 2_001L); h.put("challanNo", "CH-3");
        assertThrows(PlatformException.Invalid.class, () -> t.e.create("fi", FiTds.TDSCHALLAN, h, null));
    }

    @Test
    void reversingAPaymentRunReversesTheWithholdingAndGivesTheCounterBack() {
        T t = new T(true, 0, true);
        t.invoice("V-1", 10, 1_800L);
        Doc posted = t.pay();
        assertEquals(-1_000L, t.bal("230400"));
        assertThrows(PlatformException.class, () -> t.e.engine.transition("fi", FiDocTypes.PAYRUN, posted.number(), "reverse", Map.of(), t.e.user), "a reason is required");
        Doc rev = t.e.engine.transition("fi", FiDocTypes.PAYRUN, posted.number(), "reverse", Map.of("reason", "paid the wrong run"), t.e.user);
        assertEquals("REVERSED", rev.status());
        assertEquals(0L, t.bal("230400"));
        assertEquals("REVERSED", t.entries().get(0).status());
        var pos = t.e.tdsService.positions("1000", "2026-27", t.vendor);
        assertTrue(pos.isEmpty() || (pos.get(0).ytdBaseMinor() == 0 && pos.get(0).ytdDeductedMinor() == 0));
        assertEquals(11_800L, t.proposeRun().amount(), "the invoice is open again and the next proposal pays it");
    }

    @Test
    void aRunWhoseWithholdingWasDepositedCannotBeReversed() {
        T t = new T(true, 0, true);
        t.invoice("V-1", 10, 0L);
        Doc posted = t.pay();
        Doc c = t.e.create("fi", FiTds.TDSCHALLAN, ErpEnv.m("companyCode", "1000", "tdsCode", "P-CODE", "taxYear", "2026-27", "quarter", "Q3", "challanNo", "CH-9", "bsrCode", "0000009", "depositDate", "2026-12-20", "currency", "INR", "amountMinor", 1_000L), null);
        t.e.act("fi", FiTds.TDSCHALLAN, c.number(), "deposit", t.e.user);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> t.e.engine.transition("fi", FiDocTypes.PAYRUN, posted.number(), "reverse", Map.of("reason", "x"), t.e.user)).getMessage().contains("deposited"));
    }

    @Test
    void theExtractIsLabelledAndOneRowPerEntry() {
        T t = new T(true, 0, true);
        t.invoice("V-1", 10, 0L); t.pay();
        String csv = t.e.tdsPayable.extractCsv("1000", "2026-27", "Q3");
        String[] lines = csv.split("\n");
        assertEquals(2, lines.length);
        assertTrue(lines[0].startsWith("entry,deductee,pan,tds_code,section,nature_code,tax_year,quarter"));
        assertTrue(lines[1].contains("TESTPAN01") && lines[1].contains("TEST/PAY") && lines[1].contains(",1000,"), lines[1]);
        assertEquals("data extract for your filing tool", com.alphaxine.alphavyne.fi.internal.service.TdsPayableService.EXTRACT_LABEL);
        assertFalse(t.e.tdsPayable.extractCsv("1000", "2026-27", "Q1").contains("TEST/PAY"));
    }
}
