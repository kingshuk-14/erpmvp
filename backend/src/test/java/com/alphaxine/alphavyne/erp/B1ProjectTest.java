package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoB1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.ps.api.PsB1;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave B1 Project System over the real services (in-memory stores): forecast to complete (PS-059), dates (PS-005), progress measurement (PS-017), allocation of activity and overhead (PS-025, CO-019, CO-049), closing cockpit and due list (PS-036, PS-057). */
class B1ProjectTest {
    static final class Fix {
        final B1Env e = B1Env.inMemory();

        final String customer;

        Fix() {
            customer = e.partner("CUSTOMER");
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1", "responsible", "sales.user")), e.user);
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-IT", true, Map.of("name", "IT service", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        static Map<String, Object> wbs(String c, String n, String parent, Long budget) {
            Map<String, Object> m = ErpEnv.m("wbs", c, "name", n);
            if (parent != null) m.put("parent", parent);
            if (budget != null) m.put("budget", budget);
            return m;
        }

        Doc project(List<Map<String, Object>> lines) {
            Doc p = e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Rollout (demo)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "manager", "pm.one", "customer", customer), lines);
            return e.engine.transition("ps", PsDocTypes.PROJECT, p.number(), "release", Map.of(), e.user);
        }

        Doc project() { return project(List.of(wbs("1", "Phase", null, null), wbs("1.1", "Build", "1", 100_000L), wbs("1.2", "Test", "1", 50_000L))); }

        Doc book(Doc p, String w, long amt) {
            return e.engine.create("ps", PsDocTypes.COST, ErpEnv.m("project", p.number(), "wbs", w, "companyCode", "1000", "postingDate", "2026-11-20", "amount", amt, "currency", "INR", "costElement", "Subcontract"), List.of(), e.user);
        }

        List<Doc> coActuals(String cc) { return e.p.records().of("co").list(RecordStore.Query.of(CoDocTypes.ACTUAL).limit(1000)).stream().filter(a -> cc.equals(Data.str(a.data(), "costCentre"))).toList(); }

        long coNet(String cc) { return coActuals(cc).stream().filter(a -> "POSTED".equals(a.status())).mapToLong(Doc::amount).sum() + 0; }
    }

    @Test void forecastFallsBackToRemainingBudgetAndManualForecastReplacesIt() {
        Fix f = new Fix();
        Doc p = f.project();
        f.book(p, "1.1", 60_000L);
        Map<String, Object> r0 = f.e.forecast.report(p.number());
        Map<?, ?> t0 = (Map<?, ?>) r0.get("total");
        assertEquals(150_000L, t0.get("budget")); assertEquals(60_000L, t0.get("actual"));
        assertEquals(90_000L, t0.get("etc"), "no forecast: remaining budget, marked computed");
        assertEquals(2L, r0.get("computedElements")); assertEquals("NONE", t0.get("revenueSource")); assertNull(t0.get("margin"));
        Doc fc = f.e.engine.create("ps", PsB1.FORECAST, ErpEnv.m("project", p.number(), "asOf", "2026-11-30"),
                List.of(ErpEnv.m("kind", "COST", "wbs", "1.1", "period", "2026-12", "amount", 70_000L), ErpEnv.m("kind", "COST", "wbs", "1.2", "amount", 30_000L), ErpEnv.m("kind", "REVENUE", "amount", 200_000L)), f.e.user);
        assertEquals("DRAFT", fc.status());
        assertEquals(90_000L, ((Map<?, ?>) f.e.forecast.report(p.number()).get("total")).get("etc"), "a draft forecast is not used");
        f.e.engine.transition("ps", PsB1.FORECAST, fc.number(), "activate", Map.of(), f.e.user);
        Map<String, Object> r = f.e.forecast.report(p.number());
        Map<?, ?> t = (Map<?, ?>) r.get("total");
        assertEquals(100_000L, t.get("etc")); assertEquals(160_000L, t.get("eac")); assertEquals(-10_000L, t.get("variance"));
        assertEquals("FORECAST", t.get("revenueSource")); assertEquals(200_000L, t.get("revenue")); assertEquals(40_000L, t.get("margin")); assertEquals(2000L, t.get("marginBp"));
        assertEquals(0L, r.get("computedElements"));
        assertEquals(70_000L, ((Map<?, ?>) r.get("costByPeriod")).get("2026-12"));
        Doc fc2 = f.e.engine.create("ps", PsB1.FORECAST, ErpEnv.m("project", p.number(), "asOf", "2026-12-15"), List.of(ErpEnv.m("kind", "COST", "wbs", "1.1", "amount", 1L)), f.e.user);
        f.e.engine.transition("ps", PsB1.FORECAST, fc2.number(), "activate", Map.of(), f.e.user);
        assertEquals("SUPERSEDED", f.e.engine.get("ps", PsB1.FORECAST, fc.number(), f.e.user).status());
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("ps", PsB1.FORECAST, ErpEnv.m("project", p.number(), "asOf", "2026-12-15"), List.of(ErpEnv.m("kind", "COST", "wbs", "1", "amount", 1L)), f.e.user), "a parent element is not forecast");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("ps", PsB1.FORECAST, ErpEnv.m("project", p.number(), "asOf", "2026-12-15"), List.of(ErpEnv.m("kind", "REVENUE", "wbs", "1.1", "amount", 1L)), f.e.user), "revenue is project level");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("ps", PsB1.FORECAST, ErpEnv.m("project", p.number(), "asOf", "2026-12-15"), List.of(ErpEnv.m("kind", "COST", "wbs", "1.1", "period", "2026-13", "amount", 1L)), f.e.user), "bad period");
    }

    @Test void forecastRevenueFallsBackToTheBillingPlan() {
        Fix f = new Fix();
        Doc p = f.project();
        f.book(p, "1.1", 10_000L);
        Doc plan = f.e.engine.create("ps", PsDocTypes.BILLPLAN, ErpEnv.m("project", p.number(), "contractValue", 300_000L, "currency", "INR"), List.of(ErpEnv.m("name", "All", "percentBp", 10000L)), f.e.user);
        f.e.engine.transition("ps", PsDocTypes.BILLPLAN, plan.number(), "activate", Map.of(), f.e.user);
        Map<?, ?> t = (Map<?, ?>) f.e.forecast.report(p.number()).get("total");
        assertEquals("BILLING_PLAN", t.get("revenueSource")); assertEquals(300_000L, t.get("revenue"));
    }

    @Test void datesAreValidatedAndReportSlip() {
        Fix f = new Fix();
        Map<String, Object> ok = Fix.wbs("1.1", "Build", null, 100L); ok.put("finish", "2026-12-31"); ok.put("forecastFinish", "2027-01-15"); ok.put("actualStart", "2026-11-03");
        Doc p = f.project(List.of(ok));
        Map<String, Object> bad = Fix.wbs("1.1", "Build", null, 100L); bad.put("actualFinish", "2026-11-03");
        assertThrows(PlatformException.Invalid.class, () -> f.project(List.of(bad)), "finish without start");
        Map<String, Object> order = Fix.wbs("1.1", "Build", null, 100L); order.put("actualStart", "2026-11-05"); order.put("actualFinish", "2026-11-03");
        assertThrows(PlatformException.Invalid.class, () -> f.project(List.of(order)), "finish before start");
        Map<String, Object> future = Fix.wbs("1.1", "Build", null, 100L); future.put("actualStart", "2099-01-01");
        assertEquals("ACTIVE", f.project(List.of(future)).status(), "off: a future actual date is accepted");
        f.cfg(PsB1.CFG_DATES_STRICT, true);
        assertThrows(PlatformException.Invalid.class, () -> f.project(List.of(future)), "strict: no actual date in the future");
        Map<?, ?> row = (Map<?, ?>) ((List<?>) f.e.dates.report(p.number()).get("rows")).get(0);
        assertEquals(15L, row.get("slipDays")); assertEquals("2026-12-31", row.get("plannedFinish")); assertEquals(2L, row.get("startVarianceDays"));
    }

    @Test void progressMethodsNeedTheSwitchAndRollUpByWeight() {
        Fix f = new Fix();
        Map<String, Object> a = Fix.wbs("1.1", "Build", "1", 100_000L); a.put("progressMethod", "ZERO_FIFTY_HUNDRED"); a.put("actualStart", "2026-11-02");
        Map<String, Object> b = Fix.wbs("1.2", "Test", "1", 100_000L); b.put("progressMethod", "EFFORT"); b.put("estimatedHours", 40L);
        Map<String, Object> c = Fix.wbs("1.3", "Docs", "1", 50_000L); c.put("progressMethod", "ZERO_HUNDRED"); c.put("weight", 100L);
        List<Map<String, Object>> lines = List.of(Fix.wbs("1", "Phase", null, null), a, b, c);
        assertThrows(PlatformException.Invalid.class, () -> f.project(lines), "off: methods other than MANUAL are refused");
        f.cfg(PsB1.CFG_PROGRESS_METHODS, true);
        Map<String, Object> noEst = Fix.wbs("1.2", "Test", "1", 1L); noEst.put("progressMethod", "EFFORT");
        assertThrows(PlatformException.Invalid.class, () -> f.project(List.of(Fix.wbs("1", "P", null, null), noEst)), "EFFORT needs an estimate");
        Doc p = f.project(lines);
        f.e.entries.add(RevEnv.h("E1", "2026-11-04", p.number() + "/1.2", 10, "G3", true));
        Map<String, Object> m = f.e.progress.measure(p.number(), LocalDate.parse("2026-11-19"));
        Map<String, Long> bp = new java.util.HashMap<>();
        for (Object o : (List<?>) m.get("leaves")) { Map<?, ?> x = (Map<?, ?>) o; bp.put((String) x.get("wbs"), ((Number) x.get("percentBp")).longValue()); }
        assertEquals(5000L, bp.get("1.1")); assertEquals(2500L, bp.get("1.2")); assertEquals(0L, bp.get("1.3"));
        // weights 100000 / 100000 / 100: (5000*100000 + 2500*100000 + 0)/200100
        assertEquals(Math.round((5000.0 * 100_000 + 2500.0 * 100_000) / 200_100), ((Number) m.get("projectPercentBp")).longValue());
    }

    @Test void measuredProgressIsRecordedAsAProgressReportAndFeedsEarnedValue() {
        Fix f = new Fix();
        f.cfg(PsB1.CFG_PROGRESS_METHODS, true);
        Map<String, Object> a = Fix.wbs("1.1", "Build", null, 100_000L); a.put("progressMethod", "ZERO_HUNDRED"); a.put("actualStart", "2026-11-02"); a.put("actualFinish", "2026-11-10");
        Map<String, Object> m1 = Fix.wbs("1.2", "Open", null, 50_000L); m1.put("progressMethod", "MILESTONE");
        Doc p = f.project(List.of(a, m1));
        Map<String, Object> measured = f.e.progress.measure(p.number(), LocalDate.parse("2026-11-19"));
        List<Map<String, Object>> lines = f.e.progress.reportLines(measured);
        assertEquals(1, lines.size(), "the element without a milestone is left out, not set to 0");
        Doc rep = f.e.engine.create("ps", PsDocTypes.PROGRESS, ErpEnv.m("project", p.number(), "asOf", "2026-11-19"), lines, f.e.user);
        assertNotNull(rep.number());
        Map<?, ?> ev = (Map<?, ?>) f.e.evm.report(p.number(), LocalDate.parse("2026-11-19")).get("total");
        assertEquals(100_000L, ev.get("bcwp"));
    }

    @Test void activityAllocationDebitsTheProjectAndCreditsTheSender() {
        Fix f = new Fix();
        Doc p = f.project();
        String head0 = f.e.ledgerHead.get();
        f.e.refs.create("co", CoB1.ACTIVITY_TYPE, new ReferenceService.Change("IT-2026", true, Map.of("name", "IT support", "activityType", "IT-SUPPORT", "costCentre", "CC-IT", "method", "MANUAL", "pricePerHour", 1500L, "validFrom", "2026-01-01")), f.e.user);
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "postingDate", "2026-11-30", "period", "2026-11", "currency", "INR", "allocKind", "ACTIVITY", "senderCostCentre", "CC-IT", "activityType", "IT-SUPPORT");
        Doc a = f.e.engine.create("ps", PsB1.ALLOC, h, List.of(ErpEnv.m("project", p.number(), "wbs", "1.1", "hoursMilli", 10_500L), ErpEnv.m("project", p.number(), "wbs", "1.2", "hoursMilli", 2_000L)), f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("ps", PsB1.ALLOC, a.number(), "execute", Map.of(), f.e.user), "off by default");
        assertEquals(0, f.coActuals("CC-IT").size());
        f.cfg(PsB1.CFG_ALLOC, true);
        Doc x = f.e.engine.transition("ps", PsB1.ALLOC, a.number(), "execute", Map.of(), f.e.user);
        assertEquals("EXECUTED", x.status());
        assertEquals(15_750L + 3_000L, x.amount());
        assertEquals(-18_750L, f.coNet("CC-IT"), "sender credited");
        assertEquals(18_750L, f.coNet("CC-PRJ"), "project cost centre debited");
        long usage = f.e.p.records().of("co").list(RecordStore.Query.of(CoB1.ACT_USAGE).limit(100)).stream().filter(u -> "POSTED".equals(u.status())).mapToLong(u -> Data.lng(u.data(), "qtyMilli")).sum();
        assertEquals(12_500L, usage);
        Doc rv = f.e.engine.transition("ps", PsB1.ALLOC, a.number(), "reverse", Map.of("reason", "wrong hours (demo)"), f.e.user);
        assertEquals("REVERSED", rv.status());
        assertEquals(0L, f.coNet("CC-IT")); assertEquals(0L, f.coNet("CC-PRJ"));
        assertEquals(0L, f.e.p.records().of("co").list(RecordStore.Query.of(CoB1.ACT_USAGE).limit(100)).stream().filter(u -> "POSTED".equals(u.status())).count());
        assertEquals(head0, f.e.ledgerHead.get(), "management accounting only: the ledger chain is identical");
    }

    @Test void allocationFailsClosedWithoutAPriceOrOnBudgetOverrun() {
        Fix f = new Fix();
        f.cfg(PsB1.CFG_ALLOC, true);
        Doc p = f.project(List.of(Fix.wbs("1.1", "Build", null, 1_000L)));
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "postingDate", "2026-11-30", "period", "2026-11", "currency", "INR", "allocKind", "ACTIVITY", "senderCostCentre", "CC-IT", "activityType", "IT-SUPPORT");
        Doc a = f.e.engine.create("ps", PsB1.ALLOC, h, List.of(ErpEnv.m("project", p.number(), "wbs", "1.1", "hoursMilli", 1_000L)), f.e.user);
        PlatformException.Invalid no = assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("ps", PsB1.ALLOC, a.number(), "execute", Map.of(), f.e.user));
        assertTrue(no.getMessage().contains("no price"), no.getMessage());
        f.e.refs.create("co", CoB1.ACTIVITY_TYPE, new ReferenceService.Change("IT-2026", true, Map.of("name", "IT", "activityType", "IT-SUPPORT", "costCentre", "CC-IT", "method", "MANUAL", "pricePerHour", 5000L, "validFrom", "2026-01-01")), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("ps", PsB1.ALLOC, a.number(), "execute", Map.of(), f.e.user), "5000 for one hour exceeds the budget of 1000 (budget block is on by default)");
        assertEquals(0, f.coActuals("CC-IT").size(), "nothing partial is left behind in the record of the failed call");
        assertThrows(PlatformException.Invalid.class, () -> f.e.refs.create("co", CoB1.ACTIVITY_TYPE, new ReferenceService.Change("IT-OVER", true, Map.of("name", "IT", "activityType", "IT-SUPPORT", "costCentre", "CC-IT", "method", "MANUAL", "pricePerHour", 1L, "validFrom", "2026-06-01")), f.e.user), "overlapping validity is refused");
    }

    @Test void overheadSurchargeUsesBaseOrTheProjectCostOfThePeriodNeverAnAllocation() {
        Fix f = new Fix();
        f.cfg(PsB1.CFG_ALLOC, true);
        Doc p = f.project();
        f.book(p, "1.1", 40_000L);
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "postingDate", "2026-11-30", "period", "2026-11", "currency", "INR", "allocKind", "OVERHEAD", "senderCostCentre", "CC-IT", "overheadRate", "OH-DELIVERY");
        f.e.refs.create("ps", PsB1.OVERHEAD_RATE, new ReferenceService.Change("OH-DELIVERY", true, Map.of("name", "Delivery overhead (demo)", "rateBp", 1250L, "costElement", "OVERHEAD", "validFrom", "2026-01-01")), f.e.user);
        Doc a = f.e.engine.create("ps", PsB1.ALLOC, h, List.of(ErpEnv.m("project", p.number(), "wbs", "1.1")), f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("ps", PsB1.ALLOC, a.number(), "execute", Map.of(), f.e.user), "needs ps.alloc.overhead_enabled");
        f.cfg(PsB1.CFG_ALLOC_OVERHEAD, true);
        Doc x = f.e.engine.transition("ps", PsB1.ALLOC, a.number(), "execute", Map.of(), f.e.user);
        assertEquals(5_000L, x.amount(), "12.5 % of 40 000");
        Doc a2 = f.e.engine.create("ps", PsB1.ALLOC, h, List.of(ErpEnv.m("project", p.number(), "wbs", "1.1")), f.e.user);
        Doc y = f.e.engine.transition("ps", PsB1.ALLOC, a2.number(), "execute", Map.of(), f.e.user);
        assertEquals(5_000L, y.amount(), "the first surcharge is not part of the base of the second");
        Doc a3 = f.e.engine.create("ps", PsB1.ALLOC, h, List.of(ErpEnv.m("project", p.number(), "wbs", "1.2", "baseAmount", 1_001L)), f.e.user);
        assertEquals(125L, f.e.engine.transition("ps", PsB1.ALLOC, a3.number(), "execute", Map.of(), f.e.user).amount(), "125.125 rounds half up");
    }

    @Test void closingCockpitListsStepsAndTheDueListNamesWhatIsLate() {
        Fix f = new Fix();
        Doc p = f.project();
        Map<String, Object> c0 = f.e.period.cockpit("1000", "2026-11");
        List<?> steps0 = (List<?>) c0.get("steps");
        assertEquals(6, steps0.size());
        assertEquals("NOT_ENABLED", ((Map<?, ?>) steps0.get(0)).get("status")); assertEquals("NOT_ENABLED", ((Map<?, ?>) steps0.get(1)).get("status"));
        assertEquals("OPEN", ((Map<?, ?>) steps0.get(5)).get("status"), "no reconciliation signed off");
        assertNull(c0.get("verdict"));
        f.cfg(PsB1.CFG_CLOSING_REQUIRE, true); f.cfg(PsB1.CFG_FORECAST_MAX_AGE, 30L);
        Map<String, Object> c1 = f.e.period.cockpit("1000", "2026-11");
        assertEquals("OPEN", ((Map<?, ?>) ((List<?>) c1.get("steps")).get(3)).get("status"), "no forecast");
        assertEquals("NOT_READY", c1.get("verdict"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.period.cockpit("1000", "2026-13"));
        Doc bp = f.e.engine.create("ps", PsDocTypes.BILLPLAN, ErpEnv.m("project", p.number(), "contractValue", 100_000L, "currency", "INR"), List.of(ErpEnv.m("name", "Design", "percentBp", 10000L, "dueDate", "2026-11-15")), f.e.user);
        f.e.engine.transition("ps", PsDocTypes.BILLPLAN, bp.number(), "activate", Map.of(), f.e.user);
        Map<String, Object> due = f.e.period.dueList("1000");
        List<String> types = ((List<?>) due.get("items")).stream().map(o -> String.valueOf(((Map<?, ?>) o).get("type"))).toList();
        assertTrue(types.contains("MILESTONE_DUE"), types.toString()); assertTrue(types.contains("FORECAST_MISSING"), types.toString());
    }

    @Test void periodRunBooksLabourOnlyWhenSwitchedOnAndOnce() {
        Fix f = new Fix();
        Doc p = f.project();
        f.e.costRates.getClass();
        f.e.refs.create("co", CoDocTypes.COST_RATE, new ReferenceService.Change("R-G3", true, Map.of("grade", "G3", "costPerHour", 1000L, "billPerHour", 2000L, "currency", "INR", "validFrom", "2026-01-01")), f.e.user);
        f.e.entries.add(RevEnv.h("E1", "2026-11-04", p.number() + "/1.1", 8, "G3", true));
        Doc run = f.e.engine.create("ps", PsB1.PERIODRUN, ErpEnv.m("companyCode", "1000", "runDate", "2026-12-01", "period", "2026-11"), List.of(), f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("ps", PsB1.PERIODRUN, run.number(), "execute", Map.of(), f.e.user), "labour cost booking is off");
        f.cfg("ps.labour_cost.enabled", true);
        Doc done = f.e.engine.transition("ps", PsB1.PERIODRUN, run.number(), "execute", Map.of(), f.e.user);
        assertTrue(Data.str(done.data(), "result").contains("8000"), Data.str(done.data(), "result"));
        Doc run2 = f.e.engine.create("ps", PsB1.PERIODRUN, ErpEnv.m("companyCode", "1000", "runDate", "2026-12-02", "period", "2026-11"), List.of(), f.e.user);
        assertTrue(Data.str(f.e.engine.transition("ps", PsB1.PERIODRUN, run2.number(), "execute", Map.of(), f.e.user).data(), "result").contains("Booked 0"), "idempotent");
    }

    @Test void partnersMustNameAnExistingElementAndRole() {
        Fix f = new Fix();
        Doc p = f.project();
        f.e.refs.create("ps", PsB1.PARTNER_ROLE, new ReferenceService.Change("SPONSOR", true, Map.of("name", "Customer sponsor (demo)")), f.e.user);
        Doc ok = f.e.engine.create("ps", PsB1.PARTNER, ErpEnv.m("project", p.number(), "role", "SPONSOR", "name", "A. Rao (demo)", "email", "a@example.invalid"), List.of(), f.e.user);
        assertEquals("ACTIVE", ok.status());
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("ps", PsB1.PARTNER, ErpEnv.m("project", p.number(), "wbs", "9.9", "role", "SPONSOR", "name", "B (demo)"), List.of()  , f.e.user));
        assertFalse(f.e.engine.transition("ps", PsB1.PARTNER, ok.number(), "end", Map.of(), f.e.user).status().equals("ACTIVE"));
    }
}
