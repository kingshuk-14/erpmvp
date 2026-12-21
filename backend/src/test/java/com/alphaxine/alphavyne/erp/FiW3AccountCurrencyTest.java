package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiW3Currency;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.service.PostingControlService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-016 account currency: restriction at posting time (default off) and the balance by currency. */
class FiW3AccountCurrencyTest {
    static DraftLine dr(String a, long x, String cur, String rate) { return new DraftLine(a, x, 0L, null, cur, rate == null ? null : new BigDecimal(rate), null); }
    static DraftLine cr(String a, long x) { return new DraftLine(a, 0L, x, null); }

    static Draft draft(String date, DraftLine... l) { return new Draft("1000", LocalDate.parse(date), EntryType.STANDARD, EntryScope.ALL, "t", "", List.of(l), null); }

    @Test void offByDefaultThenASingleCurrencyAccountRefusesOtherCurrenciesAndLocalOnlyRefusesForeign() {
        FiW3Env e = FiW3AssetsTest.env();
        e.fiEnv.controls.delegate = new PostingControlService(e.p.config(), e.p.records());
        e.ref(FiW3Currency.ACCOUNT_CURRENCY, "AC1", m("account", "160200", "mode", "SINGLE_CURRENCY", "currency", "USD"));
        e.ref(FiW3Currency.ACCOUNT_CURRENCY, "AC2", m("account", "160100", "mode", "LOCAL_ONLY"));
        e.fiEnv.ledger.post(draft("2026-11-19", dr("160200", 1000, null, null), cr("310100", 1000)), "t");   // off: rows are not read
        e.on(FiW3Currency.CFG_ACCOUNT_CURRENCY);
        String msg = assertThrows(LedgerException.class, () -> e.fiEnv.ledger.post(draft("2026-11-19", dr("160200", 1000, null, null), cr("310100", 1000)), "t")).getMessage();
        assertTrue(msg.contains("only in USD, not INR"), msg);
        e.fiEnv.rate("USD", "INR", "2026-11-01", "83.00");
        e.fiEnv.ledger.post(draft("2026-11-19", dr("160200", 1000, "USD", null), cr("310100", 83_000)), "t");
        assertTrue(assertThrows(LedgerException.class, () -> e.fiEnv.ledger.post(draft("2026-11-19", dr("160100", 1000, "USD", null), cr("310100", 83_000)), "t")).getMessage().contains("only in INR, not USD"));
        e.fiEnv.ledger.post(draft("2026-11-19", dr("160100", 500, null, null), cr("310100", 500)), "t");
        assertThrows(PlatformException.class, () -> e.ref(FiW3Currency.ACCOUNT_CURRENCY, "BAD", m("account", "160200", "mode", "SINGLE_CURRENCY")));
        assertThrows(PlatformException.class, () -> e.ref(FiW3Currency.ACCOUNT_CURRENCY, "BAD2", m("account", "16", "mode", "LOCAL_ONLY")));
    }

    @Test void theBalanceByCurrencyListsBreachesOfASettingAddedLate() {
        FiW3Env e = FiW3AssetsTest.env();
        e.fiEnv.rate("USD", "INR", "2026-11-01", "83.00");
        e.fiEnv.ledger.post(draft("2026-11-19", dr("160200", 1000, "USD", null), cr("310100", 83_000)), "t");
        e.fiEnv.ledger.post(draft("2026-11-20", dr("160200", 2000, null, null), cr("310100", 2000)), "t");
        e.on(FiW3Currency.CFG_ACCOUNT_CURRENCY);
        e.ref(FiW3Currency.ACCOUNT_CURRENCY, "AC1", m("account", "160200", "mode", "SINGLE_CURRENCY", "currency", "USD"));
        Map<String, Object> r = e.translation.accountCurrencyBalances("1000", "160200", LocalDate.parse("2026-12-31"), a -> e.nl.accountCurrencySetting("1000", a));
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        assertEquals(2, rows.size());
        Map<String, Object> usd = rows.stream().filter(x -> "USD".equals(x.get("currency"))).findFirst().orElseThrow();
        assertEquals(1000L, Data.lng(usd, "transactionBalance")); assertEquals(83_000L, Data.lng(usd, "localBalance"));
        assertEquals(1, ((List<?>) r.get("breaches")).size(), "the INR posting breaks the USD-only setting");
    }
}
