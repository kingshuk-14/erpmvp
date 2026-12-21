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

/** Wave A1: statistical key figures (CO-014), allocation cycles with several senders, ranges and bases (CO-016), test runs and sequences (CO-022), cost reposting (CO-013). */
class A1AllocationTest {
    static Map<String, Object> m(Object... kv) { return ErpEnv.m(kv); }

    static A1Env env() {
        A1Env e = A1Env.inMemory();
        for (String cc : new String[] {"S1", "S2", "R1", "R2", "R3"}) e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change(cc, true, m("name", cc, "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        return e;
    }

    static void post(A1Env e, String cc, String element, long amount) {
        e.create("co", CoDocTypes.ACTUAL, m("costCentre", cc, "companyCode", "1000", "postingDate", "2026-11-10", "costElement", element, "amount", amount, "currency", "INR"), null);
    }

    static long balance(A1Env e, String cc) {
        for (Object o : (List<?>) ((ErpEnv) e).costing.actuals("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null).get("byCostCentre")) if (cc.equals(((Map<?, ?>) o).get("costCentre"))) return ((Number) ((Map<?, ?>) o).get("amount")).longValue();
        return 0;
    }

    static long total(A1Env e) { return Data.lng(((ErpEnv) e).costing.actuals("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null), "total"); }

    Doc run(A1Env e, Doc cycle) {
        Doc r = e.create("co", CoDocTypes.RUN, m("companyCode", "1000", "cycle", cycle.number(), "period", "2026-11", "postingDate", "2026-11-30"), null);
        return e.act("co", CoDocTypes.RUN, r.number(), "execute", e.user);
    }

    Doc cycle(A1Env e, Map<String, Object> head, List<Map<String, Object>> receivers) { return e.create("co", CoDocTypes.CYCLE, head, receivers); }

    @Test void statisticalKeyValuesDriveAnAllocationAndAnUnpostedValueNeverCounts() {
        A1Env e = env();
        e.refs.create("co", CoA1.STAT_KEY, new Change("HEADCOUNT", true, m("name", "Headcount", "unit", "persons")), e.user);
        post(e, "S1", "RENT", 100_000L);
        Doc c = cycle(e, m("name", "Rent by headcount", "senderCostCentre", "S1", "basis", "STAT_KEY", "statKey", "HEADCOUNT"), List.of(m("receiverCostCentre", "R1"), m("receiverCostCentre", "R2")));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> run(e, c)).getMessage().contains("post the statistical key figure values first"));
        Doc v = e.create("co", CoA1.STAT_VALUES, m("companyCode", "1000", "statKey", "HEADCOUNT", "period", "2026-11"), List.of(m("costCentre", "R1", "value", 30L), m("costCentre", "R2", "value", 10L)));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> run(e, c)).getMessage().contains("nothing was allocated"), "a draft value does not count");
        e.act("co", CoA1.STAT_VALUES, v.number(), "post", e.user);
        Doc dup = e.create("co", CoA1.STAT_VALUES, m("companyCode", "1000", "statKey", "HEADCOUNT", "period", "2026-11"), List.of(m("costCentre", "R1", "value", 5L)));
        assertThrows(PlatformException.Conflict.class, () -> e.act("co", CoA1.STAT_VALUES, dup.number(), "post", e.user));
        Map<String, Object> test = e.allocExt.testRun(c.number(), "1000", "2026-11");
        assertEquals(false, test.get("posted")); assertEquals(0L, Data.lng(test, "net")); assertEquals(100_000L, balance(e, "S1"), "a test run writes nothing");
        run(e, c);
        assertEquals(75_000L, balance(e, "R1")); assertEquals(25_000L, balance(e, "R2")); assertEquals(0L, balance(e, "S1"));
        assertThrows(PlatformException.class, () -> e.create("co", CoA1.STAT_VALUES, m("companyCode", "1000", "statKey", "HEADCOUNT", "period", "2026-13"), List.of(m("costCentre", "R1", "value", 1L))));
        assertThrows(PlatformException.class, () -> e.create("co", CoA1.STAT_VALUES, m("companyCode", "1000", "statKey", "HEADCOUNT", "period", "2026-11"), List.of(m("costCentre", "R1", "value", 1L), m("costCentre", "R1", "value", 2L))));
    }

    @Test void severalSendersAnElementRangeAndPercentAndFixedBases() {
        A1Env e = env();
        post(e, "S1", "SAL", 60_000L); post(e, "S1", "TRAVEL", 10_000L); post(e, "S2", "SAL", 40_000L);
        long before = total(e);
        Doc c = cycle(e, m("name", "Salaries to delivery", "senderCostCentre", "S1", "additionalSenders", "S2", "elementFrom", "SAL", "elementTo", "SAL", "basis", "PERCENT"), List.of(m("receiverCostCentre", "R1", "weight", 7_000L), m("receiverCostCentre", "R2", "weight", 3_000L)));
        run(e, c);
        assertEquals(70_000L, balance(e, "R1")); assertEquals(30_000L, balance(e, "R2")); assertEquals(10_000L, balance(e, "S1"), "TRAVEL is outside the range and stays"); assertEquals(0L, balance(e, "S2"));
        assertEquals(before, total(e), "an allocation only moves cost");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> cycle(e, m("name", "bad", "senderCostCentre", "S1", "basis", "PERCENT"), List.of(m("receiverCostCentre", "R1", "weight", 5_000L)))).getMessage().contains("10000"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> cycle(e, m("name", "bad", "senderCostCentre", "S1", "additionalSenders", "R1"), List.of(m("receiverCostCentre", "R1", "weight", 1L)))).getMessage().contains("both a sender and a receiver"));
        assertThrows(PlatformException.Invalid.class, () -> cycle(e, m("name", "bad", "senderCostCentre", "S1", "elementFrom", "Z", "elementTo", "A"), List.of(m("receiverCostCentre", "R1", "weight", 1L))));
        // fixed amounts: the sender keeps what is not fixed; fixed amounts above the balance are refused whole
        Doc f = cycle(e, m("name", "Fixed", "senderCostCentre", "S1", "basis", "FIXED"), List.of(m("receiverCostCentre", "R3", "fixedAmount", 4_000L)));
        run(e, f);
        assertEquals(4_000L, balance(e, "R3")); assertEquals(6_000L, balance(e, "S1"));
        Doc big = cycle(e, m("name", "Too much", "senderCostCentre", "S1", "basis", "FIXED"), List.of(m("receiverCostCentre", "R3", "fixedAmount", 9_000L)));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> run(e, big)).getMessage().contains("exceed"));
        assertEquals(6_000L, balance(e, "S1"));
        // a second run of the same cycle and period is refused until the first is reversed (as before)
        Doc again = e.create("co", CoDocTypes.RUN, m("companyCode", "1000", "cycle", c.number(), "period", "2026-11", "postingDate", "2026-11-30"), null);
        assertThrows(PlatformException.Conflict.class, () -> e.act("co", CoDocTypes.RUN, again.number(), "execute", e.user));
    }

    @SuppressWarnings("unchecked")
    @Test void aCycleWithNoNewOptionRunsExactlyAsBeforeAndItsTestRunMatches() {
        A1Env e = env();
        post(e, "S1", "RENT", 10_001L);
        Doc c = cycle(e, m("name", "Plain", "senderCostCentre", "S1"), List.of(m("receiverCostCentre", "R1", "weight", 1L), m("receiverCostCentre", "R2", "weight", 1L)));
        Map<String, Object> t = e.allocExt.testRun(c.number(), "1000", "2026-11");
        run(e, c);
        assertEquals(Data.lng(t, "allocated"), 10_001L); assertEquals(5_001L, balance(e, "R1"), "the first receiver rounds half up, the last takes the remainder");
        assertEquals(5_000L, balance(e, "R2"));
        List<?> moves = (List<?>) t.get("moves");
        assertEquals(5_001L, Data.lng((Map<String, Object>) moves.stream().filter(x -> "R1".equals(((Map<?, ?>) x).get("costCentre"))).findFirst().orElseThrow(), "amount"), "the test run predicts the run");
    }

    @Test void theSequenceCheckShowsWhichCyclesRanAndWhichRanOutOfOrder() {
        A1Env e = env();
        post(e, "S1", "RENT", 1_000L); post(e, "S2", "RENT", 1_000L);
        Doc a = cycle(e, m("name", "A", "senderCostCentre", "S1"), List.of(m("receiverCostCentre", "R1", "weight", 1L)));
        Doc b = cycle(e, m("name", "B", "senderCostCentre", "S2"), List.of(m("receiverCostCentre", "R2", "weight", 1L)));
        e.refs.create("co", CoA1.ALLOC_SEQUENCE, new Change("MONTH-END", true, m("name", "Month end", "cycles", a.number() + "," + b.number())), e.user);
        assertEquals(false, e.allocExt.checkSequence("MONTH-END", "1000", "2026-11").get("complete"));
        run(e, a);
        Map<String, Object> half = e.allocExt.checkSequence("month-end", "1000", "2026-11");
        assertEquals("DONE", ((Map<?, ?>) ((List<?>) half.get("steps")).get(0)).get("status")); assertEquals("NOT_RUN", ((Map<?, ?>) ((List<?>) half.get("steps")).get(1)).get("status"));
        run(e, b);
        assertEquals(true, e.allocExt.checkSequence("MONTH-END", "1000", "2026-11").get("complete"));
        assertThrows(PlatformException.NotFound.class, () -> e.allocExt.checkSequence("NOPE", "1000", "2026-11"));
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoA1.ALLOC_SEQUENCE, new Change("EMPTY", true, m("name", "x")), e.user));
    }

    @Test void aRepostingNetsToZeroNeedsAReasonAndAStatisticalOneMovesNothing() {
        A1Env e = env();
        post(e, "S1", "TRAVEL", 8_000L);
        long before = total(e);
        Doc r = e.create("co", CoA1.REPOST, m("companyCode", "1000", "postingDate", "2026-11-20", "fromCostCentre", "S1", "fromCostElement", "TRAVEL", "toCostCentre", "R1", "toCostElement", "TRAVEL", "amount", 3_000L, "currency", "INR", "reason", "booked to the wrong team"), null);
        assertEquals(8_000L, balance(e, "S1"), "a draft moves nothing");
        e.act("co", CoA1.REPOST, r.number(), "post", e.user);
        assertEquals(5_000L, balance(e, "S1")); assertEquals(3_000L, balance(e, "R1")); assertEquals(before, total(e));
        assertEquals(0L, e.repost.net(r.number()));
        e.engine.transition("co", CoA1.REPOST, r.number(), "reverse", m("reason", "wrong again"), e.user);
        assertEquals(8_000L, balance(e, "S1")); assertEquals(0L, balance(e, "R1"));
        assertThrows(PlatformException.class, () -> e.create("co", CoA1.REPOST, m("companyCode", "1000", "postingDate", "2026-11-20", "fromCostCentre", "S1", "fromCostElement", "TRAVEL", "toCostCentre", "R1", "amount", 1L, "currency", "INR", "reason", " "), null));
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoA1.REPOST, m("companyCode", "1000", "postingDate", "2026-11-20", "fromCostCentre", "S1", "fromCostElement", "TRAVEL", "toCostCentre", "S1", "amount", 1L, "currency", "INR", "reason", "same"), null));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoA1.REPOST, m("companyCode", "1000", "postingDate", "2026-11-20", "fromCostCentre", "S1", "fromCostElement", "TRAVEL", "toCostCentre", "R1", "amount", 1L, "currency", "INR", "reason", "x", "statistical", "YES"), null)).getMessage().contains("allow_statistical"));
        e.p.config().values.put(CoA1.CFG_REPOST_STAT, true);
        Doc s = e.create("co", CoA1.REPOST, m("companyCode", "1000", "postingDate", "2026-11-20", "fromCostCentre", "S1", "fromCostElement", "TRAVEL", "toCostCentre", "R1", "amount", 1_000L, "currency", "INR", "reason", "planning view", "statistical", "YES"), null);
        e.act("co", CoA1.REPOST, s.number(), "post", e.user);
        assertEquals(8_000L, balance(e, "S1"), "statistical: recorded only");
        // the checks of the masters apply to both sides, and a locked period refuses the posting
        e.p.config().values.put(CoA1.CFG_PERIOD_LOCK, true);
        e.refs.create("co", CoA1.PERIOD_LOCK, new Change("L1", true, m("companyCode", "1000", "period", "2026-11", "version", "ACTUAL")), e.user);
        Doc r2 = e.create("co", CoA1.REPOST, m("companyCode", "1000", "postingDate", "2026-11-20", "fromCostCentre", "S1", "fromCostElement", "TRAVEL", "toCostCentre", "R1", "amount", 100L, "currency", "INR", "reason", "late"), null);
        assertThrows(PlatformException.Invalid.class, () -> e.act("co", CoA1.REPOST, r2.number(), "post", e.user));
        assertEquals(8_000L, balance(e, "S1"));
    }
}
