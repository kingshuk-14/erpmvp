package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import com.alphaxine.alphavyne.ps.internal.migration.RateCardImporter;
import com.alphaxine.alphavyne.ps.internal.migration.ServicePlanImporter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** A-1301 importers: rate cards (reference data, through the overlap validator) and service billing plans (draft plans through the document engine). */
class A2RevenueImportersTest {
    static Map<String, String> s(String... kv) { Map<String, String> m = new LinkedHashMap<>(); for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]); return m; }

    static ImportContext cx(RevEnv e) {
        return new ImportContext() {
            public Principal user() { return e.user; }
            public long batchId() { return 9; }
            public boolean dryRun() { return false; }
            public Optional<String> resolve(String importer, String key) { return Optional.empty(); }
        };
    }

    @Test void rateCardImportUsesTheSameOverlapChecks() {
        RevEnv e = RevEnv.inMemory();
        var imp = new RateCardImporter(e.refs);
        var cx = cx(e);
        assertEquals("ps.ratecard.update", imp.permission());
        var a = new ImportRow(1, s("code", "G3", "grade", "G3", "currency", "INR", "ratePerHour", "100000", "validFrom", "2026-01-01"));
        var overlap = new ImportRow(2, s("code", "G3-B", "grade", "G3", "currency", "INR", "ratePerHour", "900.00", "validFrom", "2026-06-01"));
        var nobody = new ImportRow(3, s("code", "NONE", "currency", "INR", "ratePerHour", "900.00", "validFrom", "2026-06-01"));
        imp.validate(cx, List.of(a, overlap, nobody));
        assertTrue(a.ok(), a.errors().toString()); assertFalse(nobody.ok());
        imp.commit(cx, List.of(a));
        assertEquals(100_000L, Data.lng(e.refs.find("ps", PsRevenue.RATE_CARD, "G3").orElseThrow().data(), "ratePerHour"), "rate cards are in minor units");
        var again = new ImportRow(1, s("code", "G3-B", "grade", "G3", "currency", "INR", "ratePerHour", "900.00", "validFrom", "2026-06-01"));
        imp.validate(cx, List.of(again));
        assertFalse(again.ok(), "overlaps the committed row of the same specificity");
    }

    @Test void servicePlanImportGroupsRowsIntoDraftPlansAndRefusesBadOnes() {
        RevEnv e = RevEnv.inMemory();
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        String customer = e.partner("CUSTOMER");
        Doc p = e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Portal", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "customer", customer), List.of(ErpEnv.m("wbs", "1", "name", "Works")));
        p = e.engine.transition("ps", PsDocTypes.PROJECT, p.number(), "release", Map.of(), e.user);
        e.p.config().values.put(PsRevenue.CFG_BILLING_RUN, true);
        var imp = new ServicePlanImporter(e.engine, e.p.org(), e.p.md());
        var cx = cx(e);
        String pr = p.number();
        var m1 = new ImportRow(1, s("planRef", "P1", "companyCode", "1000", "project", pr, "mode", "MILESTONE", "validFrom", "2026-12-01", "lineName", "Design", "amount", "2000.00"));
        var m2 = new ImportRow(2, s("planRef", "P1", "companyCode", "1000", "project", pr, "mode", "MILESTONE", "validFrom", "2026-12-01", "lineName", "Go live", "amount", "3000.50"));
        var bad = new ImportRow(3, s("planRef", "P2", "companyCode", "1000", "project", pr, "mode", "PERIODIC", "validFrom", "2026-12-01", "lineName", "Support", "amount", "100.00"));   // periodic line without a date
        imp.validate(cx, List.of(m1, m2, bad));
        assertTrue(m1.ok() && m2.ok(), m1.errors() + " " + m2.errors()); assertFalse(bad.ok());
        imp.commit(cx, List.of(m1, m2));
        Doc plan = e.engine.get("ps", PsRevenue.SVCPLAN, m1.ref(), e.user);
        assertEquals("DRAFT", plan.status()); assertEquals(2, Data.lines(plan.data()).size()); assertEquals(m1.ref(), m2.ref());
        assertEquals(300_050L, Data.lng(Data.lines(plan.data()).get(1), "amount"));
    }
}
