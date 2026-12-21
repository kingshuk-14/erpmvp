package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoPa;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW3;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PS-034, CO-046: settlement of project cost to cost centres, internal orders, profitability segments, the ledger and (fail closed) assets. */
class PsSettlementW3Test {
    static final class Fix {
        final CoPsW3Env e = CoPsW3Env.inMemory();
        Doc prj;

        Fix() {
            for (String c : new String[] {"CC-PRJ", "CC-A", "CC-B"}) e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change(c, true, Map.of("name", c, "activityRatePerHour", 0L, "profitCentre", "PC-1", "responsible", "sales.user")), e.user);
            Doc p = e.create("ps", PsDocTypes.PROJECT, m("name", "Internal platform", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "manager", "pm.one"),
                    List.of(m("wbs", "1", "name", "Phase"), m("wbs", "1.1", "name", "Build", "parent", "1", "budget", 100_000_000L), m("wbs", "1.2", "name", "Test", "parent", "1", "budget", 50_000_000L)));
            prj = e.engine.transition("ps", PsDocTypes.PROJECT, p.number(), "release", Map.of(), e.user);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void cost(String wbs, long amount, String date, String element) {
            e.create("ps", PsDocTypes.COST, m("project", prj.number(), "wbs", wbs, "companyCode", "1000", "postingDate", date, "amount", amount, "currency", "INR", "costElement", element), null);
        }

        void rule(String code, String wbs, String type, String receiver, long bp) {
            Map<String, Object> d = m("project", prj.number(), "receiverType", type, "receiver", receiver, "shareBp", bp);
            if (wbs != null) d.put("wbs", wbs);
            e.refs.create("ps", PsW3.SETTLEMENT_RULE, new Change(code, true, d), e.user);
        }

        Doc settle(String date) { return e.create("ps", PsW3.SETTLEMENT, m("companyCode", "1000", "project", prj.number(), "postingDate", date), null); }

        long cc(String cc) { return Data.lng(((ErpEnv) e).costing.actuals("1000", null, null, cc), "total"); }
    }

    @Test void settlementIsOffByDefaultAndNothingMovesWhenItIs() {
        Fix f = new Fix();
        f.cost("1.1", 1_000_000L, "2026-11-10", "Labour");
        f.rule("R1", null, "COST_CENTRE", "CC-A", 10_000L);
        long net = f.e.ledgerNet.getAsLong();
        String head = f.e.ledgerHead.get();
        PlatformException x = assertThrows(PlatformException.class, () -> f.settle("2026-11-30"));
        assertTrue(x.getMessage().contains("switched off"), x.getMessage());
        assertEquals(1_000_000L, f.cc("CC-PRJ"), "the project cost centre keeps its cost");
        assertEquals(head, f.e.ledgerHead.get());
        assertEquals(net, f.e.ledgerNet.getAsLong());
    }

    @Test void costIsSettledToCostCentresByShareAndTheProjectClears() {
        Fix f = new Fix();
        f.cfg(PsW3.CFG_SETTLEMENT, true);
        f.cost("1.1", 1_000_001L, "2026-11-10", "Labour");
        f.cost("1.2", 500_000L, "2026-11-12", "Travel");
        f.rule("R1", null, "COST_CENTRE", "CC-A", 6_000L);
        f.rule("R2", null, "COST_CENTRE", "CC-B", 4_000L);
        assertThrows(PlatformException.class, () -> f.rule("R3", null, "COST_CENTRE", "CC-B", 1L), "over 10000 in the same scope");
        Doc s = f.settle("2026-11-30");
        assertEquals(1_500_001L, s.amount());
        assertEquals(4, Data.lines(s.data()).size());
        s = f.e.engine.transition("ps", PsW3.SETTLEMENT, s.number(), "post", Map.of(), f.e.user);
        assertEquals("POSTED", s.status());
        assertEquals(0L, f.cc("CC-PRJ"), "the project clears");
        assertEquals(1_500_001L, f.cc("CC-A") + f.cc("CC-B"));
        PlatformException again = assertThrows(PlatformException.class, () -> f.settle("2026-11-30"));
        assertTrue(again.getMessage().contains("Nothing to settle"), again.getMessage());
        // reversal restores the project and the receivers
        f.e.engine.transition("ps", PsW3.SETTLEMENT, s.number(), "reverse", m("reason", "wrong rule"), f.e.user);
        assertEquals(1_500_001L, f.cc("CC-PRJ"));
        assertEquals(0L, f.cc("CC-A") + f.cc("CC-B"));
        Doc again2 = f.settle("2026-11-30");
        assertEquals(1_500_001L, again2.amount(), "after a reversal the cost is unsettled again");
    }

    @Test void aWbsElementWithoutARuleIsAnErrorUnlessPartialAndRulesMustTotal10000() {
        Fix f = new Fix();
        f.cfg(PsW3.CFG_SETTLEMENT, true);
        f.cost("1.1", 100L, "2026-11-10", "Labour");
        f.cost("1.2", 200L, "2026-11-10", "Labour");
        f.rule("R1", "1.1", "COST_CENTRE", "CC-A", 10_000L);
        PlatformException x = assertThrows(PlatformException.class, () -> f.settle("2026-11-30"));
        assertTrue(x.getMessage().contains("1.2") && x.getMessage().contains("no settlement rule") || x.errors().toString().contains("no settlement rule"), x.getMessage() + x.errors());
        Doc p = f.e.create("ps", PsW3.SETTLEMENT, m("companyCode", "1000", "project", f.prj.number(), "postingDate", "2026-11-30", "partial", "YES"), null);
        assertEquals(100L, p.amount(), "only what has a rule");
        f.rule("R2", "1.2", "COST_CENTRE", "CC-B", 5_000L);
        PlatformException y = assertThrows(PlatformException.class, () -> f.settle("2026-11-30"));
        assertTrue((y.getMessage() + y.errors()).contains("must total 10000"), y.getMessage() + y.errors());
    }

    @Test void aRuleOnAnElementCoversItsChildrenAndAStaleDraftCannotBePosted() {
        Fix f = new Fix();
        f.cfg(PsW3.CFG_SETTLEMENT, true);
        f.cost("1.1", 300L, "2026-11-10", "Labour");
        f.rule("R1", "1", "COST_CENTRE", "CC-A", 10_000L);
        Doc d1 = f.settle("2026-11-30");
        assertEquals(300L, d1.amount());
        f.cost("1.1", 50L, "2026-11-20", "Labour");
        PlatformException x = assertThrows(PlatformException.class, () -> f.e.engine.transition("ps", PsW3.SETTLEMENT, d1.number(), "post", Map.of(), f.e.user));
        assertTrue(x.getMessage().contains("save it again"), x.getMessage());
    }

    @Test void aGlReceiverNeedsTheSwitchTheEventAndMappedAccountsThenPostsAndReverses() {
        Fix f = new Fix();
        f.cfg(PsW3.CFG_SETTLEMENT, true);
        f.cost("1.1", 700_000L, "2026-11-10", "Labour");
        f.rule("RG", null, "GL", "OPEX", 10_000L);
        PlatformException off = assertThrows(PlatformException.class, () -> f.settle("2026-11-30"));
        assertTrue((off.getMessage() + off.errors()).contains(PsW3.CFG_SETTLE_GL), "a G/L receiver is refused while its switch is off: " + off.getMessage() + off.errors());
        f.cfg(PsW3.CFG_SETTLE_GL, true);
        Doc d = f.settle("2026-11-30");
        long net = f.e.ledgerNet.getAsLong();
        PlatformException unmapped = assertThrows(PlatformException.class, () -> f.e.engine.transition("ps", PsW3.SETTLEMENT, d.number(), "post", Map.of(), f.e.user));
        assertTrue((unmapped.getMessage() + unmapped.errors()).contains("account determination"), unmapped.getMessage() + unmapped.errors());
        assertEquals(net, f.e.ledgerNet.getAsLong());
        assertEquals(700_000L, f.cc("CC-PRJ"), "a refused posting leaves Controlling alone too (one transaction)");
        f.e.mapW3Accounts();
        f.e.fiEnv.determination.createRule(new com.alphaxine.alphavyne.fi.internal.service.DeterminationService.RuleRequest("PS_SETTLEMENT_GL", "SETTLEMENT_RECEIVER", "*", "OPEX", "*", "*", "*", "550400", "test"), "test");
        Doc posted = f.e.engine.transition("ps", PsW3.SETTLEMENT, d.number(), "post", Map.of(), f.e.user);
        assertEquals(700_000L, f.e.ledgerBalance.applyAsLong("550400"), "the debit side is on the OPEX account (the clearing account is the credit)");
        assertTrue(Data.lines(posted.data()).get(0).get("ledgerDocument") != null);
        assertEquals(net, f.e.ledgerNet.getAsLong(), "the ledger stays balanced");
        f.e.engine.transition("ps", PsW3.SETTLEMENT, d.number(), "reverse", m("reason", "test"), f.e.user);
        assertEquals(0L, f.e.ledgerBalance.applyAsLong("550400"), "reversed in the ledger");
    }

    @Test void anAssetReceiverFailsClosedUntilFixedAssetsProvidesThePort() {
        Fix f = new Fix();
        f.cfg(PsW3.CFG_SETTLEMENT, true);
        f.cfg(PsW3.CFG_SETTLE_ASSET, true);
        f.cost("1.1", 1_000L, "2026-11-10", "Labour");
        f.rule("RA", null, "ASSET", "AUC-1", 10_000L);
        PlatformException x = assertThrows(PlatformException.class, () -> f.settle("2026-11-30"));
        assertTrue((x.getMessage() + x.errors()).contains("Fixed Assets"), x.getMessage() + x.errors());
        assertEquals(1_000L, f.cc("CC-PRJ"));
        // a real port makes it work and is called once with the project and WBS dimensions
        List<com.alphaxine.alphavyne.co.api.AssetCapitalisation.Request> seen = new java.util.ArrayList<>();
        f.e.caps.add(new com.alphaxine.alphavyne.co.api.AssetCapitalisation() {
            public boolean available() { return true; }
            public Result capitalise(Request r) { seen.add(r); return new Result("AUC-DOC-1", r.asset()); }
            public void reverse(String c, String m, String t, String id, java.time.LocalDate d, String reason, String by) { seen.add(null); }
        });
        Doc d = f.settle("2026-11-30");
        d = f.e.engine.transition("ps", PsW3.SETTLEMENT, d.number(), "post", Map.of(), f.e.user);
        assertEquals(1, seen.size());
        assertEquals(1_000L, seen.get(0).amount());
        assertEquals("AUC-1", seen.get(0).asset());
        assertEquals(f.prj.number(), seen.get(0).ledger().project());
        f.e.engine.transition("ps", PsW3.SETTLEMENT, d.number(), "reverse", m("reason", "x"), f.e.user);
        assertEquals(2, seen.size());
    }

    @Test void aSegmentReceiverCreatesAProfitabilityLineAndReversalRemovesIt() {
        Fix f = new Fix();
        f.cfg(PsW3.CFG_SETTLEMENT, true);
        f.cfg(CoPa.CFG_ENABLED, true);
        f.e.refs.create("co", CoPa.CONCERN, new Change("OC", true, m("name", "Group", "currency", "INR", "basis", "COSTING", "settlementValueField", "PROJ")), f.e.user);
        f.e.refs.create("co", CoPa.CHARACTERISTIC, new Change("PROJECT", true, m("concern", "OC", "name", "Project", "source", "PROJECT")), f.e.user);
        f.e.refs.create("co", CoPa.CHARACTERISTIC, new Change("REGION", true, m("concern", "OC", "name", "Region", "source", "MANUAL", "required", "YES")), f.e.user);
        f.e.refs.create("co", CoPa.VALUE_FIELD, new Change("PROJ", true, m("concern", "OC", "name", "Project cost", "sign", "MINUS", "fact", "SETTLEMENT")), f.e.user);
        f.cost("1.1", 5_000L, "2026-11-10", "Labour");
        Map<String, Object> rule = m("project", f.prj.number(), "receiverType", "SEGMENT", "receiver", "OC", "shareBp", 10_000L, "characteristics", "REGION=SOUTH;PROJECT=" + f.prj.number());
        f.e.refs.create("ps", PsW3.SETTLEMENT_RULE, new Change("RS", true, rule), f.e.user);
        Doc d = f.settle("2026-11-30");
        d = f.e.engine.transition("ps", PsW3.SETTLEMENT, d.number(), "post", Map.of(), f.e.user);
        Map<String, Object> r = f.e.pa.report("OC", "1000", "REGION", null, null, null, null);
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        assertEquals(1, rows.size());
        assertEquals("SOUTH", rows.get(0).get("REGION"));
        assertEquals(-5_000L, rows.get(0).get("margin"), "settled cost reduces the margin of the segment");
        f.e.engine.transition("ps", PsW3.SETTLEMENT, d.number(), "reverse", m("reason", "x"), f.e.user);
        assertEquals(0, ((List<?>) f.e.pa.report("OC", "1000", "REGION", null, null, null, null).get("rows")).size());
    }

    @Test void theCloseCheckBlocksWhileCostIsUnsettledWhenSwitchedOn() {
        Fix f = new Fix();
        f.cfg(PsW3.CFG_SETTLEMENT, true);
        f.cost("1.1", 10L, "2026-11-10", "Labour");
        var checks = new com.alphaxine.alphavyne.ps.internal.service.CloseChecks(f.e.p.records(), f.e.p.config(), f.e.psAvc, f.e.p.clock(), f.e.psSettle);
        assertTrue(checks.run(f.prj).stream().noneMatch(i -> "UNSETTLED_COST".equals(i.get("code"))), "off: not run");
        f.cfg(PsW3.CFG_SETTLE_BEFORE_CLOSE, true);
        assertTrue(checks.run(f.prj).stream().anyMatch(i -> "UNSETTLED_COST".equals(i.get("code")) && "BLOCK".equals(i.get("severity"))));
    }
}
