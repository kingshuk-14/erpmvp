package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiExt;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.internal.service.StubBankConnector;
import com.alphaxine.alphavyne.fi.internal.service.TreasuryService;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WP-06 (A-408): a foreign-currency bank account shows its balance in its own currency next to the company-currency balance; no revaluation is done. */
class Wave8FxBankTest {
    private final FiEnv env = new FiEnv().company("1000", "INR", null, 2026);
    private final InMemoryRecordStores stores = new InMemoryRecordStores();
    private final String cust = env.partner("CUSTOMER");

    @Test
    @SuppressWarnings("unchecked")
    void bankBalanceInUsdNextToTheInrBalance() {
        env.rate("USD", "INR", "2026-04-01", "80");
        env.posting.post(new PostingRequest(BusinessEvents.CUSTOMER_RECEIPT, "1000", LocalDate.parse("2026-11-01"), "USD", "fi", "FI_T", "R1", cust, null, null, Map.of(),
                List.of(new PostingRequest.Item("AMOUNT", 1_000_00)), List.of(), "t", new BigDecimal("83.5")));   // 1,000.00 USD at the typed rate 83.50
        env.posting.post(new PostingRequest(BusinessEvents.CUSTOMER_RECEIPT, "1000", LocalDate.parse("2026-11-02"), "INR", "fi", "FI_T", "R2", cust, null, null, Map.of(),
                List.of(new PostingRequest.Item("AMOUNT", 500_00)), List.of(), "t"));   // an INR receipt into the same account must not count in USD
        String bank = env.store.balances("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null).entrySet().stream().filter(e -> e.getValue().debit() > 0 && e.getValue().credit() == 0).map(Map.Entry::getKey).findFirst().orElseThrow();
        stores.of("fi").insert(new Doc(0, "ref." + FiExt.TREASURY_ACCOUNT, bank, null, "ACTIVE", null, null, null, 0, Map.of("companyCode", "1000", "currency", "USD"), "t", Instant.now(), "t", Instant.now(), 0));
        com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig cfg = new com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig();
        Map<String, Object> p = new TreasuryService(stores, env.store, env.subledger, cfg, List.of(new StubBankConnector())).position("1000", LocalDate.parse("2026-11-26"), 1);
        Map<String, Object> row = ((List<Map<String, Object>>) p.get("accounts")).get(0);
        assertEquals(1_000_00L * 835 / 10 + 500_00L, ((Number) row.get("bookBalance")).longValue(), "company-currency balance: 83,500.00 + 500.00 INR");
        assertEquals("USD", row.get("currency"));
        assertEquals(1_000_00L, ((Number) row.get("bookBalanceTxn")).longValue(), "transaction-currency balance counts only the USD lines");
    }

    @Test
    @SuppressWarnings("unchecked")
    void anInrAccountHasNoTransactionCurrencyBalance() {
        env.posting.post(new PostingRequest(BusinessEvents.CUSTOMER_RECEIPT, "1000", LocalDate.parse("2026-11-02"), "INR", "fi", "FI_T", "R2", cust, null, null, Map.of(),
                List.of(new PostingRequest.Item("AMOUNT", 500_00)), List.of(), "t"));
        String bank = env.store.balances("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null).entrySet().stream().filter(e -> e.getValue().debit() > 0 && e.getValue().credit() == 0).map(Map.Entry::getKey).findFirst().orElseThrow();
        stores.of("fi").insert(new Doc(0, "ref." + FiExt.TREASURY_ACCOUNT, bank, null, "ACTIVE", null, null, null, 0, Map.of("companyCode", "1000"), "t", Instant.now(), "t", Instant.now(), 0));
        Map<String, Object> p = new TreasuryService(stores, env.store, env.subledger, new com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig(), List.of()).position("1000", LocalDate.parse("2026-11-26"), 1);
        assertFalse(((List<Map<String, Object>>) p.get("accounts")).get(0).containsKey("bookBalanceTxn"));
    }
}
