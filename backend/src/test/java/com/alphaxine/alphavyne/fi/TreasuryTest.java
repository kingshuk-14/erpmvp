package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.BankConnector;
import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiExt;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.internal.service.StubBankConnector;
import com.alphaxine.alphavyne.fi.internal.service.TreasuryService;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** FI-011: cash position from the configured cash accounts, weekly forecast from open items, warnings, bank adapter stub. */
class TreasuryTest {
    private final FiEnv env = new FiEnv().company("1000", "INR", null, 2026);
    private final InMemoryRecordStores stores = new InMemoryRecordStores();
    private final String cust = env.partner("CUSTOMER"), vendor = env.partner("VENDOR");

    private TreasuryService service(List<BankConnector> banks) {
        com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig cfg = new com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig();
        cfg.values.put("fi.ar.payment_terms_days", 30L);
        cfg.values.put("fi.ap.payment_terms_days", 30L);
        return new TreasuryService(stores, env.store, env.subledger, cfg, banks);
    }

    private void cashAccount(String account, long min) {
        stores.of("fi").insert(new Doc(0, "ref." + FiExt.TREASURY_ACCOUNT, account, null, "ACTIVE", null, null, null, 0, Map.of("companyCode", "1000", "minBalance", min), "t", Instant.now(), "t", Instant.now(), 0));
    }

    private void post(String event, String id, String partner, long amount, String date, String... comps) {
        List<PostingRequest.Item> items = new java.util.ArrayList<>();
        for (String c : comps) items.add(new PostingRequest.Item(c, amount));
        env.posting.post(new PostingRequest(event, "1000", LocalDate.parse(date), "INR", "sd", "SD_TEST", id, partner, null, null, Map.of(), items, List.of(), "t"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void cashPositionAndWeeklyForecastFromOpenItemsWithMinimumBalanceWarning() {
        post(BusinessEvents.CUSTOMER_RECEIPT, "R0", cust, 1_000_00, "2026-11-01", "AMOUNT");   // cash in: bank account is debited
        // find the account the receipt debited: it is the account with a debit balance that is not the receivable
        var bal = env.store.balances("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null);
        String bank = bal.entrySet().stream().filter(e -> e.getValue().debit() > 0 && e.getValue().credit() == 0).map(Map.Entry::getKey).findFirst().orElseThrow();
        cashAccount(bank, 50_000_00);
        post(BusinessEvents.SALES_BILLING, "B1", cust, 400_00, "2026-11-20", "GROSS", "NET");     // due 2026-12-20
        post(BusinessEvents.INVOICE_RECEIPT, "V1", vendor, 300_00, "2026-11-20", "NET", "GROSS"); // due 2026-12-20
        Map<String, Object> p = service(List.of(new StubBankConnector())).position("1000", LocalDate.parse("2026-11-26"), 8);
        assertEquals(true, p.get("configured"));
        assertEquals(1_000_00L, ((Number) p.get("cashPosition")).longValue());
        assertFalse((Boolean) p.get("bankLive"));
        List<Map<String, Object>> f = (List<Map<String, Object>>) p.get("forecast");
        assertEquals(8, f.size());
        Map<String, Object> w4 = f.get(3);   // 2026-12-17 .. 12-24 holds the due date 12-20
        assertEquals(400_00L, ((Number) w4.get("inflow")).longValue());
        assertEquals(300_00L, ((Number) w4.get("outflow")).longValue());
        assertEquals(1_100_00L, ((Number) f.get(7).get("closing")).longValue());
        assertEquals(8, ((List<String>) p.get("warnings")).size(), "closing 1,000-1,100 is below the 50,000 minimum every week");
        assertEquals("STUB (not connected)", p.get("bankConnection"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aLiveBankAdapterShowsTheBankBalanceNextToTheBookBalance() {
        post(BusinessEvents.CUSTOMER_RECEIPT, "R0", cust, 1_000_00, "2026-11-01", "AMOUNT");
        String bank = env.store.balances("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null).entrySet().stream().filter(e -> e.getValue().debit() > 0 && e.getValue().credit() == 0).map(Map.Entry::getKey).findFirst().orElseThrow();
        cashAccount(bank, 0);
        BankConnector live = new BankConnector() {
            public String name() { return "TEST BANK"; }
            public boolean live() { return true; }
            public Optional<BankBalance> balance(String c, String a, LocalDate d) { return Optional.of(new BankBalance(a, d, 1_050_00, "INR")); }
        };
        Map<String, Object> p = service(List.of(live)).position("1000", LocalDate.parse("2026-11-26"), 4);
        Map<String, Object> row = ((List<Map<String, Object>>) p.get("accounts")).get(0);
        assertEquals(1_050_00L, ((Number) row.get("bankBalance")).longValue());
        assertEquals(50_00L, ((Number) row.get("difference")).longValue());
        assertTrue(((List<?>) p.get("warnings")).isEmpty());
        assertEquals(false, service(List.of()).position("1000", LocalDate.parse("2026-11-26"), 4).get("bankLive"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void openCommitmentsAreForecastAtTheirDeliveryDatePlusTermsAndTheSwitchTurnsThemOff() {
        post(BusinessEvents.CUSTOMER_RECEIPT, "R0", cust, 1_000_00, "2026-11-01", "AMOUNT");
        String bank = env.store.balances("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null).entrySet().stream().filter(e -> e.getValue().debit() > 0 && e.getValue().credit() == 0).map(Map.Entry::getKey).findFirst().orElseThrow();
        cashAccount(bank, 0);
        com.alphaxine.alphavyne.fi.api.CashCommitments po = new com.alphaxine.alphavyne.fi.api.CashCommitments() {
            public String name() { return "Open purchase orders (test)"; }
            public List<Commitment> open(String c, LocalDate asOf) {
                return List.of(new Commitment("T", "PO-1", vendor, LocalDate.parse("2026-12-05"), 200_00, "OUT"), new Commitment("T", "SO-1", cust, LocalDate.parse("2026-11-20"), 100_00, "IN"),
                        new Commitment("T", "PO-FAR", vendor, LocalDate.parse("2027-06-01"), 999_00, "OUT"), new Commitment("T", "PO-ZERO", vendor, LocalDate.parse("2026-12-05"), 0, "OUT"));
            }
        };
        com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig cfg = new com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig();
        cfg.values.put("fi.ar.payment_terms_days", 30L); cfg.values.put("fi.ap.payment_terms_days", 30L); cfg.values.put("fi.treasury.include_commitments", true);
        TreasuryService t = new TreasuryService(stores, env.store, env.subledger, cfg, List.of(), List.of(po));
        Map<String, Object> p = t.position("1000", LocalDate.parse("2026-11-26"), 8);
        List<Map<String, Object>> f = (List<Map<String, Object>>) p.get("forecast");
        assertEquals(true, p.get("commitmentsIncluded"));
        assertEquals(100_00L, ((Number) f.get(3).get("commitmentInflow")).longValue(), "2026-11-20 + 30 days = 12-20, week 4");
        assertEquals(200_00L, ((Number) f.get(5).get("commitmentOutflow")).longValue(), "2026-12-05 + 30 days = 2027-01-04, week 6");
        assertEquals(1_000_00L + 100_00L - 200_00L, ((Number) f.get(7).get("closing")).longValue(), "closing includes the commitments; the far order is beyond the 8 weeks");
        Map<String, Object> src = ((List<Map<String, Object>>) p.get("commitments")).get(0);
        assertEquals(2L, ((Number) src.get("count")).longValue()); assertEquals(1L, ((Number) src.get("beyondHorizon")).longValue());
        cfg.values.put("fi.treasury.include_commitments", false);
        Map<String, Object> off = t.position("1000", LocalDate.parse("2026-11-26"), 8);
        assertEquals(false, off.get("commitmentsIncluded")); assertEquals(1_000_00L, ((Number) ((List<Map<String, Object>>) off.get("forecast")).get(7).get("closing")).longValue(), "switched off: as before");
    }
}
