package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiW3Currency;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-142 currency translation report and the cumulative translation adjustment. */
class FiW3CurrencyTest {
    private static void rate(FiW3Env e, String type, String rate) { e.fiEnv.masterData.createRate(new MasterDataService.RateRequest("INR", "USD", type, LocalDate.parse("2026-04-01"), new BigDecimal(rate)), "t"); }

    @Test void theReportIsRefusedUntilSwitchedOnAndEveryRateTypeIsConfigured() {
        FiW3Env e = FiW3AssetsTest.env();
        FiW3AssetsTest.asset(e, "IT", "2026-04-10", 1_200_000);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.translation.translate("1000", "USD", LocalDate.parse("2026-06-30"))).getMessage().contains("switched off"));
        e.on(FiW3Currency.CFG_TRANSLATION);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.translation.translate("1000", "USD", LocalDate.parse("2026-06-30"))).getMessage().contains("rate type"));
        e.p.config().values.put(FiW3Currency.CFG_CLOSING_TYPE, "CLOS"); e.p.config().values.put(FiW3Currency.CFG_AVERAGE_TYPE, "AVG"); e.p.config().values.put(FiW3Currency.CFG_HISTORICAL_TYPE, "HIST");
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.translation.translate("1000", "USD", LocalDate.parse("2026-06-30"))).getMessage().contains("No exchange rate"));
    }

    @Test void balanceSheetAtClosingIncomeAtAverageAndTheDifferenceIsTheAdjustment() {
        FiW3Env e = FiW3AssetsTest.env();
        e.on(FiW3Currency.CFG_TRANSLATION);
        e.p.config().values.put(FiW3Currency.CFG_CLOSING_TYPE, "CLOS"); e.p.config().values.put(FiW3Currency.CFG_AVERAGE_TYPE, "AVG"); e.p.config().values.put(FiW3Currency.CFG_HISTORICAL_TYPE, "HIST");
        FiW3AssetsTest.asset(e, "IT", "2026-04-10", 1_200_000);
        e.run("2026-06", "2026-06-30");
        rate(e, "CLOS", "0.0120"); rate(e, "AVG", "0.0125"); rate(e, "HIST", "0.0130");
        Map<String, Object> r = e.translation.translate("1000", "USD", LocalDate.parse("2026-06-30"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        assertTrue(rows.size() >= 3);
        long sum = rows.stream().mapToLong(x -> Data.lng(x, "translated")).sum();
        assertEquals(-sum, Data.lng(r, "cumulativeTranslationAdjustment"));
        Map<String, Object> exp = rows.stream().filter(x -> "540100".equals(x.get("account"))).findFirst().orElseThrow();
        assertEquals("AVG", exp.get("rateType"));
        assertEquals(3_750L, Data.lng(exp, "translated"), "3,000.00 INR x 0.0125 = 37.50 USD");
        assertEquals(0L, Data.lng(r, "localBalance"));
    }
}
