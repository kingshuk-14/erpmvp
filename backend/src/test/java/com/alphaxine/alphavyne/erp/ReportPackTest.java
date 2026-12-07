package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.service.ReportPackService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-012: country report packs are configuration only; they assemble the existing statements per framework with optional comparatives. */
class ReportPackTest {
    private final FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
    private final ErpEnv.Parts parts = ErpEnv.inMemoryParts(fi);
    private final ErpEnv e = new ErpEnv(parts);
    private final ReportPackService packs = new ReportPackService(parts.records(), fi.reports);

    private void pack(String code, Map<String, Object> data) { e.refs.create("fi", FiDocTypes.REPORT_PACK, new ReferenceService.Change(code, true, data), e.user); }

    @Test void packsAreScopedToCompaniesAndRunTheConfiguredStatements() {
        pack("P-IN", Map.of("name", "Local pack", "country", "IN", "framework", "IND_AS", "statements", "INCOME_STATEMENT,BALANCE_SHEET", "comparative", "YES"));
        pack("P-US", Map.of("name", "Group pack", "country", "US", "framework", "US_GAAP", "statements", "CASH_FLOW", "comparative", "NO", "companyCodes", "2000"));
        assertEquals(1, packs.packs("1000").size());
        assertEquals("P-IN", packs.packs("1000").get(0).code());
        ReportPackService.PackRun r = packs.run("1000", "P-IN", LocalDate.parse("2026-04-01"), LocalDate.parse("2027-03-31"));
        assertNotNull(r.incomeStatement());
        assertNotNull(r.balanceSheet());
        assertNull(r.cashFlow());
        assertEquals("INR", r.currency());
        assertTrue(packs.csv(r).startsWith("statement,line,amount,prior"));
        assertThrows(PlatformException.Conflict.class, () -> packs.run("1000", "P-US", LocalDate.parse("2026-04-01"), LocalDate.parse("2027-03-31")));
        assertThrows(PlatformException.NotFound.class, () -> packs.run("1000", "NOPE", LocalDate.parse("2026-04-01"), LocalDate.parse("2027-03-31")));
    }

    @Test void anUnknownStatementIsRefusedWhenTheReportRuns() {
        pack("P-X", Map.of("name", "Bad", "country", "IN", "framework", "IND_AS", "statements", "NOTES", "comparative", "NO"));
        assertThrows(PlatformException.Invalid.class, () -> packs.run("1000", "P-X", LocalDate.parse("2026-04-01"), LocalDate.parse("2027-03-31")));
    }
}
