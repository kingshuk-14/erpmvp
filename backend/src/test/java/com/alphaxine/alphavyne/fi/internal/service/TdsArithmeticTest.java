package com.alphaxine.alphavyne.fi.internal.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alphaxine.alphavyne.erp.ErpEnv;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** A-721: half-up rounding to one minor unit and the April tax year with its four quarters (driven by fi.tds.tax_year_start_month). The threshold rules are in TdsPayableTest / TdsReceivableTest. */
class TdsArithmeticTest {
    @Test
    void roundsHalfUpToOneMinorUnit() {
        assertEquals(11L, TdsService.deduct(1_050L, 100L, 1L), "10.5 rounds up");
        assertEquals(10L, TdsService.deduct(1_049L, 100L, 1L), "10.49 rounds down");
        assertEquals(1L, TdsService.deduct(5L, 1000L, 1L), "0.5 rounds up to 1");
        assertEquals(0L, TdsService.deduct(4L, 1000L, 1L), "0.4 rounds down");
        assertEquals(3L, TdsService.deduct(25L, 1_000L, 1L) , "2.5 rounds up to 3");
        assertEquals(0L, TdsService.deduct(0L, 1_000L, 1L));
        assertEquals(100L, TdsService.deduct(500L, 1_000L, 100L), "a configured unit of 100 minor units: 50 minor units is 0.5 of a unit and rounds half up to one unit");
    }

    @Test
    void theTaxYearStartsInAprilAndQuartersRunAprJunJulSepOctDecJanMar() {
        ErpEnv e = ErpEnv.inMemory();
        e.p.config().values.put("fi.tds.tax_year_start_month", 4L);
        TdsService t = e.tdsService;
        assertEquals("2026-27", t.taxYear("1000", LocalDate.of(2026, 4, 1)));
        assertEquals("2025-26", t.taxYear("1000", LocalDate.of(2026, 3, 31)), "31 March belongs to the year that started the previous April");
        assertEquals("Q1", t.quarter("1000", LocalDate.of(2026, 4, 1)));
        assertEquals("Q1", t.quarter("1000", LocalDate.of(2026, 6, 30)));
        assertEquals("Q2", t.quarter("1000", LocalDate.of(2026, 7, 1)));
        assertEquals("Q2", t.quarter("1000", LocalDate.of(2026, 9, 30)));
        assertEquals("Q3", t.quarter("1000", LocalDate.of(2026, 10, 1)));
        assertEquals("Q3", t.quarter("1000", LocalDate.of(2026, 12, 31)));
        assertEquals("Q4", t.quarter("1000", LocalDate.of(2027, 1, 1)));
        assertEquals("Q4", t.quarter("1000", LocalDate.of(2027, 3, 31)));
        assertEquals("2026-27", t.taxYear("1000", LocalDate.of(2027, 3, 31)));
        assertEquals(LocalDate.of(2026, 6, 30), t.quarterEnd("1000", LocalDate.of(2026, 5, 10)));
        assertEquals(LocalDate.of(2027, 3, 31), t.quarterEnd("1000", LocalDate.of(2027, 2, 1)));
    }
}
