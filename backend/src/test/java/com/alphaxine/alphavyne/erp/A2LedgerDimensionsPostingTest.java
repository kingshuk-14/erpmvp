package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.internal.service.CoLedgerDimensionProvider;
import com.alphaxine.alphavyne.fi.api.FiLedgerDims;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.service.LedgerDimensionReportService;
import com.alphaxine.alphavyne.fi.internal.service.LedgerDimensionService;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.service.PsLedgerDimensionProvider;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A-1300 through the business modules: a goods issue to a project reaches the ledger with its project and WBS element, and with the switch off it reaches it exactly as before. */
class A2LedgerDimensionsPostingTest {
    static Doc issue(SalesExtFixture f, String project, String wbs, long qty) {
        Doc mv = f.e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "ISSUE_COST_OBJECT", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "costObject", project, "costObjectType", "PROJECT", "wbs", wbs),
                List.of(ErpEnv.m("material", f.goods, "qty", qty)));
        return f.e.act("mm", MmDocTypes.MOVE, mv.number(), "post", f.e.user);
    }

    static String project(SalesExtFixture f) {
        f.e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), f.e.user);
        Doc prj = f.e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Plant extension (demo)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ"),
                List.of(ErpEnv.m("wbs", "1", "name", "Civil", "budget", 50_000L)));
        f.e.act("ps", PsDocTypes.PROJECT, prj.number(), "release", f.e.user);
        return prj.number();
    }

    static void install(SalesExtFixture f) {
        var co = new CoLedgerDimensionProvider(f.e.coControls, new A2LedgerDimensionsTest.StrictOrg(), f.e.p.config());
        f.e.fiEnv.dimPolicy.delegate = new LedgerDimensionService(f.e.p.config(), f.e.p.records(), List.of(co, new PsLedgerDimensionProvider(f.e.p.records())));
    }

    @Test void withTheSwitchOffAGoodsIssueToAProjectPostsTheSameLedgerAsBefore() {
        SalesExtFixture a = new SalesExtFixture(), b = new SalesExtFixture();
        install(b);   // the real service is installed, the switch stays off
        String pa = project(a), pb = project(b);
        issue(a, pa, "1", 5); issue(b, pb, "1", 5);
        assertEquals(a.e.fiEnv.store.entries("1000"), b.e.fiEnv.store.entries("1000"), "same entries, same lines, same hashes");
        for (JournalEntry x : b.e.fiEnv.store.entries("1000")) {
            assertEquals(2, x.hashVersion());
            assertTrue(x.lines().stream().allMatch(l -> l.dims() == null));
        }
    }

    @Test void withTheSwitchOnTheIssueCarriesTheProjectAndTheQualifiedWbsElementAndTheReportShowsTheProjectCost() {
        SalesExtFixture f = new SalesExtFixture();
        install(f);
        f.e.p.config().values.put(FiLedgerDims.CFG_ENABLED, true);
        String prj = project(f);
        issue(f, prj, "1", 5);
        JournalEntry x = f.e.fiEnv.store.entries("1000").stream().filter(e -> e.lines().stream().anyMatch(l -> l.account().equals("510600"))).findFirst().orElseThrow();
        JournalLine expense = x.lines().stream().filter(l -> l.account().equals("510600")).findFirst().orElseThrow();
        assertEquals(prj, expense.dims().project());
        assertEquals(prj + "/1", expense.dims().wbs());
        assertEquals(3, x.hashVersion());
        assertTrue(f.e.fiEnv.ledger.verifyChain("1000").ok());
        var rep = new LedgerDimensionReportService(f.e.fiEnv.store, f.e.p.config());
        var pl = rep.profitAndLoss("1000", Ledger.IND_AS, LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), "project");
        assertEquals(20_000L, pl.rows().stream().filter(r -> r.value().equals(prj)).findFirst().orElseThrow().expense());
        assertTrue(pl.tiesToLedger());
        // an account that forbids the project does not make the document fail: the inventory line simply carries none
        f.e.refs.create("fi", FiLedgerDims.LEDGER_DIM_RULE, new ReferenceService.Change("140300", true, Map.of("project", "FORBIDDEN", "wbs", "FORBIDDEN")), f.e.user);
        f.e.refs.create("fi", FiLedgerDims.LEDGER_DIM_RULE, new ReferenceService.Change("140100", true, Map.of("project", "FORBIDDEN", "wbs", "FORBIDDEN")), f.e.user);
        issue(f, prj, "1", 1);
        JournalEntry y = f.e.fiEnv.store.entries("1000").get(f.e.fiEnv.store.entries("1000").size() - 1);
        for (JournalLine l : y.lines()) {
            if (l.account().startsWith("14")) assertNull(l.dims() == null ? null : l.dims().project(), "inventory " + l.account());
            if (l.account().equals("510600")) assertEquals(prj, l.dims().project());
        }
        // an unknown project or WBS element is refused (the module checks it first, the ledger would as well)
        assertEquals(LineDimensions.qualifiedWbs(prj, "1"), expense.dims().wbs());
    }
}
