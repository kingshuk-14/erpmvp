package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiExt;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.internal.service.IntercompanyService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-010: intercompany reconciliation, automated elimination per pair and currency, consolidated trial balance. */
class IntercompanyTest {
    private final FiEnv env = new FiEnv().company("1000", "INR", null, 2026).company("2000", "USD", "INR", 2026).rate("USD", "INR", "2026-01-01", "80");
    private final InMemoryRecordStores stores = new InMemoryRecordStores();
    private final IntercompanyService ic = new IntercompanyService(stores, env.subledger, env.store, env.fx);
    private final String bInA = env.partner("CUSTOMER"), aInB = env.partner("VENDOR");

    private void ref(String code, String company) {
        stores.of("fi").insert(new Doc(0, "ref." + FiExt.IC_PARTNER, code, null, "ACTIVE", null, null, null, 0, Map.of("companyCode", company), "t", Instant.now(), "t", Instant.now(), 0));
    }

    private void sell(long usd) {   // company 1000 bills company 2000 (receivable in USD)
        env.posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, "1000", LocalDate.parse("2026-11-10"), "USD", "sd", "SD_BILLING", "IC1", bInA, null, null, Map.of(),
                List.of(new PostingRequest.Item("GROSS", usd), new PostingRequest.Item("NET", usd)), List.of(), "sd"));
    }

    private void buy(long usd) {    // company 2000 books the matching payable
        env.posting.post(new PostingRequest(BusinessEvents.INVOICE_RECEIPT, "2000", LocalDate.parse("2026-11-10"), "USD", "mm", "MM_INV", "IC1", aInB, null, null, Map.of(),
                List.of(new PostingRequest.Item("NET", usd), new PostingRequest.Item("GROSS", usd)), List.of(), "mm"));
    }

    private Doc run() {
        Doc d = new Doc(0, FiExt.ICELIM, "IE-1", null, "DRAFT", null, null, null, 0, Map.of("companyCodes", "1000,2000", "asOf", "2026-11-30", "groupCurrency", "INR"), "t", Instant.now(), "t", Instant.now(), 0);
        return ic.onTransition(ic.beforeSave(d), "calculate");
    }

    @Test
    @SuppressWarnings("unchecked")
    void matchedIntercompanyBalancesAreEliminatedInGroupCurrencyAndTheConsolidationBalances() {
        ref(bInA, "2000"); ref(aInB, "1000");
        sell(100_00); buy(100_00);
        Doc d = run();
        List<Map<String, Object>> pairs = (List<Map<String, Object>>) d.data().get("pairs");
        assertEquals(1, pairs.size());
        assertEquals("MATCHED", pairs.get(0).get("status"));
        assertEquals(100_00L, ((Number) pairs.get(0).get("eliminated")).longValue());
        assertEquals(800_000L, ((Number) pairs.get(0).get("eliminatedGroup")).longValue(), "100.00 USD at 80 = 8,000.00 INR");
        List<Map<String, Object>> entries = (List<Map<String, Object>>) d.data().get("entries");
        assertEquals(2, entries.size());
        assertEquals(entries.get(0).get("amount"), entries.get(1).get("amount"));
        stores.of("fi").insert(d.withNumber("IE-1").withStatus("CALCULATED"));
        Map<String, Object> tb = ic.consolidatedTrialBalance("IE-1");
        assertEquals(true, tb.get("balanced"));
        assertEquals(true, tb.get("eliminationsBalanced"));
        // after elimination neither the intercompany receivable nor the payable remain on the consolidated trial balance
        for (Map<String, Object> row : (List<Map<String, Object>>) tb.get("rows")) {
            if (!"0".equals(String.valueOf(row.get("eliminations")))) assertEquals(0L, ((Number) row.get("debit")).longValue() + ((Number) row.get("credit")).longValue(), "the eliminated account is empty: " + row);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void aDifferenceIsReportedNotForcedAndOnlyTheMatchedAmountIsEliminated() {
        ref(bInA, "2000"); ref(aInB, "1000");
        sell(100_00); buy(90_00);
        Doc d = run();
        Map<String, Object> p = ((List<Map<String, Object>>) d.data().get("pairs")).get(0);
        assertEquals("DIFFERENCE", p.get("status"));
        assertEquals(90_00L, ((Number) p.get("eliminated")).longValue());
        assertEquals(10_00L, ((Number) p.get("difference")).longValue());
        assertEquals(1L, ((Number) d.data().get("unmatched")).longValue());
    }

    @Test
    void validationRefusesUnknownCompaniesAndAGroupCurrencyMismatch() {
        Doc bad = new Doc(0, FiExt.ICELIM, "IE-2", null, "DRAFT", null, null, null, 0, Map.of("companyCodes", "1000,9999", "asOf", "2026-11-30", "groupCurrency", "INR"), "t", Instant.now(), "t", Instant.now(), 0);
        assertThrows(PlatformException.Invalid.class, () -> ic.beforeSave(bad));
        Doc usd = bad.put("companyCodes", "1000,2000").put("groupCurrency", "USD");
        assertThrows(PlatformException.Invalid.class, () -> ic.beforeSave(usd));
        Doc ok = bad.put("companyCodes", "1000,2000");
        assertEquals(Boolean.TRUE, ic.onTransition(ic.beforeSave(ok), "calculate").data().get("noPartners"), "no intercompany partners configured: the run completes with nothing to eliminate (FI-010 pilot decision)");
        assertTrue(Data.str(ok.data(), "asOf") != null);
    }

    @Test
    @SuppressWarnings("unchecked")
    void theEngineRunsWithNoPartnerConfiguredAndSaysThereIsNothingToEliminate() {
        // FI-010 pilot decision: single entity, no partners configured; the run completes (built, not exercised), it does not fail
        sell(100_00); buy(100_00);
        Doc d = run();
        assertTrue(((List<Object>) d.data().get("pairs")).isEmpty()); assertTrue(((List<Object>) d.data().get("entries")).isEmpty());
        assertEquals(Boolean.TRUE, d.data().get("noPartners")); assertTrue(String.valueOf(d.data().get("note")).contains("not been exercised"));
        stores.of("fi").insert(d.withNumber("IE-1").withStatus("CALCULATED"));
        Map<String, Object> tb = ic.consolidatedTrialBalance("IE-1");
        assertEquals(Boolean.TRUE, tb.get("balanced")); assertEquals(Boolean.TRUE, tb.get("eliminationsBalanced"));
    }
}
