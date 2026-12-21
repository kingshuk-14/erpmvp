package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.service.FiW2Service;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Gap wave 2 Finance over the real services (in-memory stores): FI-135 saved reports, FI-009 income statement by function, FI-022 number ranges, FI-020 mass change and copy of the account assignment. */
class FiW2Test {
    static final class Fix {
        final FinCoW2Env e = FinCoW2Env.inMemory();

        Fix() {
            post("2026-06-10", "160200", "410100", 1_000_000L);
            post("2026-06-20", "550400", "160200", 300_000L);
            post("2026-07-05", "550500", "160200", 200_000L);
            post("2026-07-09", "550400", "160200", 100_000L);
        }

        void post(String date, String debit, String credit, long amt) {
            e.fiEnv.ledger.post(new Draft("1000", LocalDate.parse(date), EntryType.STANDARD, EntryScope.ALL, "t", "", List.of(new DraftLine(debit, amt, 0L, ""), new DraftLine(credit, 0L, amt, "")), null), "u");
        }

        void def(String code, String accounts, String by, String measure) { e.refs.create("fi", FiW2.REPORT_DEF, new Change(code, true, m("name", code, "accounts", accounts, "groupBy", by, "measure", measure)), e.user); }
    }

    @Test @SuppressWarnings("unchecked") void aSavedReportGroupsTheLedgerByAccountAndByMonthAndExportsCsv() {
        Fix f = new Fix();
        f.def("EXP", "550000-559999", "ACCOUNT", "NET_DEBIT");
        Map<String, Object> r = f.e.fiW2.run("1000", "EXP", null, null);
        assertEquals(600_000L, r.get("total"));
        assertEquals(2, ((List<?>) r.get("rows")).size());
        f.def("EXPM", "550400,550500", "MONTH", "DEBIT");
        Map<String, Object> mo = f.e.fiW2.run("1000", "EXPM", null, null);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) mo.get("rows");
        assertEquals("2026-06", rows.get(0).get("key")); assertEquals(300_000L, rows.get(0).get("amount")); assertEquals(300_000L, rows.get(1).get("amount"));
        assertEquals(300_000L, f.e.fiW2.run("1000", "EXPM", LocalDate.parse("2026-07-01"), null).get("total"), "the period cuts the months");
        assertTrue(f.e.fiW2.csv(mo).startsWith("key,label,debit,credit,amount\n2026-06"));
        f.def("DIM", "550400", "PROFIT_CENTRE", "NET_DEBIT");
        assertEquals("(none)", ((List<Map<String, Object>>) f.e.fiW2.run("1000", "DIM", null, null).get("rows")).get(0).get("key"), "no dimensions are recorded while they are off");
        assertThrows(PlatformException.class, () -> f.e.fiW2.run("1000", "NOPE", null, null));
        assertThrows(PlatformException.class, () -> f.def("BAD", "550500-550100", "ACCOUNT", "DEBIT"), "a range that ends before it starts");
    }

    @Test @SuppressWarnings("unchecked") void theFunctionalStatementGroupsExpenseByFunctionAndListsWhatIsUnmapped() {
        Fix f = new Fix();
        assertThrows(PlatformException.class, () -> f.e.fiW2.functionalStatement("1000", null, null), "no map loaded");
        f.e.refs.create("fi", FiW2.FUNCTIONAL_AREA_MAP, new Change("M1", true, m("accountFrom", "550400", "accountTo", "550499", "functionalArea", "ADMIN", "label", "Administration")), f.e.user);
        assertThrows(PlatformException.class, () -> f.e.refs.create("fi", FiW2.FUNCTIONAL_AREA_MAP, new Change("M2", true, m("accountFrom", "550450", "accountTo", "550600", "functionalArea", "SELLING", "label", "Selling")), f.e.user), "ranges may not overlap");
        Map<String, Object> r = f.e.fiW2.functionalStatement("1000", null, null);
        assertEquals(1_000_000L, r.get("revenue"));
        assertEquals(400_000L, ((List<Map<String, Object>>) r.get("functions")).get(0).get("amount"));
        assertEquals(200_000L, r.get("unmappedTotal"));
        assertEquals(600_000L, r.get("expense"));
        assertEquals(400_000L, r.get("result"));
    }

    @Test @SuppressWarnings("unchecked") void theNumberRangeReportShowsUsedNumbersAndIsGaplessForTheLedger() {
        Fix f = new Fix();
        Map<String, Object> r = f.e.fiW2.numberRanges("1000");
        assertEquals(0L, r.get("gaps"));
        Map<String, Object> row = ((List<Map<String, Object>>) r.get("rows")).get(0);
        assertEquals(4L, row.get("used")); assertEquals(true, row.get("gapless")); assertEquals(1L, row.get("first")); assertEquals(4L, row.get("last"));
    }

    @Test void aMassChangeIsAPreviewUntilSwitchedOnAndThenGoesThroughTheAccountChecks() {
        Fix f = new Fix();
        var ch = new FiW2Service.MassChange("550400-550599", null, null, false, null);
        Map<String, Object> pre = f.e.fiW2.massChange(ch, false, "u");
        assertEquals(2L, pre.get("count")); assertEquals(false, pre.get("applied"));
        assertThrows(PlatformException.class, () -> f.e.fiW2.massChange(ch, true, "u"), "off: no change is carried out");
        assertThrows(PlatformException.class, () -> f.e.fiW2.massChange(new FiW2Service.MassChange("550400", null, null, null, null), false, "u"), "nothing to change");
        f.e.p.config().values.put(FiW2.CFG_MASS_CHANGE, true);
        Map<String, Object> done = f.e.fiW2.massChange(ch, true, "u");
        assertEquals(true, done.get("applied"));
        assertFalse(f.e.fiEnv.store.accounts().stream().filter(a -> a.code().equals("550400")).findFirst().orElseThrow().active());
        assertThrows(PlatformException.class, () -> f.e.fiW2.massChange(new FiW2Service.MassChange("150100", null, null, false, null), true, "u"), "a reconciliation account cannot be blocked: the account maintenance check stops the run");
    }

    @Test void theAssignmentOfOneCompanyCanBeCopiedToAnother() {
        Fix f = new Fix();
        f.e.fiEnv.company("2000", "INR", null, 2026);
        Map<String, Object> pre = f.e.fiW2.copyAssignment("1000", "2000", "550400-550599", false, "u");
        assertEquals(false, pre.get("applied"));
        assertThrows(PlatformException.class, () -> f.e.fiW2.copyAssignment("1000", "1000", null, false, "u"));
        assertThrows(PlatformException.class, () -> f.e.fiW2.copyAssignment("1000", "2000", null, true, "u"), "switch off");
        f.e.p.config().values.put(FiW2.CFG_MASS_CHANGE, true);
        long before = f.e.fiEnv.store.assignedAccounts("2000").size();
        f.e.fiW2.copyAssignment("1000", "2000", null, true, "u");
        assertTrue(f.e.fiEnv.store.assignedAccounts("2000").size() >= before);
        assertEquals(0L, f.e.fiW2.copyAssignment("1000", "2000", null, false, "u").get("count"), "a second copy has nothing left");
    }

    @Test @SuppressWarnings("unchecked") void aPhysicalInventoryOfAssetsListsWhatIsNotCountedMissingDamagedOrElsewhere() {
        FinCoW2Env e = FinCoW2Env.inMemory();
        e.p.config().values.put("fi.asset.allow_unsigned_rates", true);
        e.refs.create("fi", com.alphaxine.alphavyne.fi.api.FiDocTypes.ASSET_CLASS, new Change("IT", true, m("name", "IT", "defaultMethod", "STRAIGHT_LINE", "defaultLifeMonths", 36L)), e.user);
        String[] a = new String[4];
        for (int i = 0; i < 4; i++) {
            Doc d = e.create("fi", com.alphaxine.alphavyne.fi.api.FiDocTypes.ASSET, m("companyCode", "1000", "assetClass", "IT", "description", "Laptop " + i, "acquisitionDate", "2026-04-10", "currency", "INR", "acquisitionCost", 100_000L, "plant", "1010"), null);
            a[i] = e.act("fi", com.alphaxine.alphavyne.fi.api.FiDocTypes.ASSET, d.number(), "capitalise", e.user).number();
        }
        e.refs.create("fi", FiW2.ASSET_COUNT, new Change("C1", true, m("inventory", "FY26", "companyCode", "1000", "asset", a[0], "result", "FOUND", "location", "1010", "countedOn", "2026-12-01")), e.user);
        e.refs.create("fi", FiW2.ASSET_COUNT, new Change("C2", true, m("inventory", "FY26", "companyCode", "1000", "asset", a[1], "result", "FOUND", "location", "1020", "countedOn", "2026-12-01")), e.user);
        e.refs.create("fi", FiW2.ASSET_COUNT, new Change("C3", true, m("inventory", "FY26", "companyCode", "1000", "asset", a[2], "result", "MISSING", "countedOn", "2026-12-01")), e.user);
        assertThrows(PlatformException.class, () -> e.refs.create("fi", FiW2.ASSET_COUNT, new Change("C4", true, m("inventory", "FY26", "companyCode", "1000", "asset", a[0], "result", "FOUND", "countedOn", "2026-12-02")), e.user), "counted twice");
        assertThrows(PlatformException.class, () -> e.refs.create("fi", FiW2.ASSET_COUNT, new Change("C5", true, m("inventory", "FY26", "companyCode", "1000", "asset", "FA-NOPE", "result", "FOUND", "countedOn", "2026-12-02")), e.user));
        Map<String, Object> r = e.fiW2.assetInventory("1000", "FY26");
        assertEquals(2L, r.get("found")); assertEquals(1L, r.get("missing")); assertEquals(1L, r.get("notCounted")); assertEquals(1L, r.get("locationDiffers"));
        assertThrows(PlatformException.class, () -> e.fiW2.assetInventory("1000", " "));
    }

    @Test @SuppressWarnings("unchecked") void aReportPackRunsItsReportsAndAssetGroupsTotalTheirMembers() {
        Fix f = new Fix();
        f.def("EXP", "550000-559999", "ACCOUNT", "NET_DEBIT");
        f.def("INC", "410000-419999", "ACCOUNT", "NET_CREDIT");
        f.e.refs.create("fi", FiW2.REPORT_PACK, new Change("MGMT", true, m("name", "Management pack", "reports", "EXP, INC")), f.e.user);
        Map<String, Object> r = f.e.fiW2.runPack("1000", "MGMT", null, null);
        assertEquals(2, ((List<?>) r.get("reports")).size());
        assertTrue(String.valueOf(r.get("csv")).contains("# EXP") && String.valueOf(r.get("csv")).contains("# INC"));
        assertThrows(PlatformException.class, () -> f.e.fiW2.runPack("1000", "NOPE", null, null));
        Map<String, Object> g = f.e.fiW2.assetGroups("1000");
        assertEquals(0L, g.get("lowValueLimit"));
        assertTrue(((List<?>) g.get("lowValueAssets")).isEmpty(), "no limit set: no list");
    }
}
