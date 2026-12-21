package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The first-manufacturing-customer chain of wave 9b, written once and run in memory ({@link PpChainScenarioTest}) and on real PostgreSQL ({@code harness.PostgresPpTest}):
 * customer sales order, MRP, (firm and) convert, schedule, release, issue components, confirm, receive, complete, settle (and close), then the ledger and Controlling checks.
 * All master and demand data are FICTIONAL demo data ("Pump (fictional demo)"); nothing here stands for a real customer, price or rate.
 */
public final class PpChainFlow {
    private PpChainFlow() {}

    /** Runs a piece of work as one database transaction on PostgreSQL; in memory it just runs. */
    public interface Tx { <T> T run(Supplier<T> s); }

    public static final Tx PLAIN = new Tx() { @Override public <T> T run(Supplier<T> s) { return s.get(); } };

    public record Result(Map<String, Long> delta, long ledgerNet, String planned, String order, Doc finalOrder, Map<String, Object> run, Map<String, Long> stock, List<String> trail, Map<String, String> ids) {}

    static final String[] ACCOUNTS = {"140100", "140200", "140300", "510400", "510900"};

    private static void on(ErpEnv e, boolean v) { for (String k : new String[] {"pp.terminal.enabled", "pp.reversal.enabled", "pp.backflush.enabled", "pp.order.close_enabled", "pp.mrp.exceptions_enabled", "pp.mrp.firming_enabled"}) e.p.config().values.put(k, v); }

    /** @param wave9b true: firm, collective convert, terminal clock, backflush of the seals, close, exception list. false: the pre-wave-9b way (convert, typed minutes, manual issues). */
    public static Result run(ErpEnv e, Tx tx, TestEnv.MutableClock clock, boolean wave9b) {
        var u = e.user;
        List<String> trail = new ArrayList<>();
        tx.run(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), u));
        tx.run(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished")), u));
        tx.run(() -> e.refs.create("plm", PlmDocTypes.WORK_CENTRE, new ReferenceService.Change("WC1", true, Map.of("name", "Assembly (fictional demo)", "plant", "1010", "costCentre", "CC-ASM")), u));
        tx.run(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-ASM", true, Map.of("name", "CC-ASM", "activityRatePerHour", 60_000L, "profitCentre", "PC-1")), u));
        String fg = tx.run(() -> e.material("Pump (fictional demo)", "EA")), a = tx.run(() -> e.material("Housing (fictional demo)", "EA")), b = tx.run(() -> e.material("Seal (fictional demo)", "EA"));
        for (String[] m : new String[][] {{a, "1000"}, {b, "500"}}) {
            tx.run(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", m[0], "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null));
            Doc mv = tx.run(() -> e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", m[0], "qty", 100L, "unitPrice", Long.parseLong(m[1])))));
            tx.run(() -> e.act("mm", MmDocTypes.MOVE, mv.number(), "post", u));
        }
        tx.run(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", fg, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG", "priceControl", "STANDARD", "standardPrice", 7_500L), null));
        Doc bom = tx.run(() -> e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 10L, "uom", "EA"), List.of(ErpEnv.m("component", a, "qty", 20L, "uom", "EA"), ErpEnv.m("component", b, "qty", 10L, "uom", "EA"))));
        tx.run(() -> e.act("plm", PlmDocTypes.BOM, bom.number(), "release", u));
        Doc rt = tx.run(() -> e.create("plm", PlmDocTypes.ROUTING, ErpEnv.m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01"), List.of(ErpEnv.m("operation", 10L, "workCentre", "WC1", "description", "Assemble", "setupMinutes", 30L, "runMinutes", 2L))));
        tx.run(() -> e.act("plm", PlmDocTypes.ROUTING, rt.number(), "release", u));
        Doc est = tx.run(() -> e.create("co", CoDocTypes.ESTIMATE, ErpEnv.m("material", fg, "companyCode", "1000", "plant", "1010", "costingDate", "2026-11-19", "currency", "INR"), null));
        tx.run(() -> e.act("co", CoDocTypes.ESTIMATE, est.number(), "calculate", u));
        tx.run(() -> e.act("co", CoDocTypes.ESTIMATE, est.number(), "release", u));
        tx.run(() -> e.refs.create("pp", PpDocTypes.MRP_PARAM, new ReferenceService.Change(fg, true, Map.of("name", "Pump (fictional demo)", "lotSize", 10L, "leadTimeDays", 2L)), u));
        on(e, wave9b);

        Map<String, Long> before = new LinkedHashMap<>();
        for (String acc : ACCOUNTS) before.put(acc, e.ledgerBalance.applyAsLong(acc));

        // order to cash, the demand side: a customer orders ten pumps for 15 December
        Doc so = tx.run(() -> e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", e.partner("CUSTOMER"), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "requestedDate", "2026-12-15"),
                List.of(ErpEnv.m("material", fg, "qty", 10L, "uom", "EA", "unitPrice", 10_000L))));
        tx.run(() -> e.act("sd", SdDocTypes.ORDER, so.number(), "confirm", u));
        trail.add("sales order " + so.number());

        // plan: MRP
        Doc run = tx.run(() -> e.mrp.run("1010", "1000", "0001", u));
        String planned = (String) ((Map<?, ?>) ((List<?>) run.data().get("planned")).get(0)).get("plannedOrder");
        trail.add("MRP " + run.number() + " planned " + planned);

        // convert
        String prd;
        if (wave9b) {
            tx.run(() -> e.engine.transition("pp", PpDocTypes.PLANORDER, planned, "firm", Map.of(), u));
            List<Doc> made = tx.run(() -> e.mrp.convertAll("1010", true, u));
            prd = made.get(0).number();
        } else prd = tx.run(() -> e.mrp.convert(planned, u)).number();
        trail.add("production order " + prd);
        tx.run(() -> e.scheduling.scheduleOrder(prd, java.time.LocalDate.parse("2026-11-23"), "test"));
        java.util.function.BiFunction<String, Object[], Doc> act = (action, kv) -> tx.run(() -> e.engine.transition("pp", PpDocTypes.PRODORDER, prd, action, ErpEnv.m(kv), u));
        act.apply("release", new Object[0]);

        // issue components, confirm
        if (wave9b) {
            act.apply("issue", new Object[] {"component", a});             // housings by hand; the seals are backflushed at receipt
            act.apply("op_start", new Object[] {"operation", 10L});
            clock.advance(Duration.ofMinutes(48));
            act.apply("op_stop", new Object[] {"operation", 10L, "qty", 10L});
        } else {
            act.apply("issue", new Object[0]);
            act.apply("confirm", new Object[] {"operation", 10L, "minutes", 48L, "qty", 10L});
        }
        // receive in two lots, complete, settle
        act.apply("receive", new Object[] {"qty", 4L});
        act.apply("receive", new Object[] {"qty", 6L});
        act.apply("complete", new Object[0]);
        act.apply("settle", new Object[0]);
        if (wave9b) act.apply("close", new Object[0]);
        Doc fin = tx.run(() -> e.engine.get("pp", PpDocTypes.PRODORDER, prd, u));

        Map<String, Long> delta = new LinkedHashMap<>();
        for (String acc : ACCOUNTS) delta.put(acc, e.ledgerBalance.applyAsLong(acc) - before.get(acc));
        Map<String, Long> stock = new LinkedHashMap<>();
        stock.put("housing", e.stock.available(a, "1010")); stock.put("seal", e.stock.available(b, "1010")); stock.put("pump", e.stock.available(fg, "1010"));
        return new Result(delta, e.ledgerNet.getAsLong(), planned, prd, fin, run.data(), stock, trail, Map.of("fg", fg, "a", a, "b", b));
    }

    /** Component lines of a finished order, issued quantity per component number. */
    public static Map<String, Long> issued(Doc o) {
        Map<String, Long> m = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(o.data())) m.put(Data.str(l, "component"), Data.lng(l, "issuedMilli"));
        return m;
    }
}
