package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * WP-04 (CR-04): grade cost rates, hours-based project margin, quote costing on grade cost. Real services over in-memory stores, hand-computed figures, clock fixed at 2026-11-19.
 * Rates used: grade G2 costs 500.00 per hour until 2026-11-17 and 600.00 per hour from 2026-11-18 (bill rate 1,200.00 / 1,400.00), all in minor units below.
 */
class Wave8GradeCostTest {
    static final class Fix {
        final SalesExtFixture f = new SalesExtFixture();
        final ErpEnv e = f.e;
        final String customer = f.customer;
        Doc project, anna;

        Fix() {
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
            rate("G2-A", "G2", 50_000L, 120_000L, "INR", "2026-04-01", "2026-11-17");
            rate("G2-B", "G2", 60_000L, 140_000L, "INR", "2026-11-18", null);
            project = project(5_000_000L, 5_000_000L);
            anna = employee("Anna", "G2");
        }

        Doc rate(String code, String grade, long cost, Long bill, String cur, String from, String to) {
            Map<String, Object> m = ErpEnv.m("grade", grade, "costPerHour", cost, "currency", cur, "validFrom", from);
            if (bill != null) m.put("billPerHour", bill);
            if (to != null) m.put("validTo", to);
            return e.refs.create("co", CoDocTypes.COST_RATE, new ReferenceService.Change(code, true, m), e.user);
        }

        Doc project(long budget1, long budget2) {
            Doc p = e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Implementation (demo)", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "customer", customer),
                    List.of(ErpEnv.m("wbs", "1", "name", "Work"), ErpEnv.m("wbs", "1.1", "name", "Design", "parent", "1", "budget", budget1), ErpEnv.m("wbs", "1.2", "name", "Build", "parent", "1", "budget", budget2)));
            return e.act("ps", PsDocTypes.PROJECT, p.number(), "release", e.user);
        }

        Doc employee(String name, String grade) {
            Map<String, Object> h = ErpEnv.m("name", name + " (demo)", "companyCode", "1000", "costCentre", "CC-PRJ", "position", "Consultant", "employmentType", "PERMANENT", "joiningDate", "2025-04-01");
            if (grade != null) h.put("grade", grade);
            return e.create("hcm", HcmDocTypes.EMPLOYEE, h, null);
        }

        /** Week of Monday 2026-11-16: 8 h on 11-16, 7.5 h on 11-17 (old rate), 8 h on 11-18 (new rate). */
        Doc sheet(Doc who, Project prj) { return sheet(who, "2026-11-16", prj.act("1.1"), prj.act("1.1"), prj.act("1.2")); }

        Doc sheet(Doc who, String week, String a1, String a2, String a3) {
            LocalDate w = LocalDate.parse(week);
            Doc t = e.create("hcm", HcmDocTypes.TIMESHEET, ErpEnv.m("employee", who.number(), "weekStart", week), List.of(ErpEnv.m("date", w.toString(), "hours", 8L, "activity", a1), ErpEnv.m("date", w.plusDays(1).toString(), "hours", "7.5", "activity", a2), ErpEnv.m("date", w.plusDays(2).toString(), "hours", 8L, "activity", a3)));
            e.act("hcm", HcmDocTypes.TIMESHEET, t.number(), "submit", e.user);
            return t;
        }

        Doc approve(Doc t) { return e.act("hcm", HcmDocTypes.TIMESHEET, t.number(), "approve", e.user); }

        Map<String, Object> preview() { return e.labourCost.preview(project.number(), null, null); }

        record Project(Doc doc) { String act(String wbs) { return doc.number() + "/" + wbs; } }

        Project prj() { return new Project(project); }

        @SuppressWarnings("unchecked")
        static Map<String, Object> total(Map<String, Object> analysis, String currency) { return ((List<Map<String, Object>>) analysis.get("totals")).stream().filter(t -> currency.equals(t.get("currency"))).findFirst().orElseThrow(); }

        Map<String, Object> margin() { return e.profitability.analyse("1000", null, null, "project", null); }

        @SuppressWarnings("unchecked")
        Map<String, Object> projectRow(Map<String, Object> analysis) { return ((List<Map<String, Object>>) analysis.get("rows")).stream().filter(r -> project.number().equals(r.get("key"))).findFirst().orElseThrow(); }

        void invoice(long net) { e.projectBilling.issue(new ProjectBillingApi.Invoice("1000", LocalDate.of(2026, 11, 20), "INR", customer, net, 0L, project.number(), null, "STAGE", null, "demo"), e.user); }

        Doc subcontract(long amount) {
            return e.create("ps", PsDocTypes.COST, ErpEnv.m("project", project.number(), "wbs", "1.1", "companyCode", "1000", "postingDate", "2026-11-10", "amount", amount, "currency", "INR", "costElement", "Subcontract (demo)"), null);
        }
    }

    // ---- the rate -----------------------------------------------------------------------------------------------------------------------

    @Test void hoursTimesRateRoundsHalfUpToWholeMinorUnits() {
        assertEquals(400_000L, CostRateApi.value(8_000, 50_000));
        assertEquals(1L, CostRateApi.value(1, 500), "0.5 rounds up");
        assertEquals(0L, CostRateApi.value(1, 499), "0.499 rounds down");
        assertEquals(16_650L, CostRateApi.value(333, 50_001), "0.333 h of 500.01 = 166.50333 -> 16650 (minor units)");
    }

    @Test void aRateIsResolvedAtTheWorkDateAndAChangeNeverRewritesHistory() {
        Fix x = new Fix();
        var old = x.e.costRates.rate("1000", "G2", LocalDate.parse("2026-11-17")).orElseThrow();
        var neu = x.e.costRates.rate("1000", "g2", LocalDate.parse("2026-11-18")).orElseThrow();
        assertEquals(50_000L, old.costPerHourMinor()); assertEquals(120_000L, old.billPerHourMinor());
        assertEquals(60_000L, neu.costPerHourMinor(), "grade match ignores case"); assertEquals("G2-B", neu.code());
        assertTrue(x.e.costRates.rate("1000", "G2", LocalDate.parse("2026-03-31")).isEmpty(), "before the first rate: no rate, not zero");
        assertTrue(x.e.costRates.rate("1000", "G7", LocalDate.parse("2026-11-18")).isEmpty());
        assertTrue(x.e.costRates.rate("1000", " ", LocalDate.parse("2026-11-18")).isEmpty());
        // a rate tied to a company applies to that company only; a blank company means all
        x.e.refs.create("co", CoDocTypes.COST_RATE, new ReferenceService.Change("G9-X", true, ErpEnv.m("grade", "G9", "costPerHour", 1L, "currency", "INR", "validFrom", "2026-01-01", "companyCode", "1000")), x.e.user);
        assertEquals(1L, x.e.costRates.rate("1000", "G9", LocalDate.parse("2026-11-18")).orElseThrow().costPerHourMinor());
        assertTrue(x.e.costRates.rate(null, "G9", LocalDate.parse("2026-11-18")).isEmpty(), "no company given: only blank-company rows can match");
        assertEquals(60_000L, x.e.costRates.rate(null, "G2", LocalDate.parse("2026-11-18")).orElseThrow().costPerHourMinor(), "a blank-company row applies to every company");
        // an inactive rate is ignored
        x.e.refs.update("co", CoDocTypes.COST_RATE, "G2-B", new ReferenceService.Change("G2-B", false, null), x.e.user);
        assertTrue(x.e.costRates.rate("1000", "G2", LocalDate.parse("2026-11-18")).isEmpty());
    }

    @Test void twoRatesCoveringTheSameDayAreRefusedNotPicked() {
        Fix x = new Fix();
        x.rate("G2-C", "G2", 70_000L, null, "INR", "2026-11-01", null);
        PlatformException.Invalid e = assertThrows(PlatformException.Invalid.class, () -> x.e.costRates.rate("1000", "G2", LocalDate.parse("2026-11-18")));
        assertTrue(e.getMessage().contains("G2-B") && e.getMessage().contains("G2-C"), e.getMessage());
    }

    // ---- the employee grade and the approval -------------------------------------------------------------------------------------------

    @Test void anEmployeeWithoutAGradeBlocksTimesheetApprovalWithAClearMessage() {
        Fix x = new Fix();
        Doc nobody = x.employee("Nobody", null);
        Doc t = x.sheet(nobody, "2026-11-16", x.prj().act("1.1"), x.prj().act("1.1"), x.prj().act("1.1"));
        PlatformException.Invalid e = assertThrows(PlatformException.Invalid.class, () -> x.approve(t));
        assertTrue(e.getMessage().contains(nobody.number()) && e.getMessage().contains("has no grade") && e.getMessage().contains(t.number()), e.getMessage());
        assertEquals("SUBMITTED", x.e.engine.get("hcm", HcmDocTypes.TIMESHEET, t.number(), x.e.user).status(), "still waiting, not approved with a null margin");
        // setting the grade (a change of job records it in the history) lets the approval through and stamps the grade on the sheet
        x.e.engine.transition("hcm", HcmDocTypes.EMPLOYEE, nobody.number(), "changejob", ErpEnv.m("effectiveDate", "2026-11-19", "changeType", "OTHER", "grade", "G2"), x.e.user);
        Doc approved = x.approve(t);
        assertEquals("APPROVED", approved.status());
        assertEquals("G2", Data.str(approved.data(), "gradeAtApproval"));
        assertEquals("G2", x.e.labour.approvedHours(null, null, null).get(0).grade());
    }

    @Test void onTheGoodsBasisTheApprovalIsNotBlockedAndHoursAreNeverGuessedLater() {
        Fix x = new Fix();
        x.e.p.config().values.put(CostRateApi.MARGIN_BASIS, "GOODS");
        Doc nobody = x.employee("Nobody", null);
        Doc t = x.approve(x.sheet(nobody, "2026-11-16", x.prj().act("1.1"), x.prj().act("1.1"), x.prj().act("1.1")));
        assertNull(Data.str(t.data(), "gradeAtApproval"));
        // the switch to HOURS later: a sheet approved without a stamp is reported unrated, the employee's grade is not looked up and used
        x.e.engine.transition("hcm", HcmDocTypes.EMPLOYEE, nobody.number(), "changejob", ErpEnv.m("effectiveDate", "2026-11-19", "changeType", "OTHER", "grade", "G2"), x.e.user);
        x.e.p.config().values.put(CostRateApi.MARGIN_BASIS, "HOURS");
        Map<String, Object> pv = x.preview();
        assertEquals(23_500L, ((Number) pv.get("unratedHoursMilli")).longValue());
        assertEquals(0L, ((Number) pv.get("bookableCost")).longValue());
        x.e.p.config().values.put(CostRateApi.MARGIN_BASIS, "HOUR");
        assertThrows(PlatformException.Invalid.class, () -> x.margin(), "a typo in the basis is refused, it does not switch the formula");
    }

    // ---- the labour cost of a project ----------------------------------------------------------------------------------------------

    @Test
    @SuppressWarnings("unchecked")
    void threeLineTimesheetIsValuedByWorkDateAtTheGradeRate() {
        Fix x = new Fix();
        x.approve(x.sheet(x.anna, x.prj()));
        Map<String, Object> pv = x.preview();
        List<Map<String, Object>> lines = (List<Map<String, Object>>) pv.get("lines");
        assertEquals(3, lines.size());
        assertEquals(400_000L, Data.lng(lines.get(0), "cost"), "8 h on 11-16 at 500.00");
        assertEquals(375_000L, Data.lng(lines.get(1), "cost"), "7.5 h on 11-17 at 500.00");
        assertEquals(480_000L, Data.lng(lines.get(2), "cost"), "8 h on 11-18 at the new rate 600.00");
        assertEquals("G2-A", lines.get(1).get("rate")); assertEquals("G2-B", lines.get(2).get("rate"));
        assertEquals("1.1", lines.get(1).get("wbs")); assertEquals("1.2", lines.get(2).get("wbs"));
        assertEquals(1_255_000L, ((Number) pv.get("bookableCost")).longValue());
        assertEquals(23_500L, ((Number) pv.get("totalHoursMilli")).longValue());
        assertEquals(8L * 120_000 + 7_500L * 120 + 8L * 140_000, ((Number) pv.get("bookableBillValue")).longValue(), "valued at bill rate as well: 960,000 + 900,000 + 1,120,000 = 2,980,000");
        // a period filter narrows it
        assertEquals(1, ((List<?>) x.e.labourCost.preview(x.project.number(), LocalDate.parse("2026-11-18"), null).get("lines")).size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void hoursWithoutARateAreListedAsUnratedNeverCostedAtZero() {
        Fix x = new Fix();
        Doc g9 = x.employee("Gee", "G9");
        x.approve(x.sheet(g9, x.prj()));
        x.approve(x.sheet(x.anna, "2026-11-23", x.prj().act("1.1"), x.prj().act("1.1"), x.prj().act("1.1")));
        Map<String, Object> pv = x.preview();
        assertEquals(23_500L, ((Number) pv.get("unratedHoursMilli")).longValue());
        assertEquals(3, ((List<Map<String, Object>>) pv.get("lines")).stream().filter(l -> "NO_RATE".equals(l.get("status"))).count());
        x.invoice(2_000_000L);
        Map<String, Object> m = x.margin();
        assertEquals(23_500L, Data.lng(Fix.total(m, "INR"), "unratedHoursMilli"));
        assertEquals(1, ((List<?>) m.get("warnings")).size());
        assertTrue(String.valueOf(((List<?>) m.get("warnings")).get(0)).contains("23.500 hours"), String.valueOf(m.get("warnings")));
        assertEquals(1_410_000L, Data.lng(Fix.total(m, "INR"), "labour"), "only Anna's week 2026-11-23 (all at the new rate 600.00/h = 60,000 minor) is in the labour cost: 23.5 h x 60,000");
    }

    @Test void activitiesThatDoNotNameAProjectAndWbsAreNotGuessed() {
        Fix x = new Fix();
        x.approve(x.sheet(x.anna, "2026-11-16", x.project.number() + "/9.9", x.project.number(), "SOMETHING-ELSE"));
        Map<String, Object> pv = x.preview();
        @SuppressWarnings("unchecked") List<Map<String, Object>> lines = (List<Map<String, Object>>) pv.get("lines");
        assertEquals(2, lines.size(), "SOMETHING-ELSE is not a project and is not listed");
        assertEquals("NO_WBS", lines.get(0).get("status"), "9.9 is not an element of the project");
        assertEquals("NO_WBS", lines.get(1).get("status"), "the project has two leaf elements, so the bare project number does not say where");
        Doc one = x.e.act("ps", PsDocTypes.PROJECT, x.e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Small (demo)", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ"), List.of(ErpEnv.m("wbs", "1", "name", "All", "budget", 9_000_000L))).number(), "release", x.e.user);
        x.approve(x.sheet(x.employee("Solo", "G2"), "2026-11-16", one.number(), one.number(), one.number()));
        assertEquals("1", Data.str(((List<Map<String, Object>>) x.e.labourCost.preview(one.number(), null, null).get("lines")).get(0), "wbs"), "a single leaf element is the only place the hours can go");
    }

    // ---- the margin -----------------------------------------------------------------------------------------------------------------------

    @Test void projectMarginIsRevenueLessHoursAtGradeRateLessPostedProjectCostAndMatchesTheHandComputation() {
        Fix x = new Fix();
        x.approve(x.sheet(x.anna, x.prj()));
        x.invoice(2_000_000L);
        x.subcontract(100_000L);
        Map<String, Object> m = x.margin();
        Map<String, Object> r = x.projectRow(m);
        assertEquals("HOURS", m.get("basis"));
        assertEquals(2_000_000L, Data.lng(r, "revenue"));
        assertEquals(1_255_000L, Data.lng(r, "labour"));
        assertEquals(100_000L, Data.lng(r, "projectCost"));
        assertEquals(0L, Data.lng(r, "cogs"));
        assertEquals(645_000L, Data.lng(r, "margin"), "2,000,000 - 1,255,000 - 100,000");
        assertEquals(3_225L, Data.lng(r, "marginBp"));
        assertEquals(0L, Data.lng(r, "unratedHoursMilli"));
        assertTrue(((List<?>) m.get("warnings")).isEmpty());
        assertTrue(String.valueOf(m.get("assumption")).contains("labour cost"));
    }

    @Test void theGoodsBasisRestoresThePreviousFormulaExactly() {
        Fix x = new Fix();
        x.approve(x.sheet(x.anna, x.prj()));
        x.invoice(2_000_000L);
        x.subcontract(100_000L);
        x.e.p.config().values.put(CostRateApi.MARGIN_BASIS, "GOODS");
        Map<String, Object> m = x.margin();
        Map<String, Object> r = x.projectRow(m);
        assertEquals("GOODS", m.get("basis"));
        assertEquals(1_900_000L, Data.lng(r, "margin"), "revenue - posted project cost, labour not costed");
        assertEquals(0L, Data.lng(r, "labour"));
        assertEquals(0L, Data.lng(r, "unratedHoursMilli"));
        assertFalse(String.valueOf(m.get("assumption")).contains("labour cost."), "the text describes the GOODS formula");
    }

    // ---- booking to Controlling -------------------------------------------------------------------------------------------------------

    @Test void bookingIsOffByDefaultAndWithItOffNothingChanges() {
        Fix x = new Fix();
        x.approve(x.sheet(x.anna, x.prj()));
        String head = x.e.ledgerHead.get();
        PlatformException.Conflict e = assertThrows(PlatformException.Conflict.class, () -> x.e.labourCost.book(x.project.number(), null, null, x.e.user));
        assertTrue(e.getMessage().contains("ps.labour_cost.enabled"));
        assertEquals(0L, ((Number) x.e.projects.budgetVsActual(x.project.number()).get("totalActual")).longValue());
        assertEquals(head, x.e.ledgerHead.get(), "the ledger is byte-identical");
    }

    @Test
    @SuppressWarnings("unchecked")
    void bookingCreatesLabourCostInControllingOnTheProjectCostCentreIdempotentlyAndNeverPostsTheLedger() {
        Fix x = new Fix();
        x.e.p.config().values.put("ps.labour_cost.enabled", true);
        x.approve(x.sheet(x.anna, x.prj()));
        x.invoice(2_000_000L);
        String head = x.e.ledgerHead.get();
        Map<String, Object> r = x.e.labourCost.book(x.project.number(), null, null, x.e.user);
        assertEquals(1_255_000L, ((Number) r.get("bookedTotal")).longValue());
        List<Map<String, Object>> booked = (List<Map<String, Object>>) r.get("booked");
        assertEquals(3, booked.size());
        assertEquals(head, x.e.ledgerHead.get(), "no ledger posting: labour is a management-accounting booking (A-760)");
        long inCo = 0;
        for (Map<String, Object> b : booked) {
            Doc c = x.e.engine.get("ps", PsDocTypes.COST, (String) b.get("booking"), x.e.user);
            assertEquals("POSTED", c.status()); assertEquals("LABOUR", Data.str(c.data(), "costElement")); assertEquals("CC-PRJ", Data.str(c.data(), "costCentre"));
            inCo += x.e.costing.actualBySource(c.number());
        }
        assertEquals(1_255_000L, inCo, "every booking is in Controlling at its own amount");
        assertTrue((Boolean) x.e.projects.reconcile(x.project.number()).get("reconciled"));
        Map<String, Object> pv = x.preview();
        assertEquals(1_255_000L, ((Number) pv.get("bookedCost")).longValue()); assertEquals(0L, ((Number) pv.get("bookableCost")).longValue());
        assertTrue(((List<Map<String, Object>>) pv.get("lines")).stream().allMatch(l -> "BOOKED".equals(l.get("status"))));
        assertTrue(((List<?>) x.e.labourCost.book(x.project.number(), null, null, x.e.user).get("booked")).isEmpty(), "a second run books nothing");
        // the margin is the same on both bases, and the booked hours are not counted twice on the HOURS basis
        assertEquals(745_000L, Data.lng(x.projectRow(x.margin()), "margin"), "2,000,000 - 1,255,000 (hours)");
        assertEquals(0L, Data.lng(x.projectRow(x.margin()), "projectCost"));
        x.e.p.config().values.put(CostRateApi.MARGIN_BASIS, "GOODS");
        Map<String, Object> g = x.projectRow(x.margin());
        assertEquals(1_255_000L, Data.lng(g, "projectCost"), "on GOODS the booking is a posted project cost");
        assertEquals(745_000L, Data.lng(g, "margin"));
        // a reversed booking is re-bookable, and the hours stay in the margin on the HOURS basis
        x.e.p.config().values.put(CostRateApi.MARGIN_BASIS, "HOURS");
        x.e.engine.transition("ps", PsDocTypes.COST, (String) booked.get(0).get("booking"), "reverse", ErpEnv.m("reason", "wrong project (test)"), x.e.user);
        assertEquals(745_000L, Data.lng(x.projectRow(x.margin()), "margin"));
        assertEquals(1, ((List<?>) x.e.labourCost.book(x.project.number(), null, null, x.e.user).get("booked")).size());
        assertEquals(head, x.e.ledgerHead.get());
    }

    @Test void aBookingThatWouldBreakABlockingBudgetIsSkippedAndReportedNotParked() {
        Fix x = new Fix();
        x.e.p.config().values.put("ps.labour_cost.enabled", true);
        Doc small = x.project(100_000L, 5_000_000L);
        x.project = small;
        x.approve(x.sheet(x.anna, x.prj()));
        Map<String, Object> r = x.e.labourCost.book(small.number(), null, null, x.e.user);
        @SuppressWarnings("unchecked") List<Map<String, Object>> skipped = (List<Map<String, Object>>) r.get("skipped");
        assertEquals(2, skipped.size(), "the two lines on 1.1 (400,000 and 375,000) exceed the 100,000 budget");
        assertEquals("BUDGET_BLOCKED", skipped.get(0).get("reason"));
        assertEquals(480_000L, ((Number) r.get("bookedTotal")).longValue(), "the line on 1.2 is booked");
        assertEquals(0, x.e.engine.list("ps", PsDocTypes.COST, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PsDocTypes.COST).status("BLOCKED"), x.e.user).size());
    }

    @Test void aRateInAnotherCurrencyIsNeverBookedAndStaysInItsOwnCurrencyInTheMargin() {
        Fix x = new Fix();
        x.e.p.config().values.put("ps.labour_cost.enabled", true);
        x.rate("USD-G5", "G5", 5_000L, null, "USD", "2026-01-01", null);
        x.approve(x.sheet(x.employee("Usd", "G5"), x.prj()));
        @SuppressWarnings("unchecked") List<Map<String, Object>> lines = (List<Map<String, Object>>) x.preview().get("lines");
        assertTrue(lines.stream().allMatch(l -> "CURRENCY_MISMATCH".equals(l.get("status"))));
        assertTrue(((List<?>) x.e.labourCost.book(x.project.number(), null, null, x.e.user).get("booked")).isEmpty());
        assertEquals(23_500L * 5, Data.lng(Fix.total(x.margin(), "USD"), "labour"), "per currency, nothing converted: 23.5 h x 50.00 = 117,500 minor units USD");
    }

    // ---- quote costing -----------------------------------------------------------------------------------------------------------------

    private static void sellAndBill(SalesExtFixture f, String customer, long qty, long price) {
        Doc o = f.e.act("sd", SdDocTypes.ORDER, f.order(customer, null, qty, price).number(), "confirm", f.e.user);
        Doc dl = f.e.sdFlows.deliveryFromOrder(o.number(), null, null, f.e.user);
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        Doc b = f.e.sdFlows.billingFromDelivery(dl.number(), null, f.e.user);
        f.e.act("sd", SdDocTypes.BILLING, b.number(), "post", f.e.user);
    }

    @Test
    @SuppressWarnings("unchecked")
    void quoteCostingOfAGradeLineUsesTheGradeCostRateNotTheCostOfGoods() {
        Fix x = new Fix();
        SalesExtFixture f = x.f;
        x.rate("G3-A", "G3", 5_000L, null, "INR", "2026-04-01", null);   // 50.00 per hour; the widget cost of goods is 40.00
        sellAndBill(f, f.customer, 10, 8_000L);   // billed 80.00 an hour-unit: margin vs grade cost (80 - 50) / 80 = 37.5 %
        sellAndBill(f, f.customer, 5, 6_000L);    // (60 - 50) / 60 = 16.67 %
        Map<String, Object> goods = f.e.costing.suggest(f.goods, f.customer, 10L, "INR");
        assertEquals(4_000L, ((Number) goods.get("unitCost")).longValue()); assertEquals("GOODS_COST", goods.get("costBasis"));
        Map<String, Object> grade = f.e.costing.suggest(f.goods, f.customer, 10L, "INR", "G3", "1000");
        assertEquals("GRADE_COST_RATE", grade.get("costBasis")); assertEquals("G3", grade.get("grade"));
        assertEquals(5_000L, ((Number) grade.get("unitCost")).longValue(), "the cost input is the grade cost rate, not the material cost");
        assertEquals("OK", grade.get("status")); assertEquals("CUSTOMER_HISTORY", grade.get("basis")); assertEquals(2, ((Number) grade.get("samples")).intValue());
        long price = ((Number) grade.get("suggestedUnitPrice")).longValue();
        assertEquals(Math.round(5_000 * 10_000.0 / (10_000 - 2_708)), price, "cost / (1 - the customer's average historical margin against the grade cost)");
        assertTrue(((List<String>) grade.get("notes")).stream().anyMatch(n -> n.contains("grade G3")));
        assertEquals(grade, f.e.costing.suggest(f.goods, f.customer, 10L, "INR", "G3", "1000"), "deterministic");
        // fail closed
        assertThrows(PlatformException.Invalid.class, () -> f.e.costing.suggest(f.goods, f.customer, 10L, "INR", "G4", "1000"), "no rate for the grade: no guess");
        assertThrows(PlatformException.Invalid.class, () -> f.e.costing.suggest(f.goods, f.customer, 10L, "USD", "G3", "1000"), "currency of the rate differs");
        // a grade line of a draft quotation is priced from the grade cost
        Doc q = f.e.create("sd", SdDocTypes.QUOTATION, ErpEnv.m("companyCode", "1000", "customer", f.customer, "plant", "1010", "docDate", "2026-11-19", "validUntil", "2026-12-31", "currency", "INR"), List.of(ErpEnv.m("material", f.goods, "qty", 10L, "uom", "EA", "grade", "G3")));
        Doc priced = f.e.costing.applyToQuotation(q.number(), 1, "tester");
        assertEquals(price, Data.lng(Data.lines(priced.data()).get(0), "unitPrice"));
        // on the GOODS basis a grade is refused
        f.e.p.config().values.put(CostRateApi.MARGIN_BASIS, "GOODS");
        assertThrows(PlatformException.Invalid.class, () -> f.e.costing.suggest(f.goods, f.customer, 10L, "INR", "G3", "1000"));
        assertEquals("GOODS_COST", f.e.costing.suggest(f.goods, f.customer, 10L, "INR").get("costBasis"), "goods lines are unaffected");
    }
}
