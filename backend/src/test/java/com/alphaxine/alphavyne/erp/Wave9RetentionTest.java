package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.PsProjectToProfitTest.Fix;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A-32 (CA, 2026-12-08): retention as a separate receivable, advance reference on the balance invoice. Flag ps.billing.retention_receivable, default off. */
class Wave9RetentionTest {
    private static Doc plan(Fix f, Doc p, long advanceBp, long retentionBp, String releaseDate) {
        Map<String, Object> h = ErpEnv.m("project", p.number(), "contractValue", 1_000_000L, "advanceBp", advanceBp, "retentionBp", retentionBp);
        if (releaseDate != null) h.put("retentionReleaseDate", releaseDate);
        Doc pl = f.e.create("ps", PsDocTypes.BILLPLAN, h, List.of(PsProjectToProfitTest.ms("A", 4000, null), PsProjectToProfitTest.ms("B", 6000, null)));
        f.act("BILLPLAN", pl, "activate", Map.of());
        f.act("BILLPLAN", pl, "achieve", Map.of("line", 1L, "on", "2026-11-19", "evidence", "Sign-off (demo)"));
        return pl;
    }

    private static long bal(Fix f, String account) { return f.e.ledgerBalance.applyAsLong(account); }

    @Test void withTheFlagOffTheStageInvoiceIsPostedNetOfRetentionAsBefore() {
        Fix f = new Fix();
        Doc p = f.project();
        Doc pl = plan(f, p, 0, 1000, null);
        f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L));
        assertEquals(-360_000L, bal(f, "410100"), "revenue for the net after retention only");
        assertEquals(0L, bal(f, "150300"), "no retention receivable");
        assertEquals(360_000L, bal(f, "150100"));
    }

    @Test void withTheFlagOnRetentionIsASeparateReceivableAndRevenueIsTheWholeWork() {
        Fix f = new Fix();
        f.e.p.config().values.put("ps.billing.retention_receivable", true);
        Doc p = f.project();
        Doc pl = plan(f, p, 0, 1000, null);
        Doc s1 = f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L, "tax", 10_000L));
        assertEquals(360_000L, Data.lng(Data.lines(s1.data()).get(0), "net"));
        assertEquals(-400_000L, bal(f, "410100"), "revenue for the whole work done: retention is not netted against it");
        assertEquals(40_000L, bal(f, "150300"), "retention held as its own receivable");
        assertEquals(370_000L, bal(f, "150100"), "the customer receivable is the net plus the typed tax");
        // release: the retention moves to the customer receivable (a new invoice with its own due date); tax is carried then
        f.act("BILLPLAN", pl, "achieve", Map.of("line", 2L, "on", "2026-11-19", "evidence", "Handover (demo)"));
        f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 2L));
        assertEquals(100_000L, bal(f, "150300"));
        Doc rel = f.act("BILLPLAN", pl, "release_retention", Map.of("amount", 100_000L, "tax", 18_000L));
        assertEquals(100_000L, Data.lng(rel.data(), "retentionReleased"));
        assertEquals(0L, bal(f, "150300"), "released in full");
        assertEquals(-1_000_000L, bal(f, "410100"), "revenue unchanged by the release");
        assertEquals(370_000L + 540_000L + 118_000L, bal(f, "150100"));
    }

    @Test void theRetentionCannotBeInvoicedBeforeItsOwnReleaseDate() {
        Fix f = new Fix();
        f.e.p.config().values.put("ps.billing.retention_receivable", true);
        Doc p = f.project();
        Doc pl = plan(f, p, 0, 1000, "2027-01-31");
        f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L));
        f.act("BILLPLAN", pl, "achieve", Map.of("line", 2L, "on", "2026-11-19", "evidence", "Handover (demo)"));
        f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 2L));
        PlatformException.Invalid e = assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "release_retention", Map.of()));
        assertTrue(e.getMessage().contains("2027-01-31"), e.getMessage());
    }

    @Test void theBalanceInvoiceReferencesTheAdvanceAndTheAdvanceValueIsNotInvoicedTwice() {
        Fix f = new Fix();
        Doc p = f.project();
        Doc pl = plan(f, p, 2000, 0, null);
        Doc a = f.act("BILLPLAN", pl, "invoice_advance", Map.of("tax", 36_000L));
        @SuppressWarnings("unchecked") String advNo = (String) ((Map<String, Object>) ((List<Object>) a.data().get("invoices")).get(0)).get("number");
        assertNull(f.e.engine.get("sd", SdDocTypes.PROJBILL, advNo, f.e.user).data().get("advanceReference"), "the advance itself references nothing");
        Doc s1 = f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L));
        Map<String, Object> l1 = Data.lines(s1.data()).get(0);
        // gross 400,000 less 40 % of the 200,000 advance already invoiced and taxed on receipt = 320,000
        assertEquals(80_000L, Data.lng(l1, "recovery"));
        assertEquals(320_000L, Data.lng(l1, "net"), "the balance invoice is for the value after recovery");
        Doc stageDoc = f.e.engine.get("sd", SdDocTypes.PROJBILL, Data.str(l1, "invoice"), f.e.user);
        assertEquals(advNo, stageDoc.data().get("advanceReference"));
        assertEquals(200_000L + 320_000L, -bal(f, "410100"), "revenue: advance plus balance, the recovered 80,000 is not taken twice");
    }
}
