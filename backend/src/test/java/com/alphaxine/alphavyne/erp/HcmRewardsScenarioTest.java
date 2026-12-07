package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.HcmFix.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** HCM compensation planning and equity, business rules, surveys, analytics, planning and the row-level scope. Demo data; clock fixed at 2026-11-19. No payroll. */
class HcmRewardsScenarioTest {
    Doc salary(HcmFix f, Doc emp, String grade, long base, String eff) {
        return f.doc("SALARY", m("employee", emp.number(), "effectiveDate", eff, "payGrade", grade, "annualBase", base, "currency", "INR", "reason", "ADJUSTMENT"));
    }

    @Test void compensationCycleBudgetApprovalApplyAndStatement() {
        HcmFix f = new HcmFix();
        f.ref("PAY_GRADE", "G1", m("name", "Grade 1 (test)", "currency", "INR", "minSalary", 30_000_000L, "maxSalary", 60_000_000L));
        Doc boss = f.emp("Boss", "CC-1", null, "boss", m());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", m());
        Doc ben = f.emp("Ben", "CC-1", boss.number(), "ben", m());
        assertThrows(PlatformException.Invalid.class, () -> salary(f, anna, "G1", 70_000_000L, "2025-04-01"), "above the grade maximum");
        Doc sAnna = salary(f, anna, "G1", 40_000_000L, "2025-04-01");
        salary(f, ben, "G1", 50_000_000L, "2025-04-01");
        Doc sAnna2 = salary(f, anna, "G1", 41_000_000L, "2025-10-01");
        assertEquals("SUPERSEDED", f.get("SALARY", sAnna.number()).status());
        assertEquals("ACTIVE", sAnna2.status());
        assertThrows(PlatformException.Conflict.class, () -> salary(f, anna, "G1", 41_500_000L, "2025-06-01"), "cannot start before the current record");
        // restore Anna to 40M for round numbers
        salary(f, anna, "G1", 40_000_000L, "2025-11-01");
        Doc cy = f.doc("CCYCLE", m("name", "Merit 2027 (test)", "companyCode", "1000", "currency", "INR", "meritBudgetBps", 300L, "bonusBudget", 5_000_000L, "effectiveDate", "2027-01-01"));
        assertThrows(PlatformException.Invalid.class, () -> f.doc("CCYCLE", m("name", "USD", "companyCode", "1000", "currency", "USD", "meritBudgetBps", 300L, "effectiveDate", "2027-01-01")), "plan in the company currency");
        Doc opened = f.act("CCYCLE", cy, "open", f.e.user);
        assertEquals(2L, Data.lng(opened.data(), "plansCreated"));
        assertEquals(1, ((List<?>) opened.data().get("skipped")).size(), "the boss has no salary record");
        Doc pa = f.e.hcmCore.byField("CPLAN", "employee", anna.number()).get(0), pb = f.e.hcmCore.byField("CPLAN", "employee", ben.number()).get(0);
        Principal bossU = f.user("boss"), annaU = f.user("anna");
        Map<String, Object> b = f.e.rewards.budget(cy.number(), boss.number());
        assertEquals(90_000_000L, ((Number) b.get("coveredBase")).longValue());
        assertEquals(2_700_000L, ((Number) b.get("allowedMerit")).longValue(), "3% of 90,000,000");
        assertThrows(PlatformException.Forbidden.class, () -> f.edit(pa, m("meritBps", 500L), annaU), "people do not plan their own pay");
        assertThrows(PlatformException.Invalid.class, () -> f.edit(pa, m("meritBps", 2500L), bossU), "above the configured maximum merit");
        Doc a2 = f.edit(pa, m("meritBps", 500L, "bonus", 3_000_000L, "justification", "Strong year"), bossU);
        assertEquals(2_000_000L, Data.lng(a2.data(), "increase"));
        assertEquals(42_000_000L, Data.lng(a2.data(), "proposedBase"));
        assertEquals(42_000_000L, a2.amount());
        Doc b2 = f.edit(pb, m("meritBps", 200L, "bonus", 3_000_000L), bossU);
        assertEquals(1_000_000L, Data.lng(b2.data(), "increase"));
        f.act("CPLAN", a2, "submit", bossU);
        assertThrows(PlatformException.Invalid.class, () -> f.act("CPLAN", b2, "submit", bossU), "2,000,000 + 1,000,000 is more than the team budget of 2,700,000 (and the bonuses exceed 5,000,000)");
        Doc b3 = f.edit(f.get("CPLAN", pb.number()), m("meritBps", 100L, "bonus", 1_000_000L), bossU);
        f.act("CPLAN", b3, "submit", bossU);
        assertEquals(2_500_000L, ((Number) f.e.rewards.budget(cy.number(), boss.number()).get("usedMerit")).longValue());
        assertThrows(PlatformException.Forbidden.class, () -> f.act("CPLAN", f.get("CPLAN", pa.number()), "approve", annaU), "nobody approves their own pay");
        assertThrows(PlatformException.Conflict.class, () -> f.act("CCYCLE", f.get("CCYCLE", cy.number()), "close", f.e.user), "plans are waiting for a decision");
        f.act("CPLAN", f.get("CPLAN", pa.number()), "approve", f.e.approver);
        f.act("CPLAN", f.get("CPLAN", pb.number()), "approve", f.e.approver);
        f.act("CCYCLE", f.get("CCYCLE", cy.number()), "close", f.e.user);
        Doc applied = f.act("CCYCLE", f.get("CCYCLE", cy.number()), "apply", f.e.user);
        assertEquals(2L, Data.lng(applied.data(), "plansApplied"));
        Doc now = f.e.hcmCore.byField("SALARY", "employee", anna.number()).stream().filter(s -> "ACTIVE".equals(s.status())).findFirst().orElseThrow();
        assertEquals(42_000_000L, now.amount());
        assertEquals("2027-01-01", Data.str(now.data(), "effectiveDate"));
        assertEquals("APPLIED", f.get("CPLAN", pa.number()).status());
        Map<String, Object> st = f.e.rewards.statement(anna.number(), cy.number());
        assertEquals(40_000_000L, ((Number) st.get("currentBase")).longValue());
        assertEquals(42_000_000L, ((Number) st.get("newBase")).longValue());
        assertEquals(45_000_000L, ((Number) st.get("totalCash")).longValue(), "base after merit plus bonus");
    }

    @Test void equityVestingAndForfeiture() {
        HcmFix f = new HcmFix();
        Doc anna = f.emp("Anna", "CC-1", null, "anna", m());
        Map<String, Object> h = m("employee", anna.number(), "awardType", "RSU", "grantDate", "2026-01-01", "units", 100L);
        assertThrows(PlatformException.Invalid.class, () -> f.doc("EQUITY", h, List.of(m("vestDate", "2026-10-01", "vestUnits", 40L), m("vestDate", "2027-10-01", "vestUnits", 40L))), "lines must add up to the units granted");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("EQUITY", m("employee", anna.number(), "awardType", "OPTION", "grantDate", "2026-01-01", "units", 10L), List.of(m("vestDate", "2027-01-01", "vestUnits", 10L))), "options need a strike price");
        Doc award = f.doc("EQUITY", h, List.of(m("vestDate", "2026-10-01", "vestUnits", 50L), m("vestDate", "2027-10-01", "vestUnits", 50L)));
        Map<String, Object> v = f.e.rewards.vesting(anna.number(), java.time.LocalDate.parse("2026-11-19")).get(0);
        assertEquals(50L, ((Number) v.get("vestedUnits")).longValue());
        assertEquals(50L, ((Number) v.get("unvestedUnits")).longValue());
        Doc forfeited = f.act("EQUITY", award, "forfeit", m("reason", "Left before the second tranche (test)"), f.e.user);
        assertEquals(50L, Data.lng(forfeited.data(), "forfeitedUnits"));
        Map<String, Object> after = f.e.rewards.vesting(anna.number(), java.time.LocalDate.parse("2028-01-01")).get(0);
        assertEquals(50L, ((Number) after.get("vestedUnits")).longValue(), "only what vested before the forfeiture");
        assertEquals(0L, ((Number) after.get("unvestedUnits")).longValue());
    }

    @Test void hrRulesBlockFlagAndOpenTasksFromConfiguration() {
        HcmFix f = new HcmFix();
        f.ref("LEAVE_TYPE", "ANNUAL", m("name", "Annual (test)", "annualDays", 18L));
        Doc anna = f.emp("Anna", "CC-1", null, "anna", m());
        f.ref("HR_RULE", "NEEDREASON", m("name", "Leave needs a reason", "docKind", "LEAVEREQUEST", "event", "SAVE", "field", "reason", "op", "EMPTY", "outcome", "BLOCK", "message", "Give a reason for the leave (rule NEEDREASON)."));
        f.ref("HR_RULE", "LONG", m("name", "Long leave flag", "docKind", "LEAVEREQUEST", "event", "SAVE", "field", "days", "op", "GT", "value", "3", "outcome", "FLAG", "message", "Long leave: check cover."));
        f.ref("HR_RULE", "COVER", m("name", "Long leave opens a task", "docKind", "LEAVEREQUEST", "event", "ACTION", "action", "submit", "field", "days", "op", "GE", "value", "5", "outcome", "TASK", "message", "Arrange cover for long leave", "assignee", "hr"));
        Map<String, Object> noReason = m("employee", anna.number(), "leaveType", "ANNUAL", "fromDate", "2026-12-07", "toDate", "2026-12-11");
        PlatformException.Invalid blocked = assertThrows(PlatformException.Invalid.class, () -> f.doc("LEAVEREQUEST", noReason));
        assertTrue(blocked.getMessage().contains("rule NEEDREASON") || String.valueOf(blocked.errors()).contains("rule NEEDREASON"), "the rule's message is shown");
        Map<String, Object> five = m("employee", anna.number(), "leaveType", "ANNUAL", "fromDate", "2026-12-07", "toDate", "2026-12-11", "reason", "Family event (test)");
        Doc l = f.doc("LEAVEREQUEST", five);
        assertEquals(1, ((List<?>) l.data().get("ruleFlags")).size(), "flagged as long leave");
        Doc shorter = f.edit(l, m("toDate", "2026-12-08"), f.e.user);
        assertFalse(shorter.data().containsKey("ruleFlags"), "an edit re-evaluates the rules");
        Doc l5 = f.edit(shorter, m("toDate", "2026-12-11"), f.e.user);
        f.act("LEAVEREQUEST", l5, "submit", f.e.user);
        List<Doc> tasks = f.e.hcmCore.byField("TASK", "assignee", "hr");
        assertEquals(1, tasks.size());
        assertEquals("Arrange cover for long leave", Data.str(tasks.get(0).data(), "title"));
        assertEquals(anna.number(), Data.str(tasks.get(0).data(), "employee"));
        f.e.hcmRules.onAction(f.get("LEAVEREQUEST", l5.number()), "submit", f.e.user);
        assertEquals(1, f.e.hcmCore.byField("TASK", "assignee", "hr").size(), "no duplicate task for the same document and rule");
    }

    @Test void surveysAreAnonymousSuppressedBelowTheMinimumAndScoredByKeywords() {
        HcmFix f = new HcmFix();
        f.e.p.config().values.put(HcmModuleConfig.Keys.MIN_GROUP, 3L);
        Doc[] who = {f.emp("Anna", "CC-1", null, "anna", m()), f.emp("Ben", "CC-1", null, "ben", m()), f.emp("Cara", "CC-1", null, "cara", m())};
        Doc sv = f.doc("SURVEY", m("title", "Pulse (test)", "anonymous", true), List.of(m("question", "I would recommend this company", "qtype", "RATING"), m("question", "What should improve?", "qtype", "TEXT")));
        assertThrows(PlatformException.Conflict.class, () -> f.e.workforce.respond(sv.number(), List.of(m("question", 1L, "rating", 5L)), f.user("anna")), "the survey is not open");
        f.act("SURVEY", sv, "open", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.workforce.respond(sv.number(), List.of(m("question", 1L, "rating", 9L)), f.user("anna")), "rating from 1 to 5");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("SURVEYRESP", m("survey", sv.number()), List.of(m("question", 1L, "rating", 5L))), "responses are only submitted through respond");
        Doc r1 = f.e.workforce.respond(sv.number(), List.of(m("question", 1L, "rating", 5L), m("question", 2L, "text", "The tools are great and the team is supportive")), f.user("anna"));
        assertEquals("anonymous", r1.createdBy(), "no user name on an anonymous response");
        assertFalse(r1.data().containsKey("employee"));
        assertThrows(PlatformException.Conflict.class, () -> f.e.workforce.respond(sv.number(), List.of(m("question", 1L, "rating", 1L)), f.user("anna")), "one answer per person");
        f.e.workforce.respond(sv.number(), List.of(m("question", 1L, "rating", 4L), m("question", 2L, "text", "Stress and unclear priorities")), f.user("ben"));
        Map<String, Object> hidden = f.e.workforce.results(sv.number());
        assertEquals(Boolean.TRUE, hidden.get("suppressed"), "two responses are fewer than the minimum of three");
        f.e.workforce.respond(sv.number(), List.of(m("question", 1L, "rating", 2L), m("question", 2L, "text", "Nothing in particular")), f.user("cara"));
        Map<String, Object> res = f.e.workforce.results(sv.number());
        assertEquals(Boolean.FALSE, res.get("suppressed"));
        assertEquals("100.0", res.get("participationPct"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> qs = (List<Map<String, Object>>) res.get("questions");
        assertEquals("3.67", qs.get(0).get("average"));
        assertEquals("66.7", qs.get(0).get("favourablePct"), "two of three rated 4 or 5");
        assertEquals(1L, ((Number) qs.get(1).get("positive")).longValue());
        assertEquals(1L, ((Number) qs.get(1).get("negative")).longValue());
        assertEquals(1L, ((Number) qs.get(1).get("neutral")).longValue());
        assertFalse(f.e.scope.visible(f.user("boss"), f.e.hcmCore.all("SURVEYRESP").get(0)), "raw responses are for HR only");
    }

    @Test void workforceAnalyticsPlanningAndRestrictedDiversityFigures() {
        HcmFix f = new HcmFix();
        f.ref("PAY_GRADE", "G1", m("name", "G1 (test)", "currency", "INR", "minSalary", 30_000_000L, "maxSalary", 60_000_000L));
        f.e.p.config().values.put(HcmModuleConfig.Keys.MIN_GROUP, 2L);
        Doc pos = f.doc("POSITION", m("title", "Manager (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 3L));
        Doc boss = f.emp("Boss", "CC-1", null, "boss", m("positionCode", pos.number()));
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", m("gender", "FEMALE"));
        Doc cara = f.emp("Cara", "CC-2", boss.number(), "cara", m("gender", "FEMALE", "workCountry", "IN"));
        Doc ben = f.emp("Ben", "CC-1", boss.number(), "ben", m("gender", "MALE"));
        Doc dan = f.emp("Dan", "CC-1", boss.number(), "dan", m("gender", "MALE"));
        Doc eve = f.emp("Eve", "CC-1", null, "eve", m());
        Doc frank = f.emp("Frank", "CC-1", anna.number(), "frank", m("joiningDate", "2026-03-01"));
        f.act("EMPLOYEE", eve, "terminate", m("lastDay", "2026-06-30"), f.e.user);
        salary(f, anna, "G1", 40_000_000L, "2025-04-01"); salary(f, cara, "G1", 42_000_000L, "2025-04-01"); salary(f, ben, "G1", 44_000_000L, "2025-04-01"); salary(f, dan, "G1", 48_000_000L, "2025-04-01");
        Map<String, Object> w = f.e.workforce.workforce("1000", false);
        assertEquals(6L, ((Number) w.get("headcount")).longValue());
        assertEquals("16.7", w.get("attritionPct"), "1 leaver over the average of 6 and 6");
        assertEquals(1L, ((Number) w.get("hiresLast12Months")).longValue());
        assertEquals("2.5", w.get("averageSpanOfControl"));
        assertEquals(4L, ((Number) w.get("maxSpanOfControl")).longValue());
        assertFalse(w.containsKey("diversityByGender"), "diversity is restricted");
        Map<String, Object> s = f.e.workforce.workforce("1000", true);
        @SuppressWarnings("unchecked") List<Map<String, Object>> eq = (List<Map<String, Object>>) s.get("payByGradeAndGender");
        assertEquals("10.9", eq.get(0).get("unadjustedGapPct"), "average 46,000,000 for men against 41,000,000 for women");
        f.e.p.config().values.put(HcmModuleConfig.Keys.MIN_GROUP, 3L);
        @SuppressWarnings("unchecked") List<Map<String, Object>> eq3 = (List<Map<String, Object>>) f.e.workforce.workforce("1000", true).get("payByGradeAndGender");
        assertFalse(eq3.get(0).containsKey("unadjustedGapPct"), "groups of two are hidden when the minimum is three");
        @SuppressWarnings("unchecked") List<Map<String, Object>> groups = (List<Map<String, Object>>) eq3.get(0).get("groups");
        assertEquals("<3", groups.get(0).get("employees"));
        Map<String, Object> plan = f.e.workforce.planning("1000");
        @SuppressWarnings("unchecked") Map<String, Object> p0 = ((List<Map<String, Object>>) plan.get("positions")).get(0);
        assertEquals(2L, ((Number) p0.get("vacancy")).longValue());
        assertEquals("0.2", p0.get("projectedLeavers"));
        assertEquals("2.2", p0.get("expectedGap"));
    }

    @Test void rowLevelScopeSelfServiceAndTheInbox() {
        HcmFix f = new HcmFix();
        f.ref("LEAVE_TYPE", "ANNUAL", m("name", "Annual (test)", "annualDays", 18L));
        f.ref("PAY_GRADE", "G1", m("name", "G1 (test)", "currency", "INR", "minSalary", 30_000_000L, "maxSalary", 60_000_000L));
        Doc boss = f.emp("Boss", "CC-1", null, "boss", m());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", m("gender", "FEMALE"));
        Doc ben = f.emp("Ben", "CC-1", boss.number(), "ben", m());
        Doc sal = salary(f, anna, "G1", 40_000_000L, "2025-04-01");
        Principal bossU = f.user("boss"), annaU = f.user("anna"), benU = f.user("ben");
        Principal ess = f.only("ben", "hcm.leaverequest.create", "hcm.leaverequest.submit", "hcm.leaverequest.read", "hcm.module.access", "hcm.inbox.read", "hcm.self.read");
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.create("hcm", "LEAVEREQUEST", m("employee", anna.number(), "leaveType", "ANNUAL", "fromDate", "2026-12-07", "toDate", "2026-12-08"), null, ess), "an employee raises leave only for themselves");
        Doc own = f.e.engine.create("hcm", "LEAVEREQUEST", m("employee", ben.number(), "leaveType", "ANNUAL", "fromDate", "2026-12-07", "toDate", "2026-12-08"), null, ess);
        f.e.engine.transition("hcm", "LEAVEREQUEST", own.number(), "submit", Map.of(), ess);
        Doc leave = f.get("LEAVEREQUEST", own.number());
        assertTrue(f.e.scope.visible(benU, leave) && f.e.scope.visible(bossU, leave) && f.e.scope.visible(f.e.user, leave));
        assertFalse(f.e.scope.visible(annaU, leave), "a colleague does not see it");
        assertFalse(f.e.scope.visible(bossU, sal), "a manager does not see a report's salary record");
        assertTrue(f.e.scope.visible(annaU, sal) && f.e.scope.visible(f.e.user, sal));
        assertFalse(f.e.scope.canSeeEmployee(annaU, ben.number()));
        assertTrue(f.e.scope.canSeeEmployee(bossU, ben.number()) && f.e.scope.canSeeEmployee(bossU, anna.number()));
        assertFalse(f.e.scope.redact(bossU, f.get("EMPLOYEE", anna.number())).data().containsKey("gender"), "gender is restricted to the diversity permission");
        assertTrue(f.e.scope.redact(f.e.user, f.get("EMPLOYEE", anna.number())).data().containsKey("gender"));
        List<Map<String, Object>> inbox = f.e.self.inbox(bossU);
        assertTrue(inbox.stream().anyMatch(i -> "Leave to decide".equals(i.get("type")) && own.number().equals(i.get("number"))), "the manager's inbox shows the team's submitted leave");
        assertFalse(f.e.self.inbox(annaU).stream().anyMatch(i -> "Leave to decide".equals(i.get("type"))), "a colleague's inbox does not");
        Map<String, Object> prof = f.e.self.profile(benU);
        assertEquals(boss.number(), prof.get("manager"));
        assertEquals(ben.number(), prof.get("employee"));
        assertEquals(2, f.e.self.team(bossU).size());
        assertThrows(PlatformException.NotFound.class, () -> f.e.self.profile(f.e.user), "a login without an employee record gets a clear message");
        assertEquals(1, f.e.hcmCore.teamOf(boss.number()).stream().filter(n -> n.equals(anna.number())).count());
    }
}
