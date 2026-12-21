package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsA1Types;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsA1Config;
import com.alphaxine.alphavyne.ps.internal.service.ProjectReportService;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave A1 Project System over the real services (in-memory stores): profiles, element attributes and status, access, availability control, budget documents, plans, close checks, milestones, reports. */
class PsA1Test {
    static final class Fix {
        final PsA1Env e = PsA1Env.inMemory();

        Fix() {
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
            e.refs.create("ps", PsA1Types.AVC_PROFILE, new ReferenceService.Change("AVC1", true, Map.of("name", "AVC (demo)", "warnAtBp", 8000L, "errorAtBp", 10000L, "includeCommitments", false, "useReleasedBudget", false)), e.user);
            e.refs.create("ps", PsA1Types.PROFILE, new ReferenceService.Change("STD", true, Map.of("name", "Standard (demo)", "avcProfile", "AVC1", "profitCentre", "PC-9", "requireElementResponsible", false, "billingElementDefault", true)), e.user);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        Doc project(String profile) {
            Map<String, Object> h = ErpEnv.m("name", "Rollout (demo)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "manager", "pm.one");
            if (profile != null) h.put("profile", profile);
            return e.create("ps", PsDocTypes.PROJECT, h, List.of(wbs("1", "Phase", null, null), wbs("1.1", "Build", "1", 100_000L), wbs("1.2", "Test", "1", 50_000L)));
        }

        static Map<String, Object> wbs(String c, String n, String parent, Long budget) {
            Map<String, Object> m = ErpEnv.m("wbs", c, "name", n);
            if (parent != null) m.put("parent", parent);
            if (budget != null) m.put("budget", budget);
            return m;
        }

        Doc release(Doc p) { return e.engine.transition("ps", PsDocTypes.PROJECT, p.number(), "release", Map.of(), e.user); }

        Doc book(Principal by, Doc p, String w, long amt) {
            return e.engine.create("ps", PsDocTypes.COST, ErpEnv.m("project", p.number(), "wbs", w, "companyCode", "1000", "postingDate", "2026-11-20", "amount", amt, "currency", "INR", "costElement", "Subcontract"), List.of(), by);
        }

        Doc get(Doc p) { return e.engine.get("ps", PsDocTypes.PROJECT, p.number(), e.user); }
    }

    @Test void profileDefaultsAndElementAttributes() {
        Fix f = new Fix();
        Doc p = f.project("STD");
        assertEquals("PC-9", Data.str(p.data(), "profitCentre"));
        assertEquals("AVC1", Data.str(p.data(), "avcProfile"));
        assertTrue(Data.lines(p.data()).stream().filter(l -> Data.bool(l, "leaf")).allMatch(l -> Data.bool(l, "billingElement")), "profile makes leaves billing elements");
        assertThrows(PlatformException.Invalid.class, () -> f.project("NOPE"), "unknown profile");
        Map<String, Object> h = ErpEnv.m("name", "X", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ");
        Map<String, Object> parent = Fix.wbs("1", "P", null, null); parent.put("acctAssign", true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("ps", PsDocTypes.PROJECT, h, List.of(parent, Fix.wbs("1.1", "C", "1", 5L))), "account assignment only on leaves");
    }

    @Test void statusControlOffChangesNothingAndOnGovernsBooking() {
        Fix f = new Fix();
        Doc p = f.release(f.project(null));
        assertTrue(Data.lines(f.get(p).data()).stream().noneMatch(l -> l.get("status") != null), "off: no element status is written");
        f.book(f.e.user, p, "1.1", 1_000L);
        assertThrows(PlatformException.Conflict.class, () -> f.e.psStructure.setStatus(p.number(), "1.1", "teco", false, null, f.e.user), "control off");
        f.cfg(PsA1Config.STATUS_CONTROL, true);
        Doc q = f.release(f.project(null));
        assertEquals("REL", Data.str(Data.lines(f.get(q).data()).get(1), "status"));
        f.e.psStructure.setStatus(q.number(), "1.1", "teco", false, "done (demo)", f.e.user);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> f.book(f.e.user, q, "1.1", 1_000L));
        assertTrue(ex.getMessage().contains("TECO") || ex.errors().toString().contains("TECO"));
        f.book(f.e.user, q, "1.2", 1_000L);   // the rest runs
        f.e.psStructure.setStatus(q.number(), "1", "lock", true, null, f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.book(f.e.user, q, "1.2", 1L), "locked branch");
        Map<String, Object> r = f.e.psStructure.setStatus(q.number(), "1", "unlock", true, null, f.e.user);
        assertTrue(((List<?>) r.get("changed")).size() >= 2);
        f.book(f.e.user, q, "1.2", 1L);
        assertFalse(((List<?>) f.e.psStructure.statuses(f.get(q)).get("history")).isEmpty());
    }

    @Test void availabilityControlWarnsAndBlocksByProfile() {
        Fix f = new Fix();
        Doc p = f.release(f.project("STD"));
        Doc a = f.book(f.e.user, p, "1.1", 70_000L);
        assertEquals("POSTED", a.status());
        f.cfg(PsA1Config.AVC_ENABLED, true);
        Doc w = f.book(f.e.user, p, "1.1", 15_000L);      // 85 % -> warning
        assertEquals("POSTED", w.status());
        assertEquals("WARN", Data.str(w.data(), "avcLevel"));
        Doc b = f.book(f.e.user, p, "1.1", 20_000L);      // 105 % -> error
        assertEquals("BLOCKED", b.status());
        f.cfg(PsA1Config.AVC_ENABLED, false);
        assertEquals("BLOCKED", f.book(f.e.user, p, "1.1", 20_000L).status(), "off: the binary rule still blocks");
    }

    @Test void budgetDocumentsSupplementTransferReleaseAndReturn() {
        Fix f = new Fix();
        Doc p = f.release(f.project(null));
        f.book(f.e.user, p, "1.1", 40_000L);
        Doc sup = f.e.create("ps", PsA1Types.BUDGET, ErpEnv.m("project", p.number(), "budgetKind", "SUPPLEMENT", "docDate", "2026-11-25", "reason", "scope"), List.of(ErpEnv.m("wbs", "1.2", "amount", 10_000L)));
        f.e.engine.transition("ps", PsA1Types.BUDGET, sup.number(), "apply", Map.of(), f.e.user);
        assertEquals(60_000L, Data.lng(Data.lines(f.get(p).data()).get(2), "budget"));
        Doc tr = f.e.create("ps", PsA1Types.BUDGET, ErpEnv.m("project", p.number(), "budgetKind", "TRANSFER", "docDate", "2026-11-25", "reason", "move"), List.of(ErpEnv.m("wbs", "1.1", "toWbs", "1.2", "amount", 20_000L)));
        f.e.engine.transition("ps", PsA1Types.BUDGET, tr.number(), "apply", Map.of(), f.e.user);
        assertEquals(80_000L, Data.lng(Data.lines(f.get(p).data()).get(1), "budget"));
        Doc bad = f.e.create("ps", PsA1Types.BUDGET, ErpEnv.m("project", p.number(), "budgetKind", "RETURN", "docDate", "2026-11-25", "reason", "cut"), List.of(ErpEnv.m("wbs", "1.1", "amount", 50_000L)));
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("ps", PsA1Types.BUDGET, bad.number(), "apply", Map.of(), f.e.user), "cannot cut below actual");
        Doc rel = f.e.create("ps", PsA1Types.BUDGET, ErpEnv.m("project", p.number(), "budgetKind", "RELEASE", "docDate", "2026-11-25", "reason", "stage 1"), List.of(ErpEnv.m("wbs", "1.1", "amount", 30_000L)));
        f.e.engine.transition("ps", PsA1Types.BUDGET, rel.number(), "apply", Map.of(), f.e.user);
        assertEquals(30_000L, Data.lng(Data.lines(f.get(p).data()).get(1), "released"));
        assertEquals(3, ((List<?>) f.get(p).data().get("budgetHistory")).size());
        assertEquals(160_000L, Data.lng(f.get(p).data(), "totalBudget"));
    }

    @Test void accessByProjectHidesProjectsFromOutsiders() {
        Fix f = new Fix();
        Doc p = f.release(f.project(null));
        Set<String> perms = new HashSet<>(f.e.user.permissions()); perms.remove(PsA1Types.P_ACCESS_ALL);
        Principal outsider = new Principal("u-x", "outsider", "Outsider", perms, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        assertEquals(1, f.e.engine.list("ps", PsDocTypes.PROJECT, RecordStore.Query.of(PsDocTypes.PROJECT), outsider).size(), "off: everyone sees it");
        f.cfg(PsA1Config.ACCESS_BY_PROJECT, true);
        assertEquals(0, f.e.engine.list("ps", PsDocTypes.PROJECT, RecordStore.Query.of(PsDocTypes.PROJECT), outsider).size());
        assertThrows(PlatformException.NotFound.class, () -> f.e.engine.get("ps", PsDocTypes.PROJECT, p.number(), outsider));
        f.e.create("ps", PsA1Types.MEMBER, ErpEnv.m("project", p.number(), "user", "outsider", "role", "VIEWER"), List.of());
        assertEquals(1, f.e.engine.list("ps", PsDocTypes.PROJECT, RecordStore.Query.of(PsDocTypes.PROJECT), outsider).size());
        assertThrows(PlatformException.Forbidden.class, () -> f.book(outsider, p, "1.1", 1L), "a viewer cannot book");
        assertEquals(1, f.e.engine.list("ps", PsDocTypes.PROJECT, RecordStore.Query.of(PsDocTypes.PROJECT), f.e.user).size(), "access_all sees it");
    }

    @Test void planActivationEvmAndReports() {
        Fix f = new Fix();
        Doc p = f.release(f.project(null));
        f.e.refs.create("ps", PsA1Types.COST_ELEMENT, new ReferenceService.Change("SUBCONTRACT", true, Map.of("name", "Subcontract (demo)", "category", "SUBCONTRACT")), f.e.user);
        Doc plan = f.e.create("ps", PsA1Types.PLAN, ErpEnv.m("project", p.number(), "purpose", "PLAN"), List.of(ErpEnv.m("wbs", "1.1", "kind", "COST", "costElement", "Subcontract", "period", "2026-11", "qty", 10, "unitCost", 5_000L), ErpEnv.m("wbs", "1.1", "kind", "COST", "costElement", "Subcontract", "period", "2026-12", "amount", 30_000L)));
        assertEquals(80_000L, Data.lng(plan.data(), "totalCost"));
        f.e.engine.transition("ps", PsA1Types.PLAN, plan.number(), "activate", Map.of(), f.e.user);
        Doc plan2 = f.e.create("ps", PsA1Types.PLAN, ErpEnv.m("project", p.number(), "purpose", "PLAN"), List.of(ErpEnv.m("wbs", "1.1", "kind", "COST", "costElement", "Subcontract", "period", "2026-11", "amount", 10_000L)));
        f.e.engine.transition("ps", PsA1Types.PLAN, plan2.number(), "activate", Map.of(), f.e.user);
        assertEquals("SUPERSEDED", f.e.engine.get("ps", PsA1Types.PLAN, plan.number(), f.e.user).status());
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("ps", PsA1Types.PLAN, ErpEnv.m("project", p.number(), "purpose", "PLAN"), List.of(ErpEnv.m("kind", "COST", "costElement", "x", "period", "2026-11", "amount", 1L))), "plan line needs an element");
        f.book(f.e.user, p, "1.1", 4_000L);
        Map<String, Object> items = f.e.psReports.lineItems(List.of(f.get(p)), ProjectReportService.filter(null, null, null, null, null, "type", null, 0), null);
        assertEquals(4_000L, Data.lng((Map<String, Object>) items.get("totals"), "actual"));
        assertEquals(10_000L, Data.lng((Map<String, Object>) items.get("totals"), "plan"));
        Map<String, Object> ce = f.e.psReports.costElements(List.of(f.get(p)), ProjectReportService.filter(null, null, null, null, null, null, null, 0));
        assertEquals("SUBCONTRACT", ((Map<String, Object>) ((List<?>) ce.get("rows")).get(0)).get("category"));
        Map<String, Object> h = f.e.psReports.hierarchy(f.get(p), null);
        assertEquals(4_000L, Data.lng((Map<String, Object>) ((List<?>) h.get("rows")).get(0), "actual"), "parent rolls up");
        assertThrows(PlatformException.Invalid.class, () -> ProjectReportService.filter("NOPE", null, null, null, null, null, null, 0));
        Map<String, Object> m = f.e.psReports.margin(List.of(f.get(p)), "manager");
        assertEquals(1, ((List<?>) m.get("groups")).size());
    }

    @Test void closeChecksArchiveAndReconciliationRun() {
        Fix f = new Fix();
        Doc p = f.release(f.project(null));
        Doc blocked = f.book(f.e.user, p, "1.1", 120_000L);
        assertEquals("BLOCKED", blocked.status());
        assertTrue(((List<?>) f.e.psClose.report(f.get(p)).get("items")).size() >= 1);
        f.e.engine.transition("ps", PsDocTypes.PROJECT, p.number(), "close", Map.of(), f.e.user);   // off: plain status change
        Doc q = f.release(f.project(null));
        f.book(f.e.user, q, "1.1", 120_000L);
        f.cfg(PsA1Config.CLOSE_ENFORCE, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("ps", PsDocTypes.PROJECT, q.number(), "close", Map.of(), f.e.user));
        Doc closed = f.e.engine.transition("ps", PsDocTypes.PROJECT, q.number(), "close", Map.of("overrideReason", "customer cancelled (demo)"), f.e.user);
        assertEquals("customer cancelled (demo)", Data.str((Map<String, Object>) closed.data().get("closeChecks"), "overrideReason"));
        Doc arch = f.e.engine.transition("ps", PsDocTypes.PROJECT, q.number(), "archive", Map.of(), f.e.user);
        assertEquals("ARCHIVED", arch.status());
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.update("ps", PsDocTypes.PROJECT, q.number(), Map.of(), List.of(), null, f.e.user), "read only");
        Doc run = f.e.create("ps", PsA1Types.RECON, ErpEnv.m("project", p.number(), "runDate", "2026-12-01"), List.of());
        assertTrue(run.data().get("snapshot") instanceof Map);
        f.e.engine.transition("ps", PsA1Types.RECON, run.number(), "signoff", Map.of(), f.e.user);
    }

    @Test void milestoneTrendKeepsForecastHistory() {
        Fix f = new Fix();
        Doc p = f.e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "M", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "customer", f.e.partner("CUSTOMER")), List.of(Fix.wbs("1", "A", null, 10L)));
        f.e.refs.create("ps", PsA1Types.MILESTONE_TYPE, new ReferenceService.Change("BILLING", true, Map.of("name", "Billing", "usage", "BILLING", "publishEvent", true)), f.e.user);
        Doc plan = f.e.create("ps", PsDocTypes.BILLPLAN, ErpEnv.m("project", p.number(), "contractValue", 1_000L), List.of(ErpEnv.m("name", "Go-live", "percentBp", 10000L, "dueDate", "2026-12-01", "milestoneType", "BILLING")));
        f.e.engine.transition("ps", PsDocTypes.BILLPLAN, plan.number(), "activate", Map.of(), f.e.user);
        f.e.engine.transition("ps", PsDocTypes.BILLPLAN, plan.number(), "reforecast", Map.of("line", 1L, "on", "2026-12-20", "reason", "customer delay (demo)"), f.e.user);
        Map<String, Object> t = f.e.psMilestones.trend(p.number());
        Map<String, Object> row = (Map<String, Object>) ((List<?>) t.get("rows")).get(0);
        assertEquals(19L, ((Number) row.get("slipDays")).longValue());
        assertEquals(1L, ((Number) row.get("changes")).longValue());
    }
}
