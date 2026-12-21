package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoW1;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Gap wave 1 Controlling over the real services (in-memory stores): CO-005 follows the Finance period, CO-022 close checklist item. */
class W1ControllingTest {
    static final class Fix {
        final W1Env e = W1Env.inMemory();

        Fix() { for (String c : new String[] {"CC-R1", "CC-ADM"}) e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change(c, true, Map.of("name", c, "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user); }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        Doc actual(String date, long amt) {
            return e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-R1", "companyCode", "1000", "postingDate", date, "costElement", "520100", "amount", amt, "currency", "INR", "description", "Cost (test)"), null);
        }
    }

    @Test void followingTheFinancePeriodRefusesAnActualInAClosedPeriodOnlyWhenSwitchedOn() {
        Fix f = new Fix();
        f.e.fiEnv.ledger.setPeriodStatus("1000", "2026-10", PeriodStatus.CLOSED, "t");
        assertEquals("POSTED", f.actual("2026-10-05", 100L).status(), "switch off: Controlling does not look at the Finance period (identical to before)");
        f.cfg(CoW1.CFG_FOLLOW_FI, true);
        PlatformException x = assertThrows(PlatformException.class, () -> f.actual("2026-10-06", 100L));
        assertTrue(x.getMessage().contains("Finance period"), x.getMessage());
        assertEquals("POSTED", f.actual("2026-11-06", 100L).status(), "an open period still takes the actual");
        assertTrue(f.e.fiPeriods.isClosed("1000", LocalDate.parse("2026-10-06")));
        assertTrue(f.e.fiPeriods.isClosed("1000", LocalDate.parse("2031-01-01")), "a period that does not exist counts as closed (fail closed)");
        f.e.fiEnv.ledger.setPeriodStatus("1000", "2026-10", PeriodStatus.OPEN, "t");
        assertEquals("POSTED", f.actual("2026-10-07", 100L).status(), "reopening the Finance period reopens Controlling");
    }

    @Test void theCloseChecklistHasAControllingItemThatFailsClosedWithoutASequenceAndPassesWhenTheSequenceRan() {
        Fix f = new Fix();
        f.e.refs.create("fi", FiDocTypes.CLOSE_TASK, new Change("T-CO", true, m("name", "Controlling runs complete", "kind", "AUTO", "check", CoW1.CLOSE_CHECK, "sequence", 1L)), f.e.user);
        Doc d = f.e.engine.transition("fi", FiDocTypes.CLOSERUN, f.e.create("fi", FiDocTypes.CLOSERUN, m("companyCode", "1000", "period", "2026-11"), null).number(), "start", Map.of(), f.e.user);
        d = f.e.engine.transition("fi", FiDocTypes.CLOSERUN, d.number(), "checks", Map.of(), f.e.user);
        @SuppressWarnings("unchecked") Map<String, Object> t = ((List<Map<String, Object>>) d.data().get("tasks")).get(0);
        assertEquals("FAILED", t.get("status"));
        assertTrue(String.valueOf(t.get("message")).contains("No active allocation sequence"));
        // a sequence of one cycle that has not run: still failing, naming the step
        f.e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-ADM", "companyCode", "1000", "postingDate", "2026-11-03", "costElement", "520100", "amount", 40_000L, "currency", "INR", "description", "Admin"), null);
        Doc cyc = f.e.create("co", CoDocTypes.CYCLE, m("name", "Admin", "senderCostCentre", "CC-ADM"), List.of(m("receiverCostCentre", "CC-R1", "weight", 1L)));
        f.e.refs.create("co", CoA1.ALLOC_SEQUENCE, new Change("MONTH-END", true, m("name", "Month end", "cycles", cyc.number())), f.e.user);
        d = f.e.engine.transition("fi", FiDocTypes.CLOSERUN, d.number(), "checks", Map.of(), f.e.user);
        @SuppressWarnings("unchecked") Map<String, Object> t2 = ((List<Map<String, Object>>) d.data().get("tasks")).get(0);
        assertEquals("FAILED", t2.get("status"));
        assertTrue(String.valueOf(t2.get("message")).contains("NOT_RUN"), String.valueOf(t2.get("message")));
        Doc run = f.e.create("co", CoDocTypes.RUN, m("companyCode", "1000", "cycle", cyc.number(), "period", "2026-11", "postingDate", "2026-11-30"), null);
        f.e.act("co", CoDocTypes.RUN, run.number(), "execute", f.e.user);
        d = f.e.engine.transition("fi", FiDocTypes.CLOSERUN, d.number(), "checks", Map.of(), f.e.user);
        @SuppressWarnings("unchecked") Map<String, Object> t3 = ((List<Map<String, Object>>) d.data().get("tasks")).get(0);
        assertEquals("DONE", t3.get("status"), String.valueOf(t3.get("message")));
    }

    static com.alphaxine.alphavyne.platform.migration.api.ImportContext cx(W1Env e, Map<String, String> legacy) {
        return new com.alphaxine.alphavyne.platform.migration.api.ImportContext() {
            public com.alphaxine.alphavyne.platform.security.Principal user() { return e.user; }
            public long batchId() { return 5; }
            public boolean dryRun() { return false; }
            public java.util.Optional<String> resolve(String importer, String key) { return java.util.Optional.ofNullable(legacy.get(importer + ":" + key)); }
        };
    }

    static Map<String, String> s(String... kv) { Map<String, String> m = new java.util.LinkedHashMap<>(); for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]); return m; }

    @Test void internalOrderAndOpeningActualImportersCreateThroughTheDocumentEngineAndHonourThePeriodRules() {
        Fix f = new Fix();
        var md = f.e.p.md();
        var io = new com.alphaxine.alphavyne.co.internal.migration.CoOpeningImporters.InternalOrderImporter(f.e.engine, f.e.p.org(), md);
        var oa = new com.alphaxine.alphavyne.co.internal.migration.CoOpeningImporters.OpeningActualImporter(f.e.engine, f.e.p.org(), md, f.e.coControls);
        assertEquals("co.intorder.import", io.permission()); assertEquals("co.coactual.import", oa.permission());
        var cx = cx(f.e, Map.of());
        var good = new com.alphaxine.alphavyne.platform.migration.api.ImportRow(1, s("orderKey", "LEG-1", "name", "Rollout", "orderType", "CAMPAIGN", "companyCode", "1000", "costCentre", "CC-ADM", "budget", "50000.00", "validFrom", "2026-04-01", "receiverCostCentre", "CC-R1"));
        var bad = new com.alphaxine.alphavyne.platform.migration.api.ImportRow(2, s("orderKey", "LEG-2", "name", "x", "orderType", "NOPE", "companyCode", "1000", "costCentre", "CC-ADM", "budget", "10.00", "validFrom", "2026-04-01"));
        io.validate(cx, List.of(good, bad));
        assertTrue(good.ok(), good.errors().toString()); assertTrue(!bad.ok());
        io.commit(cx, List.of(good));
        Doc order = f.e.engine.get("co", CoDocTypes.INTORDER, good.ref(), f.e.user);
        assertEquals("PLANNED", order.status()); assertEquals(5_000_000L, order.amount());
        var cx2 = cx(f.e, Map.of("CO_INTERNAL_ORDER:LEG-1", good.ref()));
        f.e.act("co", CoDocTypes.INTORDER, order.number(), "release", f.e.user);
        var a1 = new com.alphaxine.alphavyne.platform.migration.api.ImportRow(1, s("ref", "OA-1", "companyCode", "1000", "costCentre", "CC-ADM", "costElement", "520100", "postingDate", "2026-10-31", "amount", "120.50", "internalOrder", "LEG-1"));
        oa.validate(cx2, List.of(a1));
        assertTrue(a1.ok(), a1.errors().toString());
        oa.commit(cx2, List.of(a1));
        assertEquals(12_050L, f.e.engine.get("co", CoDocTypes.ACTUAL, a1.ref(), f.e.user).amount());
        // a closed Finance period is reported at validation, not as an abort at commit
        f.cfg(CoW1.CFG_FOLLOW_FI, true);
        f.e.fiEnv.ledger.setPeriodStatus("1000", "2026-10", PeriodStatus.CLOSED, "t");
        var a2 = new com.alphaxine.alphavyne.platform.migration.api.ImportRow(1, s("ref", "OA-2", "companyCode", "1000", "costCentre", "CC-R1", "costElement", "520100", "postingDate", "2026-10-31", "amount", "1.00"));
        oa.validate(cx2, List.of(a2));
        assertTrue(!a2.ok() && a2.errors().get(0).contains("Finance period"), a2.errors().toString());
        var neg = new com.alphaxine.alphavyne.platform.migration.api.ImportRow(1, s("ref", "OA-3", "companyCode", "1000", "costCentre", "CC-R1", "costElement", "520100", "postingDate", "2026-11-30", "amount", "0.00"));
        oa.validate(cx2, List.of(neg));
        assertTrue(!neg.ok());
    }

    private Doc approvedPlan(Fix f, long monthly) {
        Doc plan = f.e.create("co", CoDocTypes.PLAN, m("name", "Budget 2026", "companyCode", "1000", "year", "2026", "planKind", "BUDGET", "currency", "INR"), List.of(m("costCentre", "CC-R1", "costElement", "520100", "fixed", monthly, "fromMonth", 1L, "toMonth", 12L)));
        return f.e.engine.transition("co", CoDocTypes.PLAN, plan.number(), "approve", Map.of(), f.e.user);
    }

    @SuppressWarnings("unchecked")
    @Test void availabilityComparesPlanActualAndLevelsWithConfiguredThresholdsAndLabelsOnly() {
        Fix f = new Fix();
        Doc plan = approvedPlan(f, 10_000L);   // 120,000 for the year
        f.actual("2026-03-05", 90_000L);
        Map<String, Object> r = f.e.availability.costCentres("1000", 2026, plan.number(), 6, "CC-R1");
        Map<String, Object> row = ((List<Map<String, Object>>) r.get("rows")).get(0);
        assertEquals(120_000L, row.get("plan")); assertEquals(90_000L, row.get("actual")); assertEquals(30_000L, row.get("available")); assertEquals(7500L, row.get("usedBp"));
        assertEquals("OK", row.get("level"), "no warning level is set: the product ships none");
        assertEquals(150_000L, row.get("yearEndEstimate"), "actual 90,000 + plan of July to December 60,000");
        f.cfg(CoW1.CFG_AVAIL_WARN_BP, 7000L);
        assertEquals("WARN", ((List<Map<String, Object>>) f.e.availability.costCentres("1000", 2026, plan.number(), 6, null).get("rows")).get(0).get("level"));
        f.actual("2026-04-05", 40_000L);
        assertEquals("OVER", ((List<Map<String, Object>>) f.e.availability.costCentres("1000", 2026, plan.number(), 6, null).get("rows")).get(0).get("level"));
        assertTrue(f.e.availability.csv(f.e.availability.costCentres("1000", 2026, plan.number(), 6, null)).contains("CC-R1,120000,130000,0,-10000"));
        // a draft plan is not a basis; nothing was posted by the report
        Doc draft = f.e.create("co", CoDocTypes.PLAN, m("name", "Draft", "companyCode", "1000", "year", "2026", "planKind", "BUDGET", "currency", "INR", "version", "V9"), List.of(m("costCentre", "CC-R1", "costElement", "520100", "fixed", 1L, "fromMonth", 1L, "toMonth", 1L)));
        assertThrows(PlatformException.Invalid.class, () -> f.e.availability.costCentres("1000", 2026, draft.number(), 6, null));
        assertTrue(PdfBuilder.textOf(f.e.availability.variancePdf("1000", 2026, plan.number(), null, "Alphaxine (test)", "")).contains("Cost-centre variance report"));
    }

    @Test void scheduledReportsAreDownloadedAsCsvAndMailedOncePerMonthOnlyWhenSwitchedOn() {
        Fix f = new Fix();
        approvedPlan(f, 10_000L);
        f.actual("2026-11-05", 5_000L);
        assertEquals(6, f.e.scheduledReports.catalogue().size());
        var out = f.e.scheduledReports.render("CO_COST_CENTRE_ACTUALS", "1000", java.time.YearMonth.parse("2026-11"));
        assertTrue(new String(out.content()).contains("CC-R1") && out.fileName().endsWith(".csv"));
        assertTrue(new String(f.e.scheduledReports.render("TRIAL_BALANCE", "1000", java.time.YearMonth.parse("2026-11")).content()).startsWith("company,asOf,account"));
        assertTrue(new String(f.e.scheduledReports.render("CO_PLAN_LINES", "1000", java.time.YearMonth.parse("2026-11")).content()).contains("520100"));
        assertThrows(PlatformException.NotFound.class, () -> f.e.scheduledReports.render("NOPE", "1000", java.time.YearMonth.parse("2026-11")));
        // a schedule is validated like master data
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.refs.create("fi", com.alphaxine.alphavyne.fi.api.FiW1.REPORT_SCHEDULE, new Change("S0", true, m("companyCode", "1000", "report", "NOPE", "recipients", "not-an-address", "dayOfMonth", 31L)), f.e.user)).getMessage().contains("no report"));
        f.e.refs.create("fi", com.alphaxine.alphavyne.fi.api.FiW1.REPORT_SCHEDULE, new Change("S1", true, m("companyCode", "1000", "report", "CO_COST_CENTRE_ACTUALS", "recipients", "cfo@example.com, controller@example.com", "dayOfMonth", 5L)), f.e.user);
        LocalDate day = LocalDate.parse("2026-12-06");
        assertTrue(f.e.scheduledReports.runDue(day).isEmpty(), "switch off: nothing is sent");
        f.cfg(com.alphaxine.alphavyne.fi.api.FiW1.CFG_REPORT_SCHEDULE, true);
        assertTrue(f.e.scheduledReports.runDue(LocalDate.parse("2026-12-04")).isEmpty(), "before the day of the month");
        f.e.mailOn = false;
        assertTrue(f.e.scheduledReports.runDue(day).get(0).contains("mail is switched off"));
        assertEquals(0, f.e.sentMail.size());
        f.e.mailOn = true;
        assertTrue(f.e.scheduledReports.runDue(day).get(0).contains("SENT"));
        assertEquals(1, f.e.sentMail.size());
        assertEquals(List.of("cfo@example.com", "controller@example.com"), f.e.sentMail.get(0).to());
        assertEquals(com.alphaxine.alphavyne.platform.mail.api.MailRequest.Origin.INTERNAL_JOB, f.e.sentMail.get(0).origin());
        f.e.scheduledReports.runDue(day);
        assertEquals(1, f.e.sentMail.size(), "the second pass of the same month sends nothing (idempotency key)");
    }

    @Test void theScheduledPeriodRunsExecuteASequenceInOrderAndCostingWithoutReleaseOnlyWhenOptedInAndOnlyOnce() {
        Fix f = new Fix();
        f.e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-ADM", "companyCode", "1000", "postingDate", "2026-10-03", "costElement", "520100", "amount", 40_000L, "currency", "INR", "description", "Admin"), null);
        Doc cyc = f.e.create("co", CoDocTypes.CYCLE, m("name", "Admin", "senderCostCentre", "CC-ADM"), List.of(m("receiverCostCentre", "CC-R1", "weight", 1L)));
        f.e.refs.create("co", CoA1.ALLOC_SEQUENCE, new Change("MONTH-END", true, m("name", "Month end", "cycles", cyc.number() + ",ACY-MISSING")), f.e.user);
        f.e.refs.create("co", CoW1.SCHEDULED_RUN, new Change("R1", true, m("companyCode", "1000", "runKind", "SEQUENCE", "target", "MONTH-END", "dayOfMonth", 3L)), f.e.user);
        f.e.refs.create("co", CoW1.SCHEDULED_RUN, new Change("R2", true, m("companyCode", "1000", "runKind", "COSTING", "target", "1010", "dayOfMonth", 3L)), f.e.user);
        var job = new com.alphaxine.alphavyne.co.internal.service.CoW1Jobs(f.e.p.records(), f.e.p.config(), f.e.engine, f.e.p.clock(), f.e.p.org());
        LocalDate day = LocalDate.parse("2026-11-05");
        assertTrue(job.runOnce(day).isEmpty(), "switch off");
        f.cfg(CoW1.CFG_JOB_PERIOD_RUNS, true);
        assertTrue(job.runOnce(LocalDate.parse("2026-11-02")).isEmpty(), "before the day of the month");
        List<String> done = job.runOnce(day);
        assertTrue(done.stream().anyMatch(x -> x.contains("2026-10") && x.contains("EXECUTED") && x.contains(cyc.number())), done.toString());
        assertTrue(done.stream().anyMatch(x -> x.contains("ACY-MISSING") && x.contains("stops here")), "the sequence stops at a cycle that is not there: " + done);
        assertTrue(done.stream().anyMatch(x -> x.contains("costing 1010 2026-10-31") && x.contains("not released")), done.toString());
        assertEquals("NO", f.e.p.records().of("co").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CoDocTypes.COSTRUN).limit(10)).get(0).data().get("release"));
        List<String> second = job.runOnce(day);
        assertEquals(1, second.size(), "a second pass only repeats the stop line: " + second);
    }

    @Test void costRatesChangeOnlyThroughASecondPersonWhenChangeControlIsOn() {
        Fix f = new Fix();
        Map<String, Object> rate = m("name", "Senior", "grade", "SENIOR", "costPerHour", 100_000L, "billPerHour", 150_000L, "currency", "INR", "validFrom", "2026-01-01");
        f.e.refs.create("co", CoDocTypes.COST_RATE, new Change("R1", true, rate), f.e.user);
        f.e.refs.update("co", CoDocTypes.COST_RATE, "R1", new Change("R1", null, m("name", "Senior", "grade", "SENIOR", "costPerHour", 110_000L, "billPerHour", 150_000L, "currency", "INR", "validFrom", "2026-01-01")), f.e.user);
        f.cfg(CoW1.CFG_COSTRATE_CONTROL, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.refs.update("co", CoDocTypes.COST_RATE, "R1", new Change("R1", null, m("name", "Senior", "grade", "SENIOR", "costPerHour", 120_000L, "billPerHour", 150_000L, "currency", "INR", "validFrom", "2026-01-01")), f.e.user)).getMessage().contains("Change control is on"));
        Doc mc = f.e.create("fi", com.alphaxine.alphavyne.fi.api.FiA1.MASTER_CHANGE, m("kind", "COST_RATE", "code", "r1", "fieldsText", "costPerHour=120000", "reason", "annual revision"), null);
        assertEquals(110_000L, Data.lng(f.e.refs.find("co", CoDocTypes.COST_RATE, "R1").orElseThrow().data(), "costPerHour"), "a request changes nothing by itself");
        assertTrue(assertThrows(PlatformException.Forbidden.class, () -> f.e.act("fi", com.alphaxine.alphavyne.fi.api.FiA1.MASTER_CHANGE, mc.number(), "apply", f.e.user)).getMessage().contains("second person"));
        f.e.act("fi", com.alphaxine.alphavyne.fi.api.FiA1.MASTER_CHANGE, mc.number(), "apply", f.e.approver);
        assertEquals(120_000L, Data.lng(f.e.refs.find("co", CoDocTypes.COST_RATE, "R1").orElseThrow().data(), "costPerHour"));
        assertEquals("SENIOR", Data.str(f.e.refs.find("co", CoDocTypes.COST_RATE, "R1").orElseThrow().data(), "grade"));
    }

    @Test void aRepostingCycleMovesOnlyTheChosenPrimaryElementsAndKeepsThemAndNeedsTheRange() {
        Fix f = new Fix();
        f.e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-ADM", "companyCode", "1000", "postingDate", "2026-11-03", "costElement", "520100", "amount", 40_000L, "currency", "INR", "description", "Salaries"), null);
        f.e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-ADM", "companyCode", "1000", "postingDate", "2026-11-04", "costElement", "520200", "amount", 9_000L, "currency", "INR", "description", "Travel booked wrongly"), null);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("co", CoDocTypes.CYCLE, m("name", "Repost", "method", "REPOSTING", "senderCostCentre", "CC-ADM"), List.of(m("receiverCostCentre", "CC-R1", "weight", 1L))), "the range is required");
        Doc cyc = f.e.create("co", CoDocTypes.CYCLE, m("name", "Repost travel", "method", "REPOSTING", "senderCostCentre", "CC-ADM", "elementFrom", "520200", "elementTo", "520200"), List.of(m("receiverCostCentre", "CC-R1", "weight", 1L)));
        Doc run = f.e.create("co", CoDocTypes.RUN, m("companyCode", "1000", "cycle", cyc.number(), "period", "2026-11", "postingDate", "2026-11-30"), null);
        Doc done = f.e.act("co", CoDocTypes.RUN, run.number(), "execute", f.e.user);
        assertEquals("EXECUTED", done.status());
        assertEquals(9_000L, done.amount(), "only the travel element moved");
        long onR1 = f.e.p.records().of("co").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CoDocTypes.ACTUAL).company("1000").data("costCentre", "CC-R1").limit(100)).stream().filter(a -> "520200".equals(a.data().get("costElement"))).mapToLong(Doc::amount).sum();
        assertEquals(9_000L, onR1, "the receiver shows the original cost element, not a secondary one");
    }

    @SuppressWarnings("unchecked")
    @Test void plansOfSeveralYearsAreShownSideBySideWithTheActualOfEachYear() {
        Fix f = new Fix();
        approvedPlan(f, 10_000L);   // 2026
        Doc p27 = f.e.create("co", CoDocTypes.PLAN, m("name", "Budget 2027", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR"), List.of(m("costCentre", "CC-R1", "costElement", "520100", "fixed", 12_000L, "fromMonth", 1L, "toMonth", 12L)));
        f.e.engine.transition("co", CoDocTypes.PLAN, p27.number(), "approve", Map.of(), f.e.user);
        f.actual("2026-03-05", 90_000L);
        Map<String, Object> r = f.e.multiYear.report("1000", 2026, 2028, "BUDGET", null);
        Map<String, Object> row = ((List<Map<String, Object>>) r.get("rows")).get(0);
        assertEquals(120_000L + 144_000L, row.get("planTotal"));
        assertEquals(90_000L, row.get("actualTotal"));
        List<Map<String, Object>> plans = (List<Map<String, Object>>) r.get("plans");
        assertTrue(String.valueOf(plans.get(2).get("note")).contains("no approved budget"), "2028 has no plan and says so");
        assertThrows(PlatformException.Invalid.class, () -> f.e.multiYear.report("1000", 2028, 2026, "BUDGET", null));
    }

    @SuppressWarnings("unchecked")
    @Test void theVarianceToolNamesTheCostCentresFarthestFromThePlanAndRefusesOtherCompanies() {
        Fix f = new Fix();
        Doc plan = approvedPlan(f, 10_000L);
        f.actual("2026-03-05", 90_000L);
        var tool = new com.alphaxine.alphavyne.co.internal.service.CoVarianceAiTool(f.e.availability);
        assertEquals("co.availability.read", tool.requiredPermission());
        Map<String, Object> r = (Map<String, Object>) tool.execute(Map.of("companyCode", "1000", "year", 2026, "plan", plan.number(), "asOfMonth", 6), f.e.user);
        Map<String, Object> first = ((List<Map<String, Object>>) r.get("costCentres")).get(0);
        assertEquals("CC-R1", first.get("costCentre"));
        assertEquals(-30_000L, first.get("difference"));
        assertTrue(String.valueOf(first.get("statement")).contains("below the full-year plan"));
        assertThrows(PlatformException.Invalid.class, () -> tool.execute(Map.of("companyCode", "1000"), f.e.user));
    }

    @SuppressWarnings("unchecked")
    @Test void revenueAndMarginTargetsAreComparedWithTheProfitabilityActuals() {
        Fix f = new Fix();
        f.e.paSources.add((company, from, to) -> List.of(new com.alphaxine.alphavyne.co.api.ProfitabilitySource.Fact("SD", com.alphaxine.alphavyne.co.api.ProfitabilitySource.Kind.REVENUE, "B-1", LocalDate.parse("2026-05-05"), "INR", "P", "C1", null, null, 100_000L),
                new com.alphaxine.alphavyne.co.api.ProfitabilitySource.Fact("SD", com.alphaxine.alphavyne.co.api.ProfitabilitySource.Kind.COGS, "B-1", LocalDate.parse("2026-05-05"), "INR", "P", "C1", null, null, 70_000L)));
        f.e.refs.create("co", CoW1.PA_TARGET, new Change("T1", true, m("companyCode", "1000", "year", 2026L, "by", "customer", "key", "C1", "revenue", 150_000L, "marginBp", 4000L, "currency", "INR")), f.e.user);
        f.e.refs.create("co", CoW1.PA_TARGET, new Change("T2", true, m("companyCode", "1000", "year", 2026L, "by", "customer", "key", "C9", "revenue", 10_000L, "marginBp", 2000L, "currency", "INR")), f.e.user);
        var svc = new com.alphaxine.alphavyne.co.internal.service.CoPaTargetService(f.e.p.records(), new com.alphaxine.alphavyne.co.internal.service.ProfitabilityService(f.e.paSources, f.e.p.config()));
        Map<String, Object> r = svc.report("1000", 2026, null);
        assertEquals(2L, r.get("targets"));
        Map<String, Object> t2 = ((List<Map<String, Object>>) r.get("rows")).stream().filter(x -> "C9".equals(x.get("key"))).findFirst().orElseThrow();
        assertEquals(0L, t2.get("actualRevenue"));
        assertEquals(null, t2.get("actualMarginBp"));
        Map<String, Object> t1 = ((List<Map<String, Object>>) r.get("rows")).stream().filter(x -> "C1".equals(x.get("key"))).findFirst().orElseThrow();
        assertEquals(100_000L, t1.get("actualRevenue"));
        assertEquals(-50_000L, t1.get("revenueVariance"));
        assertEquals(3000L, t1.get("actualMarginBp"));
        assertEquals(true, t1.get("marginBelowTarget"));
        assertEquals(1L, r.get("belowTarget"));
        assertThrows(PlatformException.Invalid.class, () -> svc.report("", 2026, null));
    }
}
