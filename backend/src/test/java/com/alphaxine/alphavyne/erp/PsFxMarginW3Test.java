package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.PsProjectToProfitTest.Fix;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW3;
import com.alphaxine.alphavyne.ps.internal.service.PsFxMarginService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PS-031: the project result in a second currency, at document-date and report-date rates; a missing rate is reported, never guessed. */
class PsFxMarginW3Test {
    @Test void theResultIsShownInUsdAtHistoricalAndClosingRatesAndAMissingRateMakesItIncomplete() {
        Fix f = new Fix();
        Doc p = f.project();
        Doc pl = f.e.create("ps", PsDocTypes.BILLPLAN, ErpEnv.m("project", p.number(), "contractValue", 1_000_000L), List.of(PsProjectToProfitTest.ms("A", 4000, null), PsProjectToProfitTest.ms("B", 6000, null)));
        f.act("BILLPLAN", pl, "activate", Map.of());
        f.act("BILLPLAN", pl, "achieve", Map.of("line", 1L, "on", "2026-11-19", "evidence", "Sign-off (demo)"));
        f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L));
        f.book(p, "1.1", 100_000L, "2026-11-10");
        PsFxMarginService svc = new PsFxMarginService(f.e.p.records(), f.e.p.config(), f.e.projectBilling, f.e.p.md(), f.e.p.md());
        LocalDate today = LocalDate.parse("2026-11-30");
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> svc.report(p.number(), "USD", null, today)).getMessage().contains(PsW3.CFG_FX_MARGIN));
        f.e.p.config().values.put(PsW3.CFG_FX_MARGIN, true);
        Map<String, Object> none = svc.report(p.number(), "USD", null, today);
        assertFalse((Boolean) none.get("complete"), "no rate at all: incomplete, nothing guessed");
        assertEquals(300_000L, Data.lng(none, "result"));
        assertFalse(none.containsKey("resultHistorical"));
        f.e.p.md().createRate(new MasterDataService.RateRequest("USD", "INR", null, LocalDate.parse("2026-11-01"), new BigDecimal("80")), "test");
        f.e.p.md().createRate(new MasterDataService.RateRequest("USD", "INR", null, LocalDate.parse("2026-11-19"), new BigDecimal("82")), "test");
        Map<String, Object> r = svc.report(p.number(), "USD", null, today);
        assertTrue((Boolean) r.get("complete"));
        assertEquals(400_000L, Data.lng(r, "invoiced"));
        assertEquals(4_878L, Data.lng(r, "invoicedHistorical"), "4000.00 INR at 1/82");
        assertEquals(1_250L, Data.lng(r, "costHistorical"), "1000.00 INR at 1/80");
        assertEquals(4_878L - 1_250L, Data.lng(r, "resultHistorical"));
        assertEquals(4_878L - 1_220L, Data.lng(r, "resultClosing"), "cost at the report-date rate 1/82");
        assertEquals(30L, Data.lng(r, "exchangeEffect"));
        assertThrows(PlatformException.Invalid.class, () -> svc.report(p.number(), "XXX", null, today));
    }
}
