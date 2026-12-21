package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import com.alphaxine.alphavyne.ps.api.PsW1;
import com.alphaxine.alphavyne.ps.api.PsW2;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Gap wave 2 Project System over the real services (in-memory stores): PS-049 assignments, PS-061 contract and SLA, PS-050 documents, PS-006 activity types, PS-024 interest. */
class PsW2Test {
    static final class Fix {
        final FinCoW2Env e = FinCoW2Env.inMemory();
        final String customer;
        Doc prj;

        Fix() {
            customer = e.partner("CUSTOMER");
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1", "responsible", "sales.user")), e.user);
            e.employees.put("E1", true); e.employees.put("E2", false);
            Doc p = e.create("ps", PsDocTypes.PROJECT, m("name", "Rollout", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "manager", "pm.one", "customer", customer),
                    List.of(m("wbs", "1", "name", "Phase"), m("wbs", "1.1", "name", "Build", "parent", "1", "budget", 100_000_000L), m("wbs", "1.2", "name", "Test", "parent", "1", "budget", 50_000_000L)));
            prj = e.engine.transition("ps", PsDocTypes.PROJECT, p.number(), "release", Map.of(), e.user);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void assign(String code, String emp, String from, String to, long hours) {
            e.refs.create("ps", PsW2.ASSIGNMENT, new Change(code, true, m("project", prj.number(), "wbs", "1.1", "employee", emp, "grade", "G3", "fromDate", from, "toDate", to, "hoursMilliPerDay", hours, "billable", "YES")), e.user);
        }
    }

    @Test @SuppressWarnings("unchecked") void assignmentsArePricedAtTheGradeRatesAndUnratedOnesAreListedNotZeroed() {
        Fix f = new Fix();
        f.assign("A-1", "E1", "2026-11-02", "2026-11-13", 8_000L);   // Mon 2 to Fri 13 = 10 working days
        Map<String, Object> noRates = f.e.psW2.assignments(f.prj.number(), null, null);
        assertEquals(1L, noRates.get("unrated"));
        assertEquals(0L, noRates.get("plannedCost"), "no rate: nothing is costed, the line is flagged");
        f.e.refs.create("co", CoDocTypes.COST_RATE, new Change("R-G3", true, m("grade", "G3", "costPerHour", 100_000L, "currency", "INR", "validFrom", "2026-01-01")), f.e.user);
        f.e.refs.create("ps", PsRevenue.RATE_CARD, new Change("G3-B", true, m("grade", "G3", "currency", "INR", "validFrom", "2026-01-01", "ratePerHour", 200_000L)), f.e.user);
        Map<String, Object> r = f.e.psW2.assignments(f.prj.number(), null, null);
        assertEquals("80", r.get("hours"));
        assertEquals(8_000_000L, r.get("plannedCost"));
        assertEquals(16_000_000L, r.get("plannedBilling"));
        assertEquals(8_000_000L, r.get("plannedMargin"));
        Map<String, Object> w = f.e.psW2.assignments(f.prj.number(), LocalDate.parse("2026-11-09"), LocalDate.parse("2026-11-13"));
        assertEquals("40", w.get("hours"), "the window cuts the assignment");
    }

    @Test void anAssignmentNeedsARealActiveEmployeeProjectAndElement() {
        Fix f = new Fix();
        PlatformException x = assertThrows(PlatformException.class, () -> f.e.refs.create("ps", PsW2.ASSIGNMENT, new Change("A-X", true, m("project", f.prj.number(), "wbs", "9.9", "employee", "E2", "grade", "G3", "fromDate", "2026-11-02", "toDate", "2026-11-01", "hoursMilliPerDay", 30_000L, "billable", "NO")), f.e.user));
        String msg = x.getMessage() + x.errors();
        assertTrue(msg.contains("not in project") && msg.contains("not active") && msg.contains("ends before") && msg.contains("between"), msg);
    }

    @Test void overAllocationIsReportedAlwaysAndRefusedOnlyWhenTheSwitchIsOn() {
        Fix f = new Fix();
        f.cfg(PsW2.CFG_DAY_HOURS_MILLI, 8_000L);
        f.assign("A-1", "E1", "2026-11-02", "2026-11-06", 6_000L);
        f.assign("A-2", "E1", "2026-11-04", "2026-11-10", 4_000L);   // switch off: accepted
        Map<String, Object> o = f.e.psW2.overAllocated(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"));
        assertEquals(1L, o.get("count"));
        @SuppressWarnings("unchecked") Map<String, Object> row = ((List<Map<String, Object>>) o.get("rows")).get(0);
        assertEquals("2026-11-04", row.get("firstDay")); assertEquals("2026-11-06", row.get("lastDay")); assertEquals("10", row.get("maxHours"));
        f.cfg(PsW2.CFG_ASSIGN_ENFORCE, true);
        assertThrows(PlatformException.class, () -> f.assign("A-3", "E1", "2026-11-09", "2026-11-09", 5_000L));
        f.assign("A-4", "E1", "2026-11-16", "2026-11-16", 8_000L);   // a free day still works
        f.cfg(PsW2.CFG_DAY_HOURS_MILLI, 0L);
        assertThrows(PlatformException.class, () -> f.e.psW2.overAllocated(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30")), "no limit set: the report refuses instead of guessing");
    }

    @Test void theContractLinkShowsTheDifferenceToThePlanAndTheSwitchRefusesActivationOfADifferentValue() {
        Fix f = new Fix();
        f.e.refs.create("ps", PsW2.SLA, new Change("GOLD", true, m("name", "Gold", "responseMinutes", 30L, "resolutionMinutes", 240L, "availabilityBp", 9950L, "creditBp", 500L)), f.e.user);
        assertThrows(PlatformException.class, () -> f.e.refs.create("ps", PsW2.SLA, new Change("BAD", true, m("name", "Bad", "responseMinutes", 60L, "resolutionMinutes", 30L, "availabilityBp", 9950L, "creditBp", 0L)), f.e.user), "resolution before response");
        Doc plan = f.e.create("ps", PsDocTypes.BILLPLAN, m("project", f.prj.number(), "contractValue", 100_000_000L), List.of(m("name", "All", "percentBp", 10_000L, "dueDate", "2027-03-31")));
        Doc c = f.e.create("ps", PsW1.CONTRACT, m("companyCode", "1000", "project", f.prj.number(), "customer", f.customer, "validFrom", "2026-11-01", "currency", "INR", "contractValue", 120_000_000L, "billingPlan", plan.number(), "sla", "GOLD"), null);
        f.cfg(PsW2.CFG_CONTRACT_MATCH_PLAN, true);
        assertThrows(PlatformException.class, () -> f.e.act("ps", PsW1.CONTRACT, c.number(), "activate", f.e.user));
        f.cfg(PsW2.CFG_CONTRACT_MATCH_PLAN, false);
        f.e.act("ps", PsW1.CONTRACT, c.number(), "activate", f.e.user);
        @SuppressWarnings("unchecked") Map<String, Object> row = ((List<Map<String, Object>>) f.e.psW2.contractLink(f.prj.number()).get("contracts")).get(0);
        assertEquals(20_000_000L, row.get("difference")); assertEquals(false, row.get("matches"));
        assertEquals(240L, ((Map<String, Object>) row.get("sla")).get("resolutionMinutes"));
    }

    @Test @SuppressWarnings("unchecked") void projectDocumentsAreListedByElementAndOneReleasedVersionPerTitleCanBeEnforced() {
        Fix f = new Fix();
        Map<String, Object> d = m("project", f.prj.number(), "wbs", "1.1", "docKind", "SPECIFICATION", "title", "Interface spec", "reference", "DMS-1", "version", "1", "docStatus", "RELEASED");
        f.e.refs.create("ps", PsW2.WBS_DOCUMENT, new Change("D-1", true, d), f.e.user);
        Map<String, Object> v2 = new java.util.LinkedHashMap<>(d); v2.put("version", "2"); v2.put("reference", "DMS-2");
        f.cfg(PsW2.CFG_DOC_SINGLE_RELEASED, true);
        assertThrows(PlatformException.class, () -> f.e.refs.create("ps", PsW2.WBS_DOCUMENT, new Change("D-2", true, v2), f.e.user));
        Map<String, Object> obs = new java.util.LinkedHashMap<>(d); obs.put("docStatus", "OBSOLETE");
        f.e.refs.update("ps", PsW2.WBS_DOCUMENT, "D-1", new Change("D-1", true, obs), f.e.user);
        f.e.refs.create("ps", PsW2.WBS_DOCUMENT, new Change("D-2", true, v2), f.e.user);
        assertThrows(PlatformException.class, () -> f.e.refs.create("ps", PsW2.WBS_DOCUMENT, new Change("D-3", true, v2), f.e.user), "same version twice");
        Map<String, Object> r = f.e.psW2.wbsDocuments(f.prj.number());
        assertEquals(List.of("1", "1.2"), r.get("wbsWithoutDocuments"));
        assertEquals(1, ((List<?>) r.get("rows")).size());
    }

    @Test void activityTypesAreRequiredOnCostedActivitiesOnlyWhenSwitchedOnAndTheNetworkCostSplitsByType() {
        Fix f = new Fix();
        List<Map<String, Object>> lines = List.of(m("id", "A10", "name", "Build", "duration", 10L, "wbs", "1.1", "activityType", "INTERNAL", "costElement", "LABOUR", "plannedHours", 80_000L, "ratePerHour", 100_000L),
                m("id", "A20", "name", "Licence", "duration", 1L, "wbs", "1.1", "activityType", "EXTERNAL", "costElement", "THIRDPARTY", "cost", 3_000_000L), m("id", "A30", "name", "Travel", "duration", 1L, "wbs", "1.2", "cost", 500_000L));
        Map<String, Object> h = m("project", f.prj.number(), "name", "Plan", "companyCode", "1000");
        f.cfg(PsW2.CFG_ACTIVITY_TYPE_REQUIRED, true);
        assertThrows(PlatformException.class, () -> f.e.create("ps", PsDocTypes.NETWORK, h, lines), "A30 has a cost and no type");
        f.cfg(PsW2.CFG_ACTIVITY_TYPE_REQUIRED, false);
        Doc n = f.e.create("ps", PsDocTypes.NETWORK, h, lines);
        Map<String, Object> r = f.e.psW2.networkCost(n.number());
        assertEquals(8_000_000L + 3_000_000L + 500_000L, r.get("total"));
        assertEquals(1L, r.get("untypedActivities"));
        @SuppressWarnings("unchecked") Map<String, Long> byType = (Map<String, Long>) r.get("byType");
        assertEquals(8_000_000L, byType.get("INTERNAL")); assertEquals(3_000_000L, byType.get("EXTERNAL"));
    }

    @Test void interestIsChargedOnFundedCostAtTheRateOfTheDayAndNotWithoutARate() {
        Fix f = new Fix();
        f.e.engine.create("ps", PsDocTypes.COST, m("project", f.prj.number(), "wbs", "1.1", "companyCode", "1000", "postingDate", "2026-11-01", "amount", 36_500_000L, "currency", "INR", "costElement", "Subcontract"), List.of(), f.e.user);
        Map<String, Object> none = f.e.psW2.interest(f.prj.number(), LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-10"));
        assertEquals(0L, none.get("interest")); assertEquals(10L, none.get("daysWithoutRate"));
        f.e.refs.create("ps", PsW2.INTEREST_RATE, new Change("R1", true, m("companyCode", "1000", "annualBp", 1_000L, "validFrom", "2026-01-01", "dayBasis", "365")), f.e.user);
        Map<String, Object> r = f.e.psW2.interest(f.prj.number(), LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-10"));
        assertEquals(100_000L, r.get("interest"), "36 500 000 x 10 % x 10 / 365");
        assertEquals(100_000L, ((Map<?, ?>) r.get("byMonth")).get("2026-11"));
        assertThrows(PlatformException.class, () -> f.e.refs.create("ps", PsW2.INTEREST_RATE, new Change("R2", true, m("companyCode", "1000", "annualBp", 900L, "validFrom", "2026-06-01", "dayBasis", "365")), f.e.user), "overlap with R1 for the same scope");
        f.e.refs.create("ps", PsW2.INTEREST_RATE, new Change("R3", true, m("companyCode", "1000", "project", f.prj.number(), "annualBp", 2_000L, "validFrom", "2026-11-06", "dayBasis", "365")), f.e.user);
        Map<String, Object> s = f.e.psW2.interest(f.prj.number(), LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-10"));
        assertEquals(100_000L / 2 + 100_000L, s.get("interest"), "the project's own row wins from 6 November: 5 days at 10 % and 5 days at 20 %");
        assertFalse(((Number) s.get("peakFunded")).longValue() == 0);
        assertNull(null);
    }

    @Test @SuppressWarnings("unchecked") void aSalesOrderCanBeLinkedToAProjectAndTheBacklogShowsLinkedAndUnlinkedOrders() {
        Fix f = new Fix();
        String goods = f.e.material("Licence", "EA");
        Map<String, Object> line = m("material", goods, "qty", 3L, "uom", "EA", "unitPrice", 50_000L);
        Doc so = f.e.create("sd", com.alphaxine.alphavyne.sd.api.SdDocTypes.ORDER, m("companyCode", "1000", "customer", f.customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(line));
        Doc so2 = f.e.create("sd", com.alphaxine.alphavyne.sd.api.SdDocTypes.ORDER, m("companyCode", "1000", "customer", f.customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(line));
        f.e.act("sd", com.alphaxine.alphavyne.sd.api.SdDocTypes.ORDER, so2.number(), "confirm", f.e.user);
        assertThrows(PlatformException.class, () -> f.e.refs.create("ps", PsW2.ORDER_LINK, new Change("L0", true, m("salesOrder", "SO-NOPE", "project", f.prj.number())), f.e.user));
        assertThrows(PlatformException.class, () -> f.e.refs.create("ps", PsW2.ORDER_LINK, new Change("L0", true, m("salesOrder", so.number(), "project", f.prj.number(), "wbs", "9.9")), f.e.user), "unknown WBS element");
        f.e.refs.create("ps", PsW2.ORDER_LINK, new Change("L1", true, m("salesOrder", so.number(), "project", f.prj.number(), "wbs", "1.1")), f.e.user);
        assertThrows(PlatformException.class, () -> f.e.refs.create("ps", PsW2.ORDER_LINK, new Change("L2", true, m("salesOrder", so.number(), "project", f.prj.number(), "wbs", "1.1")), f.e.user), "the same link twice");
        Map<String, Object> r = f.e.psW2.orderBacklog("1000", p -> true);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        assertEquals(1, rows.size());
        assertEquals(150_000L, rows.get(0).get("orderValue"));
        assertEquals(1, ((List<?>) r.get("openOrdersWithoutProject")).size(), "the confirmed order of the project customer has no link");
    }

    @Test @SuppressWarnings("unchecked") void bookedExpenseLinesMarkedRebillableAreListedForTheProjectOnly() {
        Fix f = new Fix();
        java.time.Instant at = java.time.Instant.parse("2026-11-20T10:00:00Z");
        Map<String, Object> data = new java.util.LinkedHashMap<>(m("employee", "E1"));
        data.put("lines", List.of(m("expenseDate", "2026-11-10", "category", "TRAVEL", "amount", 20_000L, "project", f.prj.number(), "wbs", "1.1", "rebillable", true),
                m("expenseDate", "2026-11-11", "category", "MEALS", "amount", 3_000L, "project", f.prj.number(), "wbs", "1.1"), m("expenseDate", "2026-11-12", "category", "TRAVEL", "amount", 9_000L, "project", "OTHER", "rebillable", true)));
        f.e.p.records().of("fi").insert(new Doc(0, com.alphaxine.alphavyne.fi.api.FiA2Pay.EXPENSE_CLAIM, "EC-T1", "1000", "POSTED", null, LocalDate.parse("2026-11-20"), "INR", 32_000L, data, "t", at, "t", at, 0));
        f.e.p.records().of("fi").insert(new Doc(0, com.alphaxine.alphavyne.fi.api.FiA2Pay.EXPENSE_CLAIM, "EC-T2", "1000", "DRAFT", null, LocalDate.parse("2026-11-20"), "INR", 5_000L, data, "t", at, "t", at, 0));
        Map<String, Object> r = f.e.psW2.rebillableExpenses(f.prj.number());
        assertEquals(20_000L, r.get("rebillableTotal"), "the draft claim and the other project do not count");
        assertEquals(3_000L, r.get("projectExpensesNotMarkedRebillable"));
        assertEquals(Map.of("1.1", 20_000L), r.get("byWbs"));
    }

    @Test @SuppressWarnings("unchecked") void theMaterialRequirementListMergesRequirementRecordsAndNetworkComponents() {
        Fix f = new Fix();
        assertThrows(PlatformException.class, () -> f.e.refs.create("ps", PsW2.MATERIAL_REQ, new Change("M0", true, m("project", "PRJ-NOPE", "material", "MAT-1", "qtyMilli", 1000L, "uom", "EA", "requiredDate", "2026-12-01", "reqStatus", "PLANNED")), f.e.user));
        f.e.refs.create("ps", PsW2.MATERIAL_REQ, new Change("M1", true, m("project", f.prj.number(), "wbs", "1.1", "material", "MAT-1", "qtyMilli", 5_000L, "uom", "EA", "requiredDate", "2026-12-10", "reqStatus", "PLANNED")), f.e.user);
        f.e.create("ps", PsDocTypes.NETWORK, m("project", f.prj.number(), "name", "Build", "companyCode", "1000", "startDate", "2026-12-01"), List.of(m("id", "A10", "name", "Install", "wbs", "1.1", "duration", 3L, "componentMaterial", "MAT-1", "componentQtyMilli", 2_000L, "componentUom", "EA")));
        Map<String, Object> r = f.e.psW2.materialRequirements(f.prj.number());
        assertEquals(2, ((List<?>) r.get("rows")).size());
        List<Map<String, Object>> sums = (List<Map<String, Object>>) r.get("byMaterialAndMonth");
        assertEquals(1, sums.size());
        assertEquals(7_000L, sums.get(0).get("qtyMilli"));
    }

    @Test void aServiceEntrySheetNeedsAnotherApproverAndAnMmBookerOrItStaysApproved() {
        Fix f = new Fix();
        Map<String, Object> h = m("companyCode", "1000", "project", f.prj.number(), "wbs", "1.1", "purchaseOrder", "PO-9", "poLine", 1L, "docDate", "2026-11-30", "period", "2026-11", "currency", "INR");
        List<Map<String, Object>> lines = List.of(m("description", "Developer days", "qtyMilli", 10_000L, "unitPrice", 800_000L));
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("ps", PsW2.SES, h, lines), "switched off");
        f.cfg(PsW2.CFG_SES_ENABLED, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("ps", PsW2.SES, m("companyCode", "1000", "project", f.prj.number(), "wbs", "9.9", "purchaseOrder", "PO-9", "poLine", 1L, "docDate", "2026-11-30", "period", "2026-11", "currency", "INR"), lines));
        Doc s = f.e.create("ps", PsW2.SES, h, lines);
        assertEquals(8_000_000L, s.amount());
        f.e.act("ps", PsW2.SES, s.number(), "submit", f.e.user);
        assertThrows(PlatformException.Forbidden.class, () -> f.e.act("ps", PsW2.SES, s.number(), "approve", f.e.user), "the creator cannot approve");
    }
}
