package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiExt;
import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.internal.service.IntercompanyReconService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-052: intercompany reconciliation at document level: matched pairs, the documents that make a difference, and the recorded explanation. */
class IntercompanyReconTest {
    private final FiEnv env = new FiEnv().company("1000", "INR", null, 2026).company("2000", "USD", "INR", 2026).rate("USD", "INR", "2026-01-01", "80");
    private final InMemoryRecordStores stores = new InMemoryRecordStores();
    private final IntercompanyReconService svc = new IntercompanyReconService(stores, env.subledger);
    private final String bInA = env.partner("CUSTOMER"), aInB = env.partner("VENDOR");

    private void ref(String kind, String code, Map<String, Object> data) { stores.of("fi").insert(new Doc(0, "ref." + kind, code, null, "ACTIVE", null, null, null, 0, data, "t", Instant.now(), "t", Instant.now(), 0)); }

    private void sell(String doc, String date, long usd) {
        env.posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, "1000", LocalDate.parse(date), "USD", "sd", "SD_BILLING", doc, bInA, null, null, Map.of(), List.of(new PostingRequest.Item("GROSS", usd), new PostingRequest.Item("NET", usd)), List.of(), "sd"));
    }

    private void buy(String doc, String date, long usd) {
        env.posting.post(new PostingRequest(BusinessEvents.INVOICE_RECEIPT, "2000", LocalDate.parse(date), "USD", "mm", "MM_INV", doc, aInB, null, null, Map.of(), List.of(new PostingRequest.Item("NET", usd), new PostingRequest.Item("GROSS", usd)), List.of(), "mm"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void matchedDocumentsPairUpAndTheLeftOversAreListedWithTheirExplanation() {
        ref(FiExt.IC_PARTNER, bInA, Map.of("companyCode", "2000")); ref(FiExt.IC_PARTNER, aInB, Map.of("companyCode", "1000"));
        sell("S1", "2026-11-05", 100_00); sell("S2", "2026-11-06", 40_00); buy("P1", "2026-11-05", 100_00); buy("P2", "2026-11-07", 25_00);
        Map<String, Object> r = svc.reconcile("1000", "2000", LocalDate.parse("2026-11-30"));
        assertEquals(1L, r.get("matchedCount"));
        assertEquals(2L, r.get("unmatchedCount"));
        assertEquals(2L, r.get("withoutExplanation"));
        assertEquals(false, r.get("reconciled"));
        List<Map<String, Object>> un = (List<Map<String, Object>>) r.get("unmatched");
        Map<String, Object> rec = un.stream().filter(x -> "RECEIVABLE".equals(x.get("side"))).findFirst().orElseThrow();
        assertEquals(40_00L, rec.get("amount"));
        assertEquals("NONE", rec.get("resolution"));
        ref(FiW1.IC_RESOLUTION, "R1", Map.of("companyCode", "1000", "document", String.valueOf(rec.get("document")), "status", "EXPLAINED", "note", "invoice in transit"));
        Map<String, Object> after = svc.reconcile("1000", "2000", LocalDate.parse("2026-11-30"));
        assertEquals(1L, after.get("withoutExplanation"));
        assertTrue(((List<Map<String, Object>>) after.get("unmatched")).stream().anyMatch(x -> "EXPLAINED".equals(x.get("resolution")) && "invoice in transit".equals(x.get("note"))));
        assertEquals(0L, svc.reconcile("1000", "2000", LocalDate.parse("2026-11-01")).get("unmatchedCount"), "items after the date are left out");
        assertThrows(PlatformException.Invalid.class, () -> svc.reconcile("1000", "1000", LocalDate.parse("2026-11-30")));
    }

    @Test void withoutPartnersTheReportSaysThereIsNothingToReconcile() {
        assertEquals(true, svc.reconcile("1000", "2000", LocalDate.parse("2026-11-30")).get("noPartners"));
    }
}
