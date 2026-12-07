package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Projects over the real services (in-memory stores): WBS rules, cost bookings with budget control and override, Controlling actuals, rolled-up budget against actual. */
class PsScenarioTest {
    static final class Fix {
        final ErpEnv e = ErpEnv.inMemory();
        final Principal pm;

        Fix() {
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
            Set<String> perms = new HashSet<>(e.user.permissions()); perms.remove(PsDocTypes.P_COST_OVERRIDE);
            pm = new Principal("u-pm", "project.manager", "Project manager", perms, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        }

        Doc project(List<Map<String, Object>> wbs) {
            return e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Plant extension (demo)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ"), wbs);
        }

        static Map<String, Object> w(String code, String name, String parent, Long budget) {
            Map<String, Object> m = ErpEnv.m("wbs", code, "name", name);
            if (parent != null) m.put("parent", parent);
            if (budget != null) m.put("budget", budget);
            return m;
        }

        Doc book(Principal by, Doc prj, String wbs, long amount) {
            return e.engine.create("ps", PsDocTypes.COST, ErpEnv.m("project", prj.number(), "wbs", wbs, "companyCode", "1000", "postingDate", "2026-11-20", "amount", amount, "currency", "INR", "costElement", "Subcontract (demo)"), List.of(), by);
        }
    }

    @Test void wbsRulesAreEnforced() {
        Fix f = new Fix();
        assertThrows(PlatformException.Invalid.class, () -> f.project(List.of()), "needs elements");
        assertThrows(PlatformException.Invalid.class, () -> f.project(List.of(Fix.w("1", "Civil", null, 10L), Fix.w("1", "Dup", null, 5L))), "duplicate code");
        assertThrows(PlatformException.Invalid.class, () -> f.project(List.of(Fix.w("1", "Civil", null, 1_000L), Fix.w("1.1", "Foundations", "1", 500L))), "a parent is a roll-up: it carries no budget");
        assertThrows(PlatformException.Invalid.class, () -> f.project(List.of(Fix.w("1", "A", "2", null), Fix.w("2", "B", "1", null))), "cycle");
        assertThrows(PlatformException.Invalid.class, () -> f.project(List.of(Fix.w("1.1", "Orphan", "1", 5L))), "unknown parent");
    }

    @Test void bookingsAreControlledAgainstTheBudgetAndRolledUp() {
        Fix f = new Fix();
        Doc p = f.project(List.of(Fix.w("1", "Civil", null, null), Fix.w("1.1", "Foundations", "1", 100_000L), Fix.w("1.2", "Structure", "1", 50_000L), Fix.w("2", "Equipment", null, 20_000L)));
        assertEquals(170_000L, Data.lng(p.data(), "totalBudget"));
        assertThrows(PlatformException.Invalid.class, () -> f.book(f.pm, p, "1.1", 10L), "the project is not released");
        f.e.act("ps", PsDocTypes.PROJECT, p.number(), "release", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.book(f.pm, p, "1", 10L), "bookings go on leaf elements");
        assertThrows(PlatformException.Invalid.class, () -> f.book(f.pm, p, "9", 10L), "unknown element");
        Doc c1 = f.book(f.pm, p, "1.1", 60_000L);
        assertEquals("POSTED", c1.status());
        Doc over = f.book(f.pm, p, "1.1", 50_000L);
        assertEquals("BLOCKED", over.status(), "110,000 against 100,000: held, not posted");
        assertEquals(60_000L, ((Number) f.e.projects.budgetVsActual(p.number()).get("totalActual")).longValue());
        assertThrows(PlatformException.Forbidden.class, () -> f.e.act("ps", PsDocTypes.COST, over.number(), "release_overrun", f.pm), "the project manager cannot allow their own overrun");
        assertEquals("POSTED", f.e.act("ps", PsDocTypes.COST, over.number(), "release_overrun", f.e.user).status());
        Doc rejected = f.book(f.pm, p, "1.1", 7_000L);
        assertEquals("REJECTED", f.e.engine.transition("ps", PsDocTypes.COST, rejected.number(), "reject_overrun", ErpEnv.m("reason", "not agreed (demo)"), f.e.user).status());
        f.book(f.pm, p, "2", 5_000L);
        Map<String, Object> r = f.e.projects.budgetVsActual(p.number());
        assertEquals(170_000L, ((Number) r.get("totalBudget")).longValue());
        assertEquals(115_000L, ((Number) r.get("totalActual")).longValue());
        @SuppressWarnings("unchecked") Map<String, Object> civil = ((List<Map<String, Object>>) r.get("rows")).stream().filter(x -> "1".equals(x.get("wbs"))).findFirst().orElseThrow();
        assertEquals(150_000L, ((Number) civil.get("budget")).longValue(), "the parent rolls up its children");
        assertEquals(110_000L, ((Number) civil.get("actual")).longValue());
        assertEquals(115_000L, ((Number) f.e.costing.actuals("1000", null, null, "CC-PRJ").get("total")).longValue(), "Controlling carries the same cost on the project's cost centre");
        // a reversal takes the cost out of both
        f.e.engine.transition("ps", PsDocTypes.COST, over.number(), "reverse", ErpEnv.m("reason", "booked twice (demo)"), f.pm);
        assertEquals(65_000L, ((Number) f.e.projects.budgetVsActual(p.number()).get("totalActual")).longValue());
        assertEquals(65_000L, ((Number) f.e.costing.actuals("1000", null, null, "CC-PRJ").get("total")).longValue());
        // overruns can be allowed by configuration
        f.e.p.config().values.put(PsModuleConfig.Keys.BLOCK_OVERRUN, false);
        assertEquals("POSTED", f.book(f.pm, p, "2", 40_000L).status(), "with the switch off an overrun is simply booked");
        f.e.act("ps", PsDocTypes.PROJECT, p.number(), "close", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.book(f.pm, p, "2", 1L), "closed");
    }
}
