package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.config.PpModuleConfig;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;

/**
 * Shop-floor terminal (PP-004, PP-008; wave 9b). Read side of the tablet page: resolves what a keyboard-wedge scanner typed (an order number, or order/operation as printed on the
 * traveller) to the order, its operations with the work-instruction steps and their recorded state, and lists the queue of operations waiting at a work centre. Writing goes through the
 * ordinary production-order actions (op_start, op_stop, record_step, issue, report defect), so every rule, permission and posting stays where it was. Nothing is guessed: an unknown or
 * ambiguous code is refused. Behind pp.terminal.enabled (default off).
 */
@Service
public class TerminalService {
    private final RecordStores stores;
    private final ProductionService production;
    private final ConfigApi config;
    private final Clock clock;

    public TerminalService(RecordStores stores, ProductionService production, ConfigApi config, Clock clock) { this.stores = stores; this.production = production; this.config = config; this.clock = clock; }

    private void enabled() {
        if (!config.bool(PpModuleConfig.Keys.TERMINAL_ENABLED, null)) throw new PlatformException.Invalid("The shop-floor terminal is switched off (configuration " + PpModuleConfig.Keys.TERMINAL_ENABLED + ").");
    }

    /** The text a traveller carries for an operation: order number, slash, operation number. */
    public static String travellerCode(String order, long operation) { return order + "/" + operation; }

    public Map<String, Object> resolve(String code, Predicate<String> plantOk) {
        enabled();
        String c = code == null ? "" : code.trim();
        if (c.isEmpty()) throw new PlatformException.Invalid("Scan or type an order number, or order/operation.");
        String orderNo = c;
        Long op = null;
        int slash = c.lastIndexOf('/');
        if (slash > 0 && slash < c.length() - 1 && c.substring(slash + 1).chars().allMatch(Character::isDigit)) { orderNo = c.substring(0, slash); op = Long.parseLong(c.substring(slash + 1)); }
        final String number = orderNo;
        Doc o = stores.of("pp").find(PpDocTypes.PRODORDER, number).or(() -> stores.of("pp").find(PpDocTypes.PRODORDER, number.toUpperCase(java.util.Locale.ROOT)))
                .orElseThrow(() -> new PlatformException.NotFound("No production order matches the code '" + c + "'."));
        if (!plantOk.test(Data.str(o.data(), "plant"))) throw new PlatformException.Forbidden("You have no access to plant " + Data.str(o.data(), "plant") + ".");
        List<Map<String, Object>> ops = operations(o);
        if (op != null) { final long want = op; if (ops.stream().noneMatch(x -> Data.lng(x, "no") == want)) throw new PlatformException.Invalid("Operation " + want + " is not on production order " + o.number() + "."); }
        List<Object> comps = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(o.data()))
            comps.add(Data.mapOf("component", Data.str(l, "component"), "plannedMilli", Data.lng(l, "qtyMilli"), "issuedMilli", Data.lng(l, "issuedMilli"), "openMilli", Math.max(0, Data.lng(l, "qtyMilli") - Data.lng(l, "issuedMilli")), "backflush", !Boolean.FALSE.equals(l.get("backflush"))));
        return Data.mapOf("kind", op == null ? "ORDER" : "OPERATION", "order", o.number(), "material", Data.str(o.data(), "material"), "plant", Data.str(o.data(), "plant"), "status", o.status(),
                "qtyMilli", Data.lng(o.data(), "qtyMilli"), "receivedMilli", Data.lng(o.data(), "receivedMilli"), "orderType", Data.str(o.data(), "orderType"), "dueDate", Data.str(o.data(), "dueDate"),
                "canWork", List.of("RELEASED", "IN_PROGRESS").contains(o.status()), "selectedOperation", op, "operations", ops, "components", comps);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> operations(Doc o) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!(o.data().get("operations") instanceof List<?> ol)) return out;
        for (Object x : ol) {
            Map<String, Object> op = (Map<String, Object>) x;
            long no = Data.lng(op, "no");
            List<Object> steps = new ArrayList<>();
            int pending = 0;
            for (Map<String, Object> def : production.steps(Data.str(o.data(), "material"), Data.str(o.data(), "plant"), no)) {
                long step = Data.lng(def, "step");
                Map<String, Object> rec = null;
                if (o.data().get("stepLog") instanceof List<?> log) for (Object e : log) if (e instanceof Map<?, ?> em && Data.lng(Data.mapOf("v", em.get("operation")), "v") == no && Data.lng(Data.mapOf("v", em.get("step")), "v") == step) rec = (Map<String, Object>) em;
                boolean ok = rec != null && Boolean.TRUE.equals(rec.get("ok")), required = Boolean.TRUE.equals(def.get("required"));
                if (required && !ok) pending++;
                steps.add(Data.mapOf("step", step, "type", Data.str(def, "type"), "text", Data.str(def, "text"), "required", required, "min", def.get("min"), "max", def.get("max"), "document", Data.str(def, "document"),
                        "recorded", rec != null, "ok", ok, "value", rec == null ? null : rec.get("value")));
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("no", no); row.put("description", Data.str(op, "description")); row.put("workCentre", Data.str(op, "workCentre"));
            row.put("plannedMinutesMilli", Data.lng(op, "plannedMinutesMilli")); row.put("confirmedMinutesMilli", Data.lng(op, "confirmedMinutesMilli"));
            row.put("producedMilli", Data.lng(op, "producedMilli")); row.put("scrapMilli", Data.lng(op, "scrapConfirmedMilli"));
            row.put("running", op.get("clock")); row.put("steps", steps); row.put("stepsPending", pending); row.put("code", travellerCode(o.number(), no));
            out.add(row);
        }
        return out;
    }

    /** Operations waiting or running at the plant (optionally one work centre): running first, then by scheduled start and due date. */
    public List<Map<String, Object>> queue(String plant, String workCentre) {
        enabled();
        LocalDate today = LocalDate.now(clock);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc o : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PRODORDER).data("plant", plant).limit(100000))) {
            if (!List.of("RELEASED", "IN_PROGRESS").contains(o.status())) continue;
            for (Map<String, Object> op : operations(o)) {
                if (workCentre != null && !workCentre.isBlank() && !workCentre.equals(op.get("workCentre"))) continue;
                boolean running = op.get("running") != null;
                if (!running && Data.lng(op, "confirmedMinutesMilli") >= Data.lng(op, "plannedMinutesMilli") && Data.lng(op, "confirmedMinutesMilli") > 0) continue;
                String due = Data.str(o.data(), "dueDate");
                Map<String, Object> src = null;
                if (o.data().get("operations") instanceof List<?> ol) for (Object x : ol) if (x instanceof Map<?, ?> m && Data.lng(Data.mapOf("v", m.get("no")), "v") == Data.lng(op, "no")) { @SuppressWarnings("unchecked") Map<String, Object> mm = (Map<String, Object>) m; src = mm; }
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("order", o.number()); r.put("material", Data.str(o.data(), "material")); r.put("qtyMilli", Data.lng(o.data(), "qtyMilli")); r.put("operation", op.get("no")); r.put("description", op.get("description")); r.put("workCentre", op.get("workCentre"));
                r.put("plannedMinutesMilli", op.get("plannedMinutesMilli")); r.put("confirmedMinutesMilli", op.get("confirmedMinutesMilli")); r.put("running", op.get("running")); r.put("stepsPending", op.get("stepsPending"));
                r.put("schedStart", src == null ? null : Data.str(src, "schedStart")); r.put("dueDate", due); r.put("late", due != null && LocalDate.parse(due).isBefore(today)); r.put("rework", "REWORK".equals(Data.str(o.data(), "orderType"))); r.put("code", op.get("code"));
                rows.add(r);
            }
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> r.get("running") == null ? 1 : 0)
                .thenComparing(r -> r.get("schedStart") == null ? "9999-99-99" : String.valueOf(r.get("schedStart")))
                .thenComparing(r -> r.get("dueDate") == null ? "9999-99-99" : String.valueOf(r.get("dueDate")))
                .thenComparing(r -> String.valueOf(r.get("order"))).thenComparingLong(r -> Data.lng(r, "operation")));
        return rows.size() > 300 ? new ArrayList<>(rows.subList(0, 300)) : rows;
    }
}
