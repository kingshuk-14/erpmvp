package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave A1 Controlling over the real services and in-memory stores: cost element master, period locks, cost centre master, profit centre derivation. */
class A1ControllingTest {
    static Map<String, Object> m(Object... kv) { return ErpEnv.m(kv); }

    @SuppressWarnings({"unchecked", "rawtypes"}) static Map<String, String> s(Object... kv) { return (Map) ErpEnv.m(kv); }

    static A1Env env() {
        A1Env e = A1Env.inMemory();
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-DEL", true, m("name", "Delivery", "activityRatePerHour", 0L, "profitCentre", "PC-DEL")), e.user);
        return e;
    }

    Doc post(A1Env e, String cc, String element, long amount, String date) {
        return e.create("co", CoDocTypes.ACTUAL, m("costCentre", cc, "companyCode", "1000", "postingDate", date, "costElement", element, "amount", amount, "currency", "INR"), null);
    }

    @Test void withEverySwitchOffPostingsBehaveExactlyAsBefore() {
        A1Env e = env();
        Doc d = post(e, "CC-DEL", "ANYTHING", 5_000L, "2026-11-10");
        assertEquals("PC-DEL", Data.str(d.data(), "profitCentre"));
        e.refs.create("co", CoA1.PERIOD_LOCK, new Change("L1", true, m("companyCode", "1000", "period", "2026-11", "version", "ACTUAL")), e.user);
        post(e, "CC-DEL", "ANYTHING", 100L, "2026-11-12");   // lock rows are inert while co.period.lock_enabled is off
        assertEquals(5_100L, Data.lng(((ErpEnv) e).costing.actuals("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null), "total"));
    }

    @Test void theCostElementMasterIsEnforcedOnDirectPostingsOnlyWhenSwitchedOn() {
        A1Env e = env();
        e.p.config().values.put(CoA1.CFG_COST_ELEMENT, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> post(e, "CC-DEL", "SALARY", 100L, "2026-11-10")).getMessage().contains("not defined"));
        e.refs.create("co", CoA1.COST_ELEMENT, new Change("SALARY", true, m("name", "Salaries", "category", "PRIMARY", "glAccount", "520100", "validFrom", "2026-04-01", "validTo", "2027-03-31")), e.user);
        e.refs.create("co", CoA1.COST_ELEMENT, new Change("ALLOC-IN", true, m("name", "Allocation", "category", "SECONDARY_ALLOCATION", "validFrom", "2026-04-01")), e.user);
        post(e, "CC-DEL", "SALARY", 100L, "2026-11-10");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> post(e, "CC-DEL", "SALARY", 100L, "2027-04-02")).getMessage().contains("not valid"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> post(e, "CC-DEL", "ALLOC-IN", 100L, "2026-11-10")).getMessage().contains("secondary"));
        // a module booking goes through the same check
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> ((ErpEnv) e).costing.record(new com.alphaxine.alphavyne.co.api.CostingApi.Actual("CC-DEL", "1000", LocalDate.parse("2026-11-10"), "UNKNOWN", 50L, "INR", "src", "t"), "u")).getMessage().contains("not defined"));
        // validator rules
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoA1.COST_ELEMENT, new Change("BAD1", true, m("name", "x", "category", "SECONDARY_ACTIVITY", "glAccount", "520100", "validFrom", "2026-04-01")), e.user));
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoA1.COST_ELEMENT, new Change("BAD2", true, m("name", "x", "category", "PRIMARY", "glAccount", "12", "validFrom", "2026-04-01")), e.user));
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoA1.COST_ELEMENT, new Change("BAD3", true, m("name", "x", "category", "PRIMARY", "validFrom", "2026-04-01", "validTo", "2026-01-01")), e.user));
    }

    @Test void aLockedPeriodRefusesPostingsUntilTheLockIsDeactivated() {
        A1Env e = env();
        e.p.config().values.put(CoA1.CFG_PERIOD_LOCK, true);
        post(e, "CC-DEL", "X", 100L, "2026-10-10");
        e.refs.create("co", CoA1.PERIOD_LOCK, new Change("L-1000-2026-10", true, m("companyCode", "1000", "period", "2026-10", "version", "ACTUAL", "reason", "month closed")), e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> post(e, "CC-DEL", "X", 100L, "2026-10-31")).getMessage().contains("locked"));
        post(e, "CC-DEL", "X", 100L, "2026-11-01");   // another period stays open
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoA1.PERIOD_LOCK, new Change("L-DUP", true, m("companyCode", "1000", "period", "2026-10", "version", "ACTUAL")), e.user));
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoA1.PERIOD_LOCK, new Change("L-BAD", true, m("companyCode", "1000", "period", "2026-13", "version", "ACTUAL")), e.user));
        e.refs.update("co", CoA1.PERIOD_LOCK, "L-1000-2026-10", new Change("L-1000-2026-10", false, null), e.user);
        post(e, "CC-DEL", "X", 100L, "2026-10-31");
    }

    @Test void theCostCentreMasterChecksValidityAndLocks() {
        A1Env e = env();
        e.p.config().values.put(CoA1.CFG_CC_MASTER, true);
        e.refs.create("co", CoA1.CC_CATEGORY, new Change("DELIVERY", true, m("name", "Delivery")), e.user);
        post(e, "CC-DEL", "X", 100L, "2026-11-10");   // blank validity means open
        e.refs.update("co", CoDocTypes.CC_ASSIGNMENT, "CC-DEL", new Change("CC-DEL", null, m("name", "Delivery", "activityRatePerHour", 0L, "profitCentre", "PC-DEL", "category", "DELIVERY", "responsible", "meera", "validFrom", "2026-04-01", "validTo", "2026-12-31")), e.user);
        post(e, "CC-DEL", "X", 100L, "2026-12-31");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> post(e, "CC-DEL", "X", 100L, "2027-01-01")).getMessage().contains("not valid"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> post(e, "CC-DEL", "X", 100L, "2026-03-31")).getMessage().contains("not valid"));
        e.refs.update("co", CoDocTypes.CC_ASSIGNMENT, "CC-DEL", new Change("CC-DEL", null, m("name", "Delivery", "activityRatePerHour", 0L, "profitCentre", "PC-DEL", "lockActual", "YES")), e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> post(e, "CC-DEL", "X", 100L, "2026-11-10")).getMessage().contains("locked"));
        assertThrows(PlatformException.class, () -> e.refs.update("co", CoDocTypes.CC_ASSIGNMENT, "CC-DEL", new Change("CC-DEL", null, m("name", "Delivery", "validFrom", "2026-05-01", "validTo", "2026-04-01")), e.user));
        assertThrows(PlatformException.class, () -> e.refs.update("co", CoDocTypes.CC_ASSIGNMENT, "CC-DEL", new Change("CC-DEL", null, m("name", "Delivery", "category", "NOPE")), e.user));
    }

    @Test void theProfitCentreIsDerivedFromRulesThenTheAssignmentThenTheDummyAndResolvedOnRequest() {
        A1Env e = env();
        e.p.config().values.put(CoA1.CFG_PC_DERIVE, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> post(e, "CC-DEL", "X", 100L, "2026-11-10")).getMessage().contains("not defined"));   // PC-DEL is not in the profit centre master
        e.refs.create("co", CoA1.PC_SEGMENT, new Change("SEG-A", true, m("name", "Domestic services")), e.user);
        e.refs.create("co", CoA1.PC_ATTR, new Change("PC-DEL", true, m("name", "Delivery", "segment", "SEG-A", "validFrom", "2026-04-01")), e.user);
        e.refs.create("co", CoA1.PC_ATTR, new Change("PC-BENCH", true, m("name", "Bench", "validFrom", "2026-04-01", "validTo", "2026-12-31")), e.user);
        assertEquals("PC-DEL", Data.str(post(e, "CC-DEL", "X", 100L, "2026-11-10").data(), "profitCentre"));
        e.refs.create("co", CoA1.PC_ASSIGNMENT, new Change("R1", true, m("objectType", "COST_CENTRE", "objectId", "CC-DEL", "profitCentre", "PC-BENCH", "validFrom", "2026-11-15", "validTo", "2026-12-31")), e.user);
        assertEquals("PC-DEL", Data.str(post(e, "CC-DEL", "X", 100L, "2026-11-14").data(), "profitCentre"));
        assertEquals("PC-BENCH", Data.str(post(e, "CC-DEL", "X", 100L, "2026-11-15").data(), "profitCentre"));
        assertEquals("PC-BENCH", e.coControls.resolve("COST_CENTRE", "CC-DEL", LocalDate.parse("2026-11-20")).get("profitCentre"));
        assertEquals("PC-DEL", e.coControls.resolve("COST_CENTRE", "CC-DEL", LocalDate.parse("2026-11-01")).get("profitCentre"));
        assertEquals("SEG-A", e.coControls.resolve("COST_CENTRE", "CC-DEL", LocalDate.parse("2026-11-01")).get("segment"));
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoA1.PC_ASSIGNMENT, new Change("R2", true, m("objectType", "COST_CENTRE", "objectId", "CC-DEL", "profitCentre", "PC-DEL", "validFrom", "2026-12-01")), e.user));   // overlaps R1
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoA1.PC_ASSIGNMENT, new Change("R3", true, m("objectType", "ORDER", "objectId", "IO-1", "profitCentre", "PC-NONE", "validFrom", "2026-12-01")), e.user));
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoA1.PC_ATTR, new Change("PC-X", true, m("name", "x", "segment", "NOPE", "validFrom", "2026-04-01")), e.user));
        // expired profit centre: refused; the dummy takes over only for an object that has no profit centre
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-BN", true, m("name", "Bench", "activityRatePerHour", 0L, "profitCentre", "PC-BENCH")), e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> post(e, "CC-BN", "X", 100L, "2027-01-10")).getMessage().contains("not valid"));
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-NOPC", true, m("name", "No PC", "activityRatePerHour", 0L)), e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> post(e, "CC-NOPC", "X", 100L, "2026-11-10")).getMessage().contains("dummy"));
        e.p.config().values.put(CoA1.CFG_PC_DUMMY, "PC-BENCH");
        assertEquals("PC-BENCH", Data.str(post(e, "CC-NOPC", "X", 100L, "2026-11-10").data(), "profitCentre"));
    }

    @Test void theReconciliationSetsControllingAgainstTheLedgerByAccountAndMonthAndNeverAdjusts() {
        A1Env e = env();
        e.refs.create("co", CoA1.COST_ELEMENT, new Change("SALARY", true, m("name", "Salaries", "category", "PRIMARY", "glAccount", "520100", "validFrom", "2026-04-01")), e.user);
        e.refs.create("co", CoA1.COST_ELEMENT, new Change("NOGL", true, m("name", "Unmirrored", "category", "PRIMARY", "validFrom", "2026-04-01")), e.user);
        e.journal("2026-10-15", "520100", "160200", 10_000L); post(e, "CC-DEL", "SALARY", 10_000L, "2026-10-15");   // matched
        e.journal("2026-11-15", "520100", "160200", 3_000L); post(e, "CC-DEL", "SALARY", 2_500L, "2026-11-15");    // 500 difference
        e.journal("2026-11-20", "550100", "160200", 7_000L);                                                       // rent: no cost element mirrors it
        post(e, "CC-DEL", "NOGL", 400L, "2026-11-21"); post(e, "CC-DEL", "OTHER", 100L, "2026-11-22");
        long head = e.ledgerBalance.applyAsLong("520100");
        Map<String, Object> r = e.recon().reconcile("1000", LocalDate.parse("2026-10-01"), LocalDate.parse("2026-11-30"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        Map<String, Object> sal = rows.stream().filter(x -> "520100".equals(x.get("account"))).findFirst().orElseThrow();
        assertEquals(13_000L, Data.lng(sal, "ledger")); assertEquals(12_500L, Data.lng(sal, "controlling")); assertEquals(500L, Data.lng(sal, "difference")); assertEquals("DIFFERENCE", sal.get("status"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> months = (List<Map<String, Object>>) sal.get("months");
        assertEquals(0L, Data.lng(months.get(0), "difference")); assertEquals(500L, Data.lng(months.get(1), "difference"));
        assertEquals("NOT_IN_CONTROLLING", rows.stream().filter(x -> "550100".equals(x.get("account"))).findFirst().orElseThrow().get("status"));
        assertEquals(2, ((List<?>) r.get("unmappedCostElements")).size());
        assertEquals(false, r.get("reconciled"));
        // within a tolerance the account matches; the month before the difference reconciles fully
        e.p.config().values.put(CoA1.CFG_RECON_TOLERANCE, 500L);
        Map<String, Object> r2 = e.recon().reconcile("1000", LocalDate.parse("2026-10-01"), LocalDate.parse("2026-10-31"));
        assertEquals(true, r2.get("reconciled")); assertEquals(0L, Data.lng(r2, "difference"));
        assertEquals(head, e.ledgerBalance.applyAsLong("520100"), "the report writes nothing to the ledger");
        assertThrows(PlatformException.Invalid.class, () -> e.recon().reconcile("1000", LocalDate.parse("2026-11-30"), LocalDate.parse("2026-11-01")));
    }

    @Test void theCsvImportersAddReferenceDataThroughTheSameChecksAndRollBackByDeactivating() {
        A1Env e = env();
        var imp = new com.alphaxine.alphavyne.co.internal.migration.CostElementImporter(e.refs);
        var cx = new com.alphaxine.alphavyne.platform.migration.api.ImportContext() {
            public com.alphaxine.alphavyne.platform.security.Principal user() { return e.user; }
            public long batchId() { return 7; }
            public boolean dryRun() { return false; }
            public java.util.Optional<String> resolve(String importer, String key) { return java.util.Optional.empty(); }
        };
        assertEquals("co.costelement.update", imp.permission());
        assertTrue(imp.columns().stream().anyMatch(c -> c.name().equals("category")));
        var good = new com.alphaxine.alphavyne.platform.migration.api.ImportRow(1, s("code", "SAL", "name", "Salaries", "category", "PRIMARY", "glAccount", "520100", "validFrom", "2026-04-01"));
        var bad = new com.alphaxine.alphavyne.platform.migration.api.ImportRow(2, s("code", "BAD", "name", "x", "category", "SECONDARY_ACTIVITY", "glAccount", "520100", "validFrom", "2026-04-01"));
        var dup = new com.alphaxine.alphavyne.platform.migration.api.ImportRow(3, s("code", "SAL", "name", "again", "category", "PRIMARY", "validFrom", "2026-04-01"));
        imp.validate(cx, List.of(good, bad, dup));
        assertTrue(good.ok()); assertTrue(!bad.ok() && bad.errors().get(0).contains("secondary")); assertTrue(!dup.ok() && dup.errors().get(0).contains("appears twice"));
        imp.commit(cx, List.of(good));
        assertEquals("ACTIVE", e.refs.find("co", CoA1.COST_ELEMENT, "SAL").orElseThrow().status());
        var again = new com.alphaxine.alphavyne.platform.migration.api.ImportRow(1, s("code", "SAL", "name", "x", "category", "PRIMARY", "validFrom", "2026-04-01"));
        imp.validate(cx, List.of(again));
        assertTrue(again.errors().get(0).contains("already exists"));
        imp.rollback(cx, List.of(new com.alphaxine.alphavyne.platform.migration.api.CommittedRow(1, "SAL", "SAL", s())));
        assertEquals("INACTIVE", e.refs.find("co", CoA1.COST_ELEMENT, "SAL").orElseThrow().status());
    }

    // ---- CO-012 -----------------------------------------------------------------------------------------------------------------------

    @Test void lineItemsNameTheDocumentTheyCameFromAndThePeriodReportShowsMonthsAgainstAPlanVersion() {
        A1Env e = env();
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("S2", true, m("name", "S2", "activityRatePerHour", 0L, "profitCentre", "PC-DEL")), e.user);
        post(e, "CC-DEL", "SAL", 10_000L, "2026-11-05"); post(e, "CC-DEL", "SAL", 20_000L, "2026-12-05"); post(e, "CC-DEL", "TRAVEL", 3_000L, "2026-12-07");
        Doc r = e.create("co", CoA1.REPOST, m("companyCode", "1000", "postingDate", "2026-12-10", "fromCostCentre", "CC-DEL", "fromCostElement", "TRAVEL", "toCostCentre", "S2", "amount", 1_000L, "currency", "INR", "reason", "wrong team"), null);
        e.act("co", CoA1.REPOST, r.number(), "post", e.user);
        var svc = new com.alphaxine.alphavyne.co.internal.service.CostCentreReportService(e.p.records(), ((ErpEnv) e).planning);
        @SuppressWarnings("unchecked") Map<String, Object> li = svc.lineItems("1000", "S2", null, null, null, null, null, 100);
        @SuppressWarnings("unchecked") Map<String, Object> origin = (Map<String, Object>) ((Map<String, Object>) ((List<?>) li.get("rows")).get(0)).get("origin");
        assertEquals(CoA1.REPOST, origin.get("kind")); assertEquals(r.number(), origin.get("number"));
        assertEquals(1_000L, Data.lng(li, "total"));
        e.refs.create("co", CoA1.REPORT_VARIANT, new Change("DEL-SAL", true, m("name", "Delivery salaries", "report", "PERIOD_REPORT", "costCentre", "CC-DEL", "elementFrom", "SAL", "elementTo", "SAL")), e.user);
        Doc plan = e.create("co", CoDocTypes.PLAN, m("name", "Budget 2026", "companyCode", "1000", "year", "2026", "planKind", "BUDGET", "currency", "INR"), List.of(m("costCentre", "CC-DEL", "costElement", "SAL", "fixed", 5_000L, "fromMonth", 11L, "toMonth", 12L)));
        e.act("co", CoDocTypes.PLAN, plan.number(), "approve", e.user);
        Map<String, Object> pr = svc.periodReport("1000", 2026, null, null, null, "DEL-SAL", plan.number());
        @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) ((List<?>) pr.get("rows")).get(0);
        assertEquals(30_000L, Data.lng(row, "total")); assertEquals(10_000L, Data.lng(row, "planTotal")); assertEquals(20_000L, Data.lng(row, "variance"));
        assertEquals(10_000L, ((Number) ((List<?>) row.get("months")).get(10)).longValue(), "November is the 11th column");
        assertThrows(PlatformException.NotFound.class, () -> svc.lineItems("1000", null, null, null, null, null, "NOPE", 10));
        assertThrows(PlatformException.Invalid.class, () -> svc.lineItems("1000", null, null, null, null, null, "DEL-SAL", 10), "a variant of another report");
    }

    // ---- CO-023 and CO-055 ------------------------------------------------------------------------------------------------------------

    @Test void orderTypesTecoAndHierarchyAndPlanVersionsAreEnforcedOnlyWhenSwitchedOn() {
        A1Env e = env();
        Map<String, Object> h = m("name", "Campaign", "orderType", "CAMPAIGN", "companyCode", "1000", "costCentre", "CC-DEL", "budget", 100_000L, "currency", "INR", "validFrom", "2026-11-01", "receiverCostCentre", "CC-DEL");
        Doc plain = e.create("co", CoDocTypes.INTORDER, h, null);
        e.p.config().values.put(CoA1.CFG_ORDER_TYPES, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.INTORDER, h, null)).getMessage().contains("order type"));
        e.refs.create("co", CoA1.ORDER_TYPE, new Change("MKT", true, m("name", "Marketing campaign", "baseType", "CAMPAIGN")), e.user);
        e.refs.create("co", CoA1.ORDER_TYPE, new Change("CAP", true, m("name", "Capex", "baseType", "CAPEX")), e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> { Map<String, Object> x = new java.util.LinkedHashMap<>(h); x.put("orderTypeCode", "CAP"); e.create("co", CoDocTypes.INTORDER, x, null); }).getMessage().contains("behaves like"));
        Map<String, Object> ok = new java.util.LinkedHashMap<>(h); ok.put("orderTypeCode", "MKT"); ok.put("parentOrder", plain.number()); ok.put("validTo", "2026-11-30");
        Doc child = e.create("co", CoDocTypes.INTORDER, ok, null);
        assertThrows(PlatformException.Invalid.class, () -> { Map<String, Object> x = new java.util.LinkedHashMap<>(ok); x.put("parentOrder", "IO-9999999"); e.create("co", CoDocTypes.INTORDER, x, null); });
        e.act("co", CoDocTypes.INTORDER, child.number(), "release", e.user);
        e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-DEL", "companyCode", "1000", "postingDate", "2026-11-20", "costElement", "AD", "amount", 1_000L, "currency", "INR", "internalOrder", child.number()), null);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-DEL", "companyCode", "1000", "postingDate", "2026-12-01", "costElement", "AD", "amount", 1_000L, "currency", "INR", "internalOrder", child.number()), null)).getMessage().contains("valid to"));
        Doc teco = e.act("co", CoDocTypes.INTORDER, child.number(), "teco", e.user);
        assertEquals("TECO", teco.status());
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-DEL", "companyCode", "1000", "postingDate", "2026-11-21", "costElement", "AD", "amount", 1_000L, "currency", "INR", "internalOrder", child.number()), null)).getMessage().contains("released"));
        e.engine.transition("co", CoDocTypes.INTORDER, child.number(), "settle", m("postingDate", "2026-11-30"), e.user);
        assertEquals("CLOSED", e.act("co", CoDocTypes.INTORDER, child.number(), "close", e.user).status());
        // plan versions
        Map<String, Object> hp = m("name", "Budget", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR", "version", "V1");
        List<Map<String, Object>> lines = List.of(m("costCentre", "CC-DEL", "costElement", "SAL", "fixed", 1_000L, "fromMonth", 1L, "toMonth", 12L));
        Doc v1 = e.create("co", CoDocTypes.PLAN, hp, lines);
        Map<String, Object> hp2 = new java.util.LinkedHashMap<>(hp); hp2.put("version", "V2");
        Doc v2 = e.create("co", CoDocTypes.PLAN, hp2, lines);
        e.act("co", CoDocTypes.PLAN, v1.number(), "approve", e.user);
        e.act("co", CoDocTypes.PLAN, v2.number(), "approve", e.user);   // the default: V1 is superseded
        assertEquals("SUPERSEDED", e.engine.get("co", CoDocTypes.PLAN, v1.number(), e.user).status());
        e.p.config().values.put(CoA1.CFG_PLAN_MULTI, true);
        Doc v3 = e.create("co", CoDocTypes.PLAN, new java.util.LinkedHashMap<>(m("name", "Budget", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR", "version", "V3")), lines);
        Doc v3b = e.create("co", CoDocTypes.PLAN, new java.util.LinkedHashMap<>(m("name", "Budget", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR", "version", "V3")), lines);
        e.act("co", CoDocTypes.PLAN, v3.number(), "approve", e.user);
        assertEquals("APPROVED", e.engine.get("co", CoDocTypes.PLAN, v2.number(), e.user).status(), "multi-version keeps the earlier approved version");
        assertThrows(PlatformException.Conflict.class, () -> e.act("co", CoDocTypes.PLAN, v3b.number(), "approve", e.user));
        // plan locks: a locked period refuses approving a plan version that plans in it; a cost centre locked for planning takes no lines
        e.p.config().values.put(CoA1.CFG_CC_MASTER, true);
        e.refs.update("co", CoDocTypes.CC_ASSIGNMENT, "CC-DEL", new Change("CC-DEL", null, m("name", "Delivery", "activityRatePerHour", 0L, "profitCentre", "PC-DEL", "lockPlan", "YES")), e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.PLAN, new java.util.LinkedHashMap<>(m("name", "x", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR", "version", "V9")), lines)).getMessage().contains("locked for planning"));
    }
}
