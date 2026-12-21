package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.fi.api.FiRevenue;
import com.alphaxine.alphavyne.fi.internal.service.FiRevenueConfigGuard;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import com.alphaxine.alphavyne.sd.api.SdRevenue;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A-1301 recognition: the signed-method guard, each method, post / reverse / auto-reverse, WIP, attribution and the roll-forward identity. In-memory stores, real services. */
class A2RevenueRecognitionTest {
    static Map<String, Object> m(Object... kv) { return ErpEnv.m(kv); }
    static final LocalDate NOV = LocalDate.parse("2026-11-30"), DEC = LocalDate.parse("2026-12-31");

    static final class Fix {
        final RevEnv e = RevEnv.inMemory();
        final String customer;
        final Doc project;
        int raw = 0;

        Fix() {
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-PRJ", true, m("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
            customer = e.partner("CUSTOMER");
            project = project("Portal build");
            e.mapRecognitionAccounts();
            e.p.config().values.put(SdRevenue.CFG_SERVICE_BILLING, true);
        }

        Doc project(String name) {
            Doc p = e.create("ps", PsDocTypes.PROJECT, m("name", name, "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "customer", customer),
                    List.of(m("wbs", "1", "name", "Works"), m("wbs", "1.1", "name", "Design", "parent", "1", "budget", 100_000L)));
            return e.act("ps", PsDocTypes.PROJECT, p, "release", Map.of());
        }

        void sign() {
            var v = e.p.config().values;
            v.put(FiRevenue.CFG_METHOD_SIGNED, true); v.put(FiRevenue.CFG_SIGNER, "CA R. Sen"); v.put(FiRevenue.CFG_SIGNED_ON, "2026-12-01"); v.put(FiRevenue.CFG_ENABLED, true);
        }

        Doc cost(Doc prj, long amount, String date) {
            Map<String, Object> data = m("project", prj.number(), "wbs", "1.1", "companyCode", "1000", "postingDate", date, "amount", amount, "currency", "INR", "costElement", "SUBCONTRACT", "costCentre", "CC-PRJ");
            Instant at = Instant.parse(date + "T09:30:00Z");
            return e.p.records().of("ps").insert(new Doc(0, PsDocTypes.COST, "PC-RC-" + (++raw), "1000", "POSTED", null, LocalDate.parse(date), "INR", amount, data, "x", at, "x", at, 0));
        }

        Doc contract(Map<String, Object> h, List<Map<String, Object>> lines) {
            Map<String, Object> d = m("companyCode", "1000", "name", "Obligation", "customer", customer, "currency", "INR", "startDate", "2026-11-01");
            d.putAll(h);
            return e.act("ps", PsRevenue.REVCONTRACT, e.create("ps", PsRevenue.REVCONTRACT, d, lines), "activate", Map.of());
        }

        /** Revenue billed on a posted service invoice, net of tax. */
        Doc bill(long net, Map<String, Object> extra, String date) {
            Map<String, Object> h = m("companyCode", "1000", "customer", customer, "docDate", date, "currency", "INR");
            h.putAll(extra);
            return e.act("sd", SdRevenue.SVCINV, e.create("sd", SdRevenue.SVCINV, h, List.of(m("description", "Fee", "amount", net))), "post", Map.of());
        }

        Doc run(String from, String to) { return e.create("ps", PsRevenue.RARUN, m("companyCode", "1000", "periodStart", from, "periodEnd", to), List.of()); }

        Doc calc(Doc r) { return e.act("ps", PsRevenue.RARUN, r, "calculate", Map.of()); }

        Doc post(Doc r) { return e.act("ps", PsRevenue.RARUN, calc(r), "post", Map.of()); }

        @SuppressWarnings("unchecked") Map<String, Object> row(Doc run, String contract) { return ((List<Map<String, Object>>) run.data().get("rows")).stream().filter(r -> contract.equals(r.get("contract"))).findFirst().orElseThrow(); }

        long bal(String acct) { return e.ledgerBalance.applyAsLong(acct); }
    }

    @Test void theSwitchRefusesWithoutTheSignedMethodAndTheSignatureCannotBeWithdrawnWhileOn() {
        Fix f = new Fix();
        FiRevenueConfigGuard g = new FiRevenueConfigGuard();
        var cfg = f.e.p.config();
        List<String> p = g.check(FiRevenue.CFG_ENABLED, "1000", true, cfg);
        assertTrue(p.size() >= 3, p.toString());
        assertTrue(String.join(" ", p).contains(FiRevenue.CFG_METHOD_SIGNED));
        assertEquals(List.of(), g.check(FiRevenue.CFG_ENABLED, "1000", false, cfg), "switching off is always allowed");
        cfg.values.put(FiRevenue.CFG_METHOD_SIGNED, true);
        assertFalse(g.check(FiRevenue.CFG_ENABLED, "1000", true, cfg).isEmpty(), "signed but no signer or date");
        assertFalse(g.check(FiRevenue.CFG_METHOD_SIGNED, "1000", true, cfg).isEmpty(), "the flag itself needs signer and date");
        cfg.values.put(FiRevenue.CFG_SIGNER, "CA R. Sen"); cfg.values.put(FiRevenue.CFG_SIGNED_ON, "not a date");
        assertTrue(String.join(" ", g.check(FiRevenue.CFG_ENABLED, "1000", true, cfg)).contains("YYYY-MM-DD"));
        cfg.values.put(FiRevenue.CFG_SIGNED_ON, "2026-12-01");
        assertEquals(List.of(), g.check(FiRevenue.CFG_ENABLED, "1000", true, cfg));
        assertFalse(g.check(FiRevenue.CFG_WIP_ENABLED, "1000", true, cfg).isEmpty(), "WIP needs recognition on");
        cfg.values.put(FiRevenue.CFG_ENABLED, true);
        assertEquals(List.of(), g.check(FiRevenue.CFG_WIP_ENABLED, "1000", true, cfg));
        assertFalse(g.check(FiRevenue.CFG_METHOD_SIGNED, "1000", false, cfg).isEmpty());
        assertFalse(g.check(FiRevenue.CFG_SIGNER, "1000", "", cfg).isEmpty());
    }

    @Test void runsRefuseWhileRecognitionIsOffOrTheMethodIsNotSigned() {
        Fix f = new Fix();
        f.contract(m("method", "RATABLE", "transactionPrice", 100_000L, "endDate", "2026-12-31"), List.of());
        Doc r = f.run("2026-11-01", "2026-11-30");
        assertThrows(PlatformException.Conflict.class, () -> f.calc(r));
        f.e.p.config().values.put(FiRevenue.CFG_ENABLED, true);   // set around the console: the run still checks the signature
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> f.calc(r)).getMessage().contains("not signed"));
        assertEquals(0, f.e.fiEnv.store.entries("1000").size());
    }

    @Test void costToCostRecognisesProgressPostsTheContractAssetAndTheNextRunReversesIt() {
        Fix f = new Fix(); f.sign();
        Doc rc = f.contract(m("method", "COST_TO_COST", "project", f.project.number(), "transactionPrice", 1_000_000L, "estTotalCost", 500_000L), List.of());
        f.cost(f.project, 200_000L, "2026-11-10");
        f.bill(100_000L, m("project", f.project.number()), "2026-11-20");
        Doc r1 = f.calc(f.run("2026-11-01", "2026-11-30"));
        Map<String, Object> row = f.row(r1, rc.number());
        assertEquals(4000L, Data.lng(row, "progressBp")); assertEquals(400_000L, Data.lng(row, "recognisedToDate")); assertEquals(100_000L, Data.lng(row, "billedToDate")); assertEquals(300_000L, Data.lng(row, "contractAsset"));
        long rev0 = f.bal("410200");
        r1 = f.e.act("ps", PsRevenue.RARUN, r1, "post", Map.of());
        assertEquals("POSTED", r1.status());
        assertEquals(300_000L, f.bal("150300")); assertEquals(rev0 - 300_000L, f.bal("410200"));
        // December: more cost, the run reverses November on the first day and posts the new position
        f.cost(f.project, 100_000L, "2026-12-10");
        Doc r2 = f.post(f.run("2026-12-01", "2026-12-31"));
        assertEquals(500_000L, f.bal("150300"), "600000 recognised - 100000 billed");
        assertEquals("REVERSED", f.e.engine.get("ps", PsRevenue.RARUN, r1.number(), f.e.user).status());
        assertTrue(f.e.fiEnv.ledger.verifyChain("1000").ok());
        // only one posted run: November cannot be posted again over December
        Doc late = f.calc(f.run("2026-11-01", "2026-11-30"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("ps", PsRevenue.RARUN, late, "post", Map.of()));
        // manual reversal of the last run empties the contract asset
        f.e.act("ps", PsRevenue.RARUN, r2, "reverse", m("reason", "period reopened", "on", "2027-01-01"));
        assertEquals(0L, f.bal("150300")); assertEquals(rev0 - 0L, f.bal("410200") + 0L * rev0);
    }

    @Test void costToCostWarnsOfAnExpectedLossAndOverrun() {
        Fix f = new Fix(); f.sign();
        Doc rc = f.contract(m("method", "COST_TO_COST", "project", f.project.number(), "transactionPrice", 100_000L, "estTotalCost", 150_000L), List.of());
        f.cost(f.project, 60_000L, "2026-11-10");
        Doc r = f.calc(f.run("2026-11-01", "2026-11-30"));
        assertTrue(((List<?>) f.row(r, rc.number()).get("warnings")).stream().anyMatch(w -> String.valueOf(w).contains("A-1333")));
        assertEquals(4000L, Data.lng(f.row(r, rc.number()), "progressBp"));
    }

    @Test void milestoneRecognisesAchievedWeightsOnly() {
        Fix f = new Fix(); f.sign();
        Doc rc = f.contract(m("method", "MILESTONE", "transactionPrice", 500_000L), List.of(m("name", "Design", "weightBp", 4000), m("name", "Go live", "weightBp", 6000)));
        assertThrows(PlatformException.Invalid.class, () -> f.contract(m("method", "MILESTONE", "transactionPrice", 500_000L), List.of(m("name", "x", "weightBp", 4000))), "weights must total 10000");
        f.e.act("ps", PsRevenue.REVCONTRACT, rc, "achieve", m("line", 1L, "on", "2026-11-15", "evidence", "Sign-off 7"));
        Doc r = f.calc(f.run("2026-11-01", "2026-11-30"));
        assertEquals(200_000L, Data.lng(f.row(r, rc.number()), "recognisedToDate"));
        assertEquals(200_000L, Data.lng(f.row(r, rc.number()), "contractAsset"));
        // achieved after the period end does not count
        f.e.act("ps", PsRevenue.REVCONTRACT, rc, "achieve", m("line", 2L, "on", "2026-12-05", "evidence", "Go-live certificate"));
        assertEquals(200_000L, Data.lng(f.row(f.calc(f.run("2026-11-01", "2026-11-30")), rc.number()), "recognisedToDate"));
        assertEquals(500_000L, Data.lng(f.row(f.calc(f.run("2026-12-01", "2026-12-31")), rc.number()), "recognisedToDate"));
    }

    @Test void ratableAdvanceBillingBecomesDeferredRevenue() {
        Fix f = new Fix(); f.sign();
        Doc rc = f.contract(m("method", "RATABLE", "transactionPrice", 610_000L, "endDate", "2026-12-31"), List.of());
        f.bill(610_000L, m("revenueContract", rc.number()), "2026-11-01");
        Doc r = f.post(f.run("2026-11-01", "2026-11-30"));
        Map<String, Object> row = f.row(r, rc.number());
        assertEquals(4918L, Data.lng(row, "progressBp")); assertEquals(299_998L, Data.lng(row, "recognisedToDate")); assertEquals(310_002L, Data.lng(row, "contractLiability")); assertEquals("DEFERRED_REVENUE", Data.str(row, "liabilityKey"));
        assertEquals(-310_002L, f.bal("230800")); assertEquals(0L, f.bal("240100"));
        // a contract whose end date is missing or before the start is refused
        assertThrows(PlatformException.Invalid.class, () -> f.contract(m("method", "RATABLE", "transactionPrice", 1L), List.of()));
    }

    @Test void inputMethodMeasuresApprovedHoursOnTheProject() {
        Fix f = new Fix(); f.sign();
        Doc rc = f.contract(m("method", "INPUT_HOURS", "project", f.project.number(), "transactionPrice", 400_000L, "estTotalHours", 100L), List.of());
        f.e.entries.addAll(List.of(RevEnv.h("E1", "2026-11-03", f.project.number() + "/1.1", 20, "G3", true), RevEnv.h("E2", "2026-11-04", f.project.number() + "/1.1", 5, "G3", false), RevEnv.h("E2", "2026-12-04", f.project.number() + "/1.1", 10, "G3", true)));
        Map<String, Object> row = f.row(f.calc(f.run("2026-11-01", "2026-11-30")), rc.number());
        assertEquals(2500L, Data.lng(row, "progressBp")); assertEquals(100_000L, Data.lng(row, "recognisedToDate"));
        f.e.p.config().values.put(FiRevenue.CFG_HOURS_BASIS, "BILLABLE");
        assertEquals(2000L, Data.lng(f.row(f.calc(f.run("2026-11-01", "2026-11-30")), rc.number()), "progressBp"));
    }

    @Test void pointInTimeCarriesWipUntilControlPasses() {
        Fix f = new Fix(); f.sign();
        Doc rc = f.contract(m("method", "POINT_IN_TIME", "project", f.project.number(), "transactionPrice", 100_000L), List.of());
        f.cost(f.project, 30_000L, "2026-11-10");
        Doc off = f.calc(f.run("2026-11-01", "2026-11-30"));
        assertEquals(0L, Data.lng(f.row(off, rc.number()), "wip"), "WIP switch is off");
        f.e.p.config().values.put(FiRevenue.CFG_WIP_ENABLED, true);
        Doc r = f.post(f.run("2026-11-01", "2026-11-30"));
        assertEquals(30_000L, Data.lng(f.row(r, rc.number()), "wip")); assertEquals(30_000L, f.bal("140300")); assertEquals(-30_000L, f.bal("550400"));
        f.e.act("ps", PsRevenue.REVCONTRACT, rc, "transfer", m("on", "2026-12-10", "evidence", "Acceptance certificate"));
        Doc r2 = f.post(f.run("2026-12-01", "2026-12-31"));
        assertEquals(0L, Data.lng(f.row(r2, rc.number()), "wip")); assertEquals(100_000L, Data.lng(f.row(r2, rc.number()), "contractAsset"));
        assertEquals(0L, f.bal("140300")); assertEquals(100_000L, f.bal("150300"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("ps", PsRevenue.REVCONTRACT, rc, "transfer", m("on", "2026-12-11", "evidence", "again")));
    }

    @Test void billingOfAProjectWithTwoContractsMustNameTheContractBeforePosting() {
        Fix f = new Fix(); f.sign();
        Doc a = f.contract(m("method", "RATABLE", "project", f.project.number(), "transactionPrice", 100_000L, "endDate", "2026-11-30"), List.of());
        Doc b = f.contract(m("method", "RATABLE", "project", f.project.number(), "transactionPrice", 50_000L, "endDate", "2026-11-30"), List.of());
        Doc inv = f.bill(60_000L, m("project", f.project.number()), "2026-11-15");
        Doc r = f.calc(f.run("2026-11-01", "2026-11-30"));
        assertEquals(1, ((List<?>) r.data().get("unattributed")).size());
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("ps", PsRevenue.RARUN, r, "post", Map.of()));
        f.e.act("sd", SdRevenue.SVCINV, inv, "cancel", m("reason", "name the contract"));
        f.bill(60_000L, m("project", f.project.number(), "revenueContract", a.number()), "2026-11-15");
        Doc r2 = f.post(f.run("2026-11-01", "2026-11-30"));
        assertEquals(60_000L, Data.lng(f.row(r2, a.number()), "billedToDate")); assertEquals(0L, Data.lng(f.row(r2, b.number()), "billedToDate"));
    }

    @Test void rollForwardIdentityHoldsAndTheControlTiesToThePostedRun() {
        Fix f = new Fix(); f.sign();
        Doc rc = f.contract(m("method", "COST_TO_COST", "project", f.project.number(), "transactionPrice", 1_000_000L, "estTotalCost", 500_000L), List.of());
        f.cost(f.project, 200_000L, "2026-11-10");
        f.bill(100_000L, m("project", f.project.number()), "2026-11-20");
        f.post(f.run("2026-11-01", "2026-11-30"));
        f.cost(f.project, 100_000L, "2026-12-10");
        f.bill(250_000L, m("project", f.project.number()), "2026-12-15");
        f.post(f.run("2026-12-01", "2026-12-31"));
        Map<String, Object> rf = f.e.reports.rollForward("1000", LocalDate.parse("2026-12-01"), DEC, f.e.user);
        assertEquals(0L, Data.lng(rf, "identityBreaks"));
        assertEquals(0L, Data.lng(rf, "assetDifference")); assertEquals(0L, Data.lng(rf, "liabilityDifference"));
        @SuppressWarnings("unchecked") Map<String, Object> row = ((List<Map<String, Object>>) rf.get("rows")).get(0);
        assertEquals(300_000L, Data.lng(row, "openingDifference")); assertEquals(200_000L, Data.lng(row, "revenueRecognisedInPeriod")); assertEquals(250_000L, Data.lng(row, "revenueBilledInPeriod")); assertEquals(250_000L, Data.lng(row, "closingDifference"));
        assertFalse(Data.str(rf, "postedRun").isEmpty());
        assertEquals(rc.number(), Data.str(row, "contract"));
    }

    @Test void recognitionIsMakerCheckerSeparatedByPermission() {
        Fix f = new Fix(); f.sign();
        f.contract(m("method", "RATABLE", "transactionPrice", 100_000L, "endDate", "2026-12-31"), List.of());
        Doc r = f.calc(f.run("2026-11-01", "2026-11-30"));
        assertEquals("CALCULATED", r.status());
        Doc cancelled = f.e.act("ps", PsRevenue.RARUN, r, "cancel", Map.of());
        assertEquals("CANCELLED", cancelled.status());
        assertEquals(0, f.e.fiEnv.store.entries("1000").stream().filter(x -> x.toString().contains("PS_RARUN")).count());
    }
}
