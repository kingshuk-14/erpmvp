package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.service.OrderCostSheet;
import com.alphaxine.alphavyne.pp.internal.service.ReplanService;
import com.alphaxine.alphavyne.pp.internal.service.ReworkService.Defect;
import com.alphaxine.alphavyne.pp.internal.service.TerminalService;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave 9b (PP module): firming and collective conversion, MRP exception messages, levelling suggestions, shop-floor clock and terminal, reversals, backflush, order close, cost sheet, re-planning, OEE trend. Every new behaviour is off by default. */
class PpWave9bTest {
    private static final String RESERVE = "pp.reservation.auto";

    private static Doc order(PpScenarioTest.Fix f, long qty, String due) {
        Map<String, Object> h = ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", qty, "docDate", "2026-11-19", "currency", "INR");
        if (due != null) h.put("dueDate", due);
        return f.e.create("pp", PpDocTypes.PRODORDER, h, null);
    }

    private static Doc salesOrder(PpScenarioTest.Fix f, long qty, String requested) {
        Doc so = f.e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", f.e.partner("CUSTOMER"), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "requestedDate", requested),
                List.of(ErpEnv.m("material", f.fg, "qty", qty, "uom", "EA", "unitPrice", 10_000L)));
        return f.e.act("sd", SdDocTypes.ORDER, so.number(), "confirm", f.e.user);
    }

    private static void flags(PpScenarioTest.Fix f, boolean on, String... keys) { for (String k : keys) f.e.p.config().values.put(k, on); }

    private static final String[] ALL_FLAGS = {"pp.terminal.enabled", "pp.reversal.enabled", "pp.backflush.enabled", "pp.order.close_enabled", "pp.mrp.exceptions_enabled", "pp.mrp.firming_enabled", "pp.rework.replan_mrp"};

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Map<String, Object> m, String key) { return (List<Map<String, Object>>) m.get(key); }

    @Test void everyNewActionIsRefusedWhileItsFlagIsOffAndTheLedgerStaysUntouched() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        Doc o = order(f, 10, null);
        f.act(o, "release"); f.act(o, "issue"); f.act(o, "confirm", "operation", 10L, "minutes", 10L);
        String head = f.e.ledgerHead.get();
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "reverse_confirm", "operation", 10L, "reason", "typo"), "reverse");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "reverse_issue", "reason", "typo"), "reverse_issue");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "op_start", "operation", 10L), "op_start");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "op_stop", "operation", 10L), "op_stop");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "op_clear_clock", "operation", 10L), "clear");
        TerminalService t = new TerminalService(f.e.p.records(), f.e.production, f.e.p.config(), f.e.p.clock());
        assertThrows(PlatformException.Invalid.class, () -> t.resolve(o.number(), p -> true), "resolve");
        assertThrows(PlatformException.Invalid.class, () -> t.queue("1010", null), "queue");
        f.e.refs.create("pp", PpDocTypes.MRP_PARAM, new ReferenceService.Change(f.fg, true, Map.of("name", "Pump (test)", "safetyStock", 100L)), f.e.user);
        Doc pl = f.e.engine.get("pp", PpDocTypes.PLANORDER, (String) rows(f.e.mrp.run("1010", "1000", "0001", f.e.user).data(), "planned").get(0).get("plannedOrder"), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("pp", PpDocTypes.PLANORDER, pl.number(), "firm", Map.of(), f.e.user), "firm");
        assertNull(f.e.mrp.run("1010", "1000", "0001", f.e.user).data().get("exceptions"), "no exception list unless the flag is on");
        f.act(o, "receive", "qty", 10L); f.act(o, "complete"); f.act(o, "settle");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "close"), "close");
        assertFalse(head.equals(f.e.ledgerHead.get()), "only the ordinary receipt and settlement posted afterwards");
    }

    @Test void firmingKeepsAPlannedOrderAcrossRunsAndCollectiveConversionTurnsFirmedOrdersIntoProductionOrders() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        flags(f, true, "pp.mrp.firming_enabled");
        salesOrder(f, 10, "2026-12-15");
        Doc run1 = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        String pl = (String) rows(run1.data(), "planned").get(0).get("plannedOrder");
        assertEquals("FIRMED", f.e.engine.transition("pp", PpDocTypes.PLANORDER, pl, "firm", Map.of(), f.e.user).status());
        Doc run2 = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        assertEquals("FIRMED", f.e.engine.get("pp", PpDocTypes.PLANORDER, pl, f.e.user).status(), "a later run does not cancel a firmed order");
        assertTrue(rows(run2.data(), "planned").isEmpty(), "the firmed order is supply: nothing new is proposed for the same demand");
        // an open proposal that is not firmed is replaced by the next run
        salesOrder(f, 4, "2026-12-16");
        Doc run3 = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        String extra = (String) rows(run3.data(), "planned").get(0).get("plannedOrder");
        f.e.engine.transition("pp", PpDocTypes.PLANORDER, extra, "firm", Map.of(), f.e.user);
        f.e.engine.transition("pp", PpDocTypes.PLANORDER, extra, "unfirm", Map.of(), f.e.user);
        assertEquals("OPEN", f.e.engine.get("pp", PpDocTypes.PLANORDER, extra, f.e.user).status());
        f.e.mrp.run("1010", "1000", "0001", f.e.user);
        assertEquals("CANCELLED", f.e.engine.get("pp", PpDocTypes.PLANORDER, extra, f.e.user).status(), "unfirmed: the next run replaces it");
        assertThrows(PlatformException.Invalid.class, () -> f.e.mrp.convertAll("9999", true, f.e.user), "nothing to convert in another plant");
        List<Doc> made = f.e.mrp.convertAll("1010", true, f.e.user);
        assertEquals(1, made.size());
        assertEquals("CONVERTED", f.e.engine.get("pp", PpDocTypes.PLANORDER, pl, f.e.user).status());
        assertEquals("CREATED", made.get(0).status());
        assertEquals(10_000L, Data.lng(made.get(0).data(), "qtyMilli"));
    }

    @Test void mrpExceptionMessagesSayRescheduleInOutOrCancelAndNeverChangeAnOrder() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        flags(f, true, "pp.mrp.exceptions_enabled");
        salesOrder(f, 10, "2026-12-15");
        Doc a = order(f, 5, "2026-12-01"), c = order(f, 3, "2026-12-15"), b = order(f, 10, "2026-12-30"), d = order(f, 4, "2026-12-31");
        Doc run = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        assertTrue(rows(run.data(), "planned").isEmpty(), "22 are already on order for a need of 10");
        List<Map<String, Object>> ex = rows(run.data(), "exceptions");
        Map<String, String> typeOf = new java.util.HashMap<>();
        for (Map<String, Object> x : ex) typeOf.put((String) x.get("supplyNumber"), (String) x.get("type"));
        assertEquals("RESCHEDULE_OUT", typeOf.get(a.number()), "arrives 14 days before it is needed");
        assertFalse(typeOf.containsKey(c.number()), "on the day");
        assertEquals("RESCHEDULE_IN", typeOf.get(b.number()), "arrives 15 days late");
        assertEquals("CANCEL", typeOf.get(d.number()), "covered by earlier supply and untouched");
        assertEquals("2026-12-15", ex.stream().filter(x -> b.number().equals(x.get("supplyNumber"))).findFirst().orElseThrow().get("proposedDate"));
        assertEquals("CREATED", f.get(d).status(), "a message never cancels an order");
        f.act(d, "release"); f.act(d, "issue");
        List<Map<String, Object>> ex2 = rows(f.e.mrp.run("1010", "1000", "0001", f.e.user).data(), "exceptions");
        assertTrue(ex2.stream().noneMatch(x -> d.number().equals(x.get("supplyNumber")) && "CANCEL".equals(x.get("type"))), "an order with goods booked is never recommended for cancellation");
        f.e.p.config().values.put("pp.mrp.exception_tolerance_days", 20L);
        List<Map<String, Object>> ex3 = rows(f.e.mrp.run("1010", "1000", "0001", f.e.user).data(), "exceptions");
        assertTrue(ex3.stream().noneMatch(x -> x.get("type").toString().startsWith("RESCHEDULE")), "within the tolerance no reschedule message");
    }

    @Test void levellingSuggestsMovingTheLeastUrgentOrderAndMovesNothing() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        Doc early = order(f, 10, "2026-11-23"), mid = order(f, 10, "2026-11-30"), late = order(f, 10, "2026-12-15");
        for (Doc o : List.of(early, mid, late)) { f.act(o, "release"); f.e.scheduling.scheduleOrder(o.number(), java.time.LocalDate.parse("2026-11-24"), "t"); }
        assertTrue(rows(f.e.scheduling.levelling("1010", java.time.LocalDate.parse("2026-11-24"), 5), "suggestions").isEmpty(), "8 hours a day carry 150 minutes");
        f.e.p.config().values.put("pp.sched.default_hours_per_day", 1L);   // the work centre is cut to one hour a day: 90 minutes too many on the day
        Map<String, Object> res = f.e.scheduling.levelling("1010", java.time.LocalDate.parse("2026-11-24"), 5);
        List<Map<String, Object>> sg = rows(res, "suggestions");
        assertFalse(sg.isEmpty());
        assertEquals(late.number(), sg.get(0).get("order"), "the order due last gives way first");
        assertEquals(90_000L, sg.stream().mapToLong(x -> Data.lng(x, "minutesMilli")).sum(), "exactly the overload is moved");
        assertTrue(rows(res, "unresolved").isEmpty());
        assertTrue(sg.stream().allMatch(x -> x.get("toDate").toString().compareTo("2026-11-24") > 0));
        assertEquals(Data.str(f.get(late).data(), "scheduledStart"), "2026-11-24", "suggestions only: the schedule is unchanged");
        // an order in progress is never proposed
        f.act(late, "confirm", "operation", 10L, "minutes", 1L);
        assertTrue(rows(f.e.scheduling.levelling("1010", java.time.LocalDate.parse("2026-11-24"), 5), "suggestions").stream().noneMatch(x -> late.number().equals(x.get("order"))));
    }

    @Test void theTerminalClockMeasuresTheMinutesAndTheScanResolvesOrderAndOperation() {
        TestEnv.MutableClock clock = new TestEnv.MutableClock(Instant.parse("2026-11-19T10:00:00Z"));
        PpScenarioTest.Fix f = new PpScenarioTest.Fix(ErpEnv.inMemory(clock));
        flags(f, true, "pp.terminal.enabled");
        TerminalService t = new TerminalService(f.e.p.records(), f.e.production, f.e.p.config(), clock);
        Doc o = order(f, 10, "2026-11-25");
        f.act(o, "release"); f.act(o, "issue");
        Map<String, Object> r = t.resolve(" " + o.number() + "/10 ", p -> true);
        assertEquals("OPERATION", r.get("kind"));
        assertEquals(10L, r.get("selectedOperation"));
        assertEquals(Boolean.TRUE, r.get("canWork"));
        assertEquals("ORDER", t.resolve(o.number(), p -> true).get("kind"));
        assertEquals(2, ((List<?>) r.get("components")).size());
        assertThrows(PlatformException.NotFound.class, () -> t.resolve("PRD-NOPE", p -> true), "an unknown code is refused, not guessed");
        assertThrows(PlatformException.Invalid.class, () -> t.resolve(o.number() + "/99", p -> true), "an operation that is not on the routing");
        assertThrows(PlatformException.Invalid.class, () -> t.resolve("  ", p -> true));
        assertThrows(PlatformException.Forbidden.class, () -> t.resolve(o.number(), p -> false), "plant scope");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "op_stop", "operation", 10L), "not running");
        f.act(o, "op_start", "operation", 10L);
        assertThrows(PlatformException.Conflict.class, () -> f.act(o, "op_start", "operation", 10L), "already running");
        assertEquals(1, t.queue("1010", "WC1").size());
        assertTrue(t.queue("1010", "WC1").get(0).get("running") != null);
        assertTrue(t.queue("1010", "OTHER").isEmpty());
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "op_stop", "operation", 10L), "no time has passed");
        clock.advance(Duration.ofSeconds(750));   // 12.5 minutes
        Doc done = f.act(o, "op_stop", "operation", 10L, "qty", 5L, "scrap", 1L, "scrapReason", "Burr");
        Map<String, Object> op = Data.lines(Map.of("lines", done.data().get("operations"))).get(0);
        assertEquals(12_500L, Data.lng(op, "confirmedMinutesMilli"), "12.5 minutes measured");
        assertEquals(12_500L, Data.lng(op, "activityValue"), "at 10.00 a minute");
        assertEquals(-12_500L, f.e.ledgerBalance.applyAsLong("510400"));
        assertNull(op.get("clock"));
        assertEquals(Instant.parse("2026-11-19T10:00:00Z").toString(), ((Map<?, ?>) ((List<?>) op.get("log")).get(0)).get("clockFrom"));
        f.act(o, "op_start", "operation", 10L);
        assertEquals(Boolean.FALSE, Boolean.valueOf(Data.lines(Map.of("lines", f.act(o, "op_clear_clock", "operation", 10L).data().get("operations"))).get(0).get("clock") != null), "a running clock can be cleared without confirming");
        f.act(o, "op_start", "operation", 10L);
        clock.advance(Duration.ofMinutes(3));
        Doc typed = f.act(o, "op_stop", "operation", 10L, "minutes", 2L);
        assertEquals(14_500L, Data.lng(Data.lines(Map.of("lines", typed.data().get("operations"))).get(0), "confirmedMinutesMilli"), "the operator can correct the measured minutes");
        assertEquals(o.number() + "/10", TerminalService.travellerCode(o.number(), 10));
    }

    @Test void confirmationAndIssueCanBeReversedThroughFiAndControlling() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        flags(f, true, "pp.reversal.enabled");
        Doc o = order(f, 10, null);
        f.act(o, "release"); f.act(o, "issue");
        long stockA = f.e.stock.available(f.a, "1010");
        f.act(o, "confirm", "operation", 10L, "minutes", 48L, "qty", 10L, "scrap", 2L);
        assertEquals(73_000L, f.e.ledgerBalance.applyAsLong("140300"));
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "reverse_confirm", "operation", 10L), "a reason is required");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "reverse_confirm", "operation", 99L, "reason", "x"));
        Doc rev = f.act(o, "reverse_confirm", "operation", 10L, "reason", "Wrong operator booked 48 minutes");
        Map<String, Object> op = Data.lines(Map.of("lines", rev.data().get("operations"))).get(0);
        assertEquals(0L, Data.lng(op, "confirmedMinutesMilli"));
        assertEquals(0L, Data.lng(op, "activityValue"));
        assertEquals(0L, Data.lng(op, "producedMilli"));
        assertEquals(0L, Data.lng(op, "scrapConfirmedMilli"));
        assertEquals(0L, Data.lng(rev.data(), "activityValue"));
        assertEquals(25_000L, f.e.ledgerBalance.applyAsLong("140300"), "activity came out of work in progress again");
        assertEquals(0L, f.e.ledgerBalance.applyAsLong("510400"));
        assertEquals(0L, ((Number) f.e.costing.actuals("1000", null, null, "CC-ASM").get("total")).longValue(), "Controlling sees the opposite actual");
        assertEquals(Boolean.TRUE, ((Map<?, ?>) ((List<?>) op.get("log")).get(0)).get("reversed"));
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "reverse_confirm", "operation", 10L, "reason", "again"), "nothing left to reverse");
        assertThrows(PlatformException.Conflict.class, () -> f.act(o, "reverse_confirm", "operation", 10L, "entry", 1L, "reason", "again"), "already reversed");
        f.act(o, "confirm", "operation", 10L, "minutes", 50L);
        assertEquals(75_000L, f.e.ledgerBalance.applyAsLong("140300"), "a corrected confirmation is booked afresh");
        // component issue
        f.act(o, "reverse_issue", "reason", "Wrong lot pulled");
        assertEquals(50_000L, f.e.ledgerBalance.applyAsLong("140300"), "only the activity is left in work in progress");
        assertEquals(stockA + 20_000L, f.e.stock.available(f.a, "1010"), "the housings are back in stock");
        assertEquals(0L, Data.lng(Data.lines(f.get(o).data()).get(0), "issuedMilli"));
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "reverse_issue", "reason", "again"), "nothing left to reverse");
        f.act(o, "issue");
        f.act(o, "receive", "qty", 4L);
        assertThrows(PlatformException.Conflict.class, () -> f.act(o, "reverse_issue", "reason", "too late"), "goods were received");
        assertEquals(0L, f.e.ledgerNet.getAsLong(), "the ledger stays balanced");
    }

    @Test void flagsOnButUnusedLeaveTheLedgerIdenticalToTheOldBehaviour() {
        List<String> off = standardFlow(false), on = standardFlow(true);
        assertEquals(off, on, "same postings, same numbers, same hash chain with every wave 9b flag on but none of the new actions used");
        assertTrue(off.size() >= 5);
    }

    private List<String> standardFlow(boolean flagsOn) {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        if (flagsOn) flags(f, true, ALL_FLAGS);
        Doc o = order(f, 10, null);
        f.act(o, "release"); f.act(o, "issue"); f.act(o, "issue", "component", f.b, "qty", 2L);
        f.act(o, "confirm", "operation", 10L, "minutes", 48L);
        f.act(o, "receive", "qty", 4L); f.act(o, "receive", "qty", 6L); f.act(o, "complete"); f.act(o, "settle");
        return f.e.ledgerChain.get();
    }

    @Test void backflushIssuesTheComponentsProRataAtReceiptAndFailsClosedOnShortage() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        flags(f, true, "pp.backflush.enabled");
        Doc o = order(f, 10, null);
        f.act(o, "release");
        f.act(o, "confirm", "operation", 10L, "minutes", 48L);
        f.act(o, "receive", "qty", 4L);
        Doc after = f.get(o);
        assertEquals(8_000L, Data.lng(Data.lines(after.data()).get(0), "issuedMilli"), "40% of 20 housings");
        assertEquals(4_000L, Data.lng(Data.lines(after.data()).get(1), "issuedMilli"));
        assertEquals(1, ((List<?>) after.data().get("issues")).size());
        assertEquals(Boolean.TRUE, ((Map<?, ?>) ((List<?>) after.data().get("issues")).get(0)).get("backflush"));
        f.act(o, "receive", "qty", 6L);
        assertEquals(20_000L, Data.lng(Data.lines(f.get(o).data()).get(0), "issuedMilli"));
        assertEquals(80_000L, f.e.stock.available(f.a, "1010"));
        f.act(o, "complete"); f.act(o, "settle");
        assertEquals(0L, f.e.ledgerBalance.applyAsLong("140300"), "work in progress is cleared");
        assertEquals(0L, f.e.ledgerNet.getAsLong());
        // short stock: the whole receipt is refused and nothing posts
        Doc big = f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 100L, "docDate", "2026-11-19", "currency", "INR"), null);
        f.act(big, "release");
        String head = f.e.ledgerHead.get();
        assertThrows(PlatformException.Invalid.class, () -> f.act(big, "receive", "qty", 100L), "200 housings are needed, 80 are in stock");
        assertEquals(head, f.e.ledgerHead.get());
        assertEquals(0L, Data.lng(f.get(big).data(), "receivedMilli"));
        // a component marked as not backflushed is left to the operator and the cost sheet says so
        Doc own = f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 1L, "docDate", "2026-11-19", "currency", "INR"),
                List.of(ErpEnv.m("component", f.a, "qty", 2L, "uom", "EA"), ErpEnv.m("component", f.b, "qty", 1L, "uom", "EA", "backflush", false)));
        f.act(own, "release"); f.act(own, "receive", "qty", 1L);
        assertEquals(2_000L, Data.lng(Data.lines(f.get(own).data()).get(0), "issuedMilli"));
        assertEquals(0L, Data.lng(Data.lines(f.get(own).data()).get(1), "issuedMilli"));
        assertTrue(((List<?>) OrderCostSheet.of(f.get(own)).get("findings")).stream().anyMatch(x -> x.toString().contains(f.b)), "the cost sheet flags the component nobody issued");
    }

    @Test void aSettledOrderCanBeClosedOnlyWhenTheFlagIsOn() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        Doc o = order(f, 10, null);
        f.act(o, "release"); f.act(o, "issue"); f.act(o, "confirm", "operation", 10L, "minutes", 48L); f.act(o, "receive", "qty", 10L); f.act(o, "complete");
        assertThrows(PlatformException.Conflict.class, () -> f.act(o, "close"), "settle first");
        f.act(o, "settle");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "close"), "flag off");
        flags(f, true, "pp.order.close_enabled");
        Doc closed = f.act(o, "close");
        assertEquals("CLOSED", closed.status());
        assertEquals("1010", Data.str(closed.data(), "plant"));
        assertTrue(Data.str(closed.data(), "closedBy") != null);
        assertThrows(PlatformException.Conflict.class, () -> f.act(o, "issue"));
        assertThrows(PlatformException.Conflict.class, () -> f.act(o, "cancel"));
    }

    @Test void theCostSheetShowsPlannedAgainstActualAndTheScrapEstimate() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        Doc o = order(f, 10, null);
        f.act(o, "release"); f.act(o, "issue"); f.act(o, "issue", "component", f.b, "qty", 2L);
        f.act(o, "confirm", "operation", 10L, "minutes", 48L, "qty", 10L);
        f.e.rework.report(o.number(), new Defect(10, 2_000, "Cracked", "SCRAP", null), f.e.user);
        f.act(o, "receive", "qty", 8L);
        Map<String, Object> cs = OrderCostSheet.of(f.get(o));
        assertEquals(26_000L, Data.lng(cs, "materialValue"));
        assertEquals(48_000L, Data.lng(cs, "activityValue"));
        assertEquals(74_000L, Data.lng(cs, "costToDate"));
        assertEquals(2_000L, Data.lng(cs, "scrapMilli"));
        assertEquals(74_000L * 2 / 10, Data.lng(cs, "scrapCostEstimate"), "74.00 spread over the 10 produced: 2 scrapped carry 20%");
        assertEquals("ESTIMATE_PRO_RATA_OF_COST_TO_DATE", cs.get("scrapCostBasis"));
        Map<String, Object> seal = rows(cs, "components").get(1);
        assertEquals(2_000L, Data.lng(seal, "varianceMilli"), "two seals over the plan");
        assertTrue(((List<?>) cs.get("findings")).stream().anyMatch(x -> x.toString().contains("over-consumption")));
        assertEquals(0L, Data.lng(rows(cs, "operations").get(0), "reversedConfirmations"));
    }

    @Test void aDefectReRunsPlanningOnlyWhenTheFlagIsOnAndTheUserMayPlan() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        ReplanService rp = new ReplanService(f.e.mrp, f.e.p.records(), f.e.p.config());
        Doc o = order(f, 10, null);
        f.act(o, "release");
        assertEquals(Map.of("replanned", false), rp.afterDefect(o.number(), f.e.user), "off: nothing happens");
        flags(f, true, "pp.rework.replan_mrp");
        f.e.rework.report(o.number(), new Defect(10, 2_000, "Cracked", "SCRAP", null), f.e.user);
        Map<String, Object> res = rp.afterDefect(o.number(), f.e.user);
        assertEquals(Boolean.TRUE, res.get("replanned"));
        assertTrue(String.valueOf(res.get("run")).startsWith("MR"));
        com.alphaxine.alphavyne.platform.security.Principal nobody = new com.alphaxine.alphavyne.platform.security.Principal("u2", "viewer", "Viewer", java.util.Set.of(PpDocTypes.P_PRD_DEFECT), Map.of());
        Map<String, Object> denied = rp.afterDefect(o.number(), nobody);
        assertEquals(Boolean.FALSE, denied.get("replanned"));
        assertTrue(String.valueOf(denied.get("note")).contains("pp.mrp.run"));
    }

    @Test void oeeTrendGivesOneBucketPerPeriodAndRefusesTooManyBuckets() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        Doc o = order(f, 10, null);
        f.act(o, "release"); f.act(o, "issue");
        f.act(o, "confirm", "operation", 10L, "minutes", 40L, "qty", 10L);
        Map<String, Object> tr = f.e.oee.trend("1010", java.time.LocalDate.parse("2026-11-09"), java.time.LocalDate.parse("2026-11-22"), 7);
        List<Map<String, Object>> b = rows(tr, "buckets");
        assertEquals(2, b.size());
        assertEquals("2026-11-09", b.get(0).get("from")); assertEquals("2026-11-15", b.get(0).get("to")); assertEquals("2026-11-16", b.get(1).get("from"));
        assertEquals(0L, Data.lng(rows(b.get(0), "workCentres").get(0), "confirmedMilli"), "nothing confirmed that week");
        assertEquals(40_000L, Data.lng(rows(b.get(1), "workCentres").get(0), "confirmedMilli"), "the confirmation of the 19th");
        assertTrue(Data.lng(rows(b.get(1), "workCentres").get(0), "oeeBp") > 0);
        assertThrows(PlatformException.Invalid.class, () -> f.e.oee.trend("1010", java.time.LocalDate.parse("2020-01-01"), java.time.LocalDate.parse("2026-11-22"), 7));
        assertThrows(PlatformException.Invalid.class, () -> f.e.oee.trend("1010", java.time.LocalDate.parse("2026-11-22"), java.time.LocalDate.parse("2026-11-09"), 7));
    }
}
