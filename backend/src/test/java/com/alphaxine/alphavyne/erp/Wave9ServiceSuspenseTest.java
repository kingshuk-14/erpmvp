package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.Wave8ServiceAccrualTest.Fix;
import com.alphaxine.alphavyne.mm.internal.service.ServiceSuspenseReport;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A-764 (CA, 2026-12-08): a service line with a blank service type does not default to professional fees; it posts to the SERVICE_SUSPENSE key (no default account) and is reported weekly. */
class Wave9ServiceSuspenseTest {
    private static Map<String, Object> blankType(Fix x) {
        Map<String, Object> l = x.line(10, 20_000, "COST_CENTER", "CC-IT");
        l.remove("serviceType");
        return l;
    }

    private static ServiceSuspenseReport report(Fix x) { return new ServiceSuspenseReport(x.e.p.records()); }

    @Test void aBlankServiceTypeHasNoDefaultAccountSoTheReceiptIsRefusedUntilTheKeyIsMapped() {
        Fix x = new Fix();
        Doc po = x.po(blankType(x));
        String head = x.e.ledgerHead.get();
        Exception e = assertThrows(Exception.class, () -> x.gr(po, 10, "2026-11-19"));
        assertTrue(e.getMessage().contains("SERVICE_SUSPENSE"), e.getMessage());
        assertEquals(head, x.e.ledgerHead.get(), "nothing was posted, and professional fees were not charged");
        assertEquals(0L, x.bal("550400"));
    }

    @Test void onceMappedABlankTypePostsToTheSuspenseAccountNotToProfessionalFeesAndIsReportedWeekly() {
        Fix x = new Fix();
        x.e.fiEnv.determination.createRule(new com.alphaxine.alphavyne.fi.internal.service.DeterminationService.RuleRequest("GR_SERVICE_SUSPENSE", "SERVICE_SUSPENSE", null, null, null, null, null, "550900", "test"), "test");   // a test account standing in for the owner's suspense account
        Doc po = x.po(blankType(x));
        long grir0 = x.bal("230600");
        Doc gr = x.gr(po, 10, "2026-11-19");
        assertEquals(0L, x.bal("550400"), "not silently charged to the largest expense head");
        assertEquals(200_000L, x.bal("550900"), "the suspense key's account");
        assertEquals(grir0 - 200_000L, x.bal("230600"), "GR/IR accrual as for any service");
        assertEquals(200_000L, x.ccActual(), "the actual is still booked to the cost object");
        assertTrue(Data.str(gr.data(), "fiNumberSuspense") != null);
        // a typed line on the same day is unaffected and is NOT in the report
        Doc typed = x.po(x.line(5, 20_000, "COST_CENTER", "CC-IT"));
        x.gr(typed, 5, "2026-11-19");
        assertEquals(100_000L, x.bal("550400"), "a typed service still uses its expense account");
        Map<String, Object> r = report(x).report("1000", LocalDate.parse("2026-11-16"), LocalDate.parse("2026-11-22"), x.e.user);
        assertEquals(1, ((Number) r.get("lines")).intValue());
        assertEquals(200_000L, Data.lng(r, "totalValue"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        assertEquals(gr.number(), rows.get(0).get("receipt"));
        assertEquals("2026-W47", rows.get(0).get("week"));
        assertEquals("SERVICE_SUSPENSE", r.get("accountKey"));
        assertEquals(0, ((Number) report(x).report("1000", LocalDate.parse("2026-11-23"), LocalDate.parse("2026-11-29"), x.e.user).get("lines")).intValue(), "a later week is empty");
    }

    @Test void theStarterAndDemoLabelsUseTheOwnersAccountNames() {
        var names = new java.util.HashMap<String, String>();
        com.alphaxine.alphavyne.fi.internal.domain.ChartOfAccounts.defaults().forEach(a -> names.put(a.code(), a.name()));
        assertEquals("Subcontractor and professional charges", names.get("550400"));
        assertEquals("Rent", names.get("550100"));
        assertTrue(names.get("550200").startsWith("Utilities"));
        assertTrue(names.get("230600").contains("services received, not invoiced"));
    }
}
