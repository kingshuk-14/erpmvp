package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.api.PmW4;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Wave W4 rules of Plant Maintenance: equipment master data, installation history, classification, equipment BOM, task lists, measuring points, notification extensions and response times, order operations and
 * confirmations, availability check, coding, shift factor. Every rule is behind a switch (see {@link PmW4}); with all of them off no rule here changes a document. Nothing here posts to the ledger: labour of
 * a confirmed operation goes through the existing labour booking of the order (Controlling only), exactly as the plain labour confirmation does.
 */
@Service
public class PmW4Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final MaintenanceService maintenance;
    private final Clock clock;
    private final NumberingApi numbering;
    private final AuditLog audit;

    public PmW4Service(RecordStores stores, ConfigApi config, MaintenanceService maintenance, Clock clock, NumberingApi numbering, AuditLog audit) {
        this.stores = stores; this.config = config; this.maintenance = maintenance; this.clock = clock; this.numbering = numbering; this.audit = audit;
    }

    RecordStore store() { return stores.of("pm"); }

    boolean on(String key) { return config.bool(key, null); }

    private void need(String key, String what) { if (!on(key)) throw new PlatformException.Invalid(what + " is switched off (configuration " + key + ")."); }

    private static boolean has(Map<String, Object> m, String k) { Object v = m.get(k); return v != null && !String.valueOf(v).isBlank(); }

    private Doc ref(String kind, String code, String what) {
        Doc r = store().find("ref." + kind, code).orElse(null);
        if (r == null || !"ACTIVE".equals(r.status())) throw new PlatformException.Invalid(what + " " + code + " does not exist or is switched off.");
        return r;
    }

    private Doc catalogCode(String code, String catalog, String what) {
        Doc r = ref(PmW4.CATALOG, code, what);
        if (!catalog.equals(Data.str(r.data(), "catalog"))) throw new PlatformException.Invalid(what + " " + code + " belongs to the catalogue " + Data.str(r.data(), "catalog") + ", not " + catalog + ".");
        return r;
    }

    private LocalDate today() { return LocalDate.now(clock); }

    // ---- equipment ----------------------------------------------------------------------------------------------------------------------------

    private static final List<String> MASTER_FIELDS = List.of("categoryCode", "manufacturer", "modelNumber", "constructionYear", "acquisitionValue", "acquisitionCurrency", "acquisitionDate", "abcIndicator", "plannerGroup", "workCentre", "planningPlant", "warrantyUntil", "warrantyRef", "warrantyTerms");

    /** PM-R01, R05, R07: checks the new equipment fields; refuses them while their switch is off. */
    public Doc equipmentSave(Doc d) {
        Map<String, Object> m = d.data();
        boolean anyMaster = MASTER_FIELDS.stream().anyMatch(k -> has(m, k)), anyClass = has(m, "classCode") || has(m, "characteristics");
        if (!anyMaster && !anyClass) return d;
        List<String> errors = new ArrayList<>();
        if (anyMaster && !on(PmW4.CFG_MASTER)) errors.add("The extended equipment master data is switched off (configuration " + PmW4.CFG_MASTER + ").");
        if (anyClass && !on(PmW4.CFG_CLASSES)) errors.add("Classification of equipment is switched off (configuration " + PmW4.CFG_CLASSES + ").");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (anyMaster) {
            if (has(m, "categoryCode")) {
                Doc c = store().find("ref." + PmW4.CATEGORY, Data.str(m, "categoryCode")).orElse(null);
                if (c == null || !"ACTIVE".equals(c.status())) errors.add("Equipment category " + Data.str(m, "categoryCode") + " does not exist or is switched off.");
                else {
                    if (Data.bool(c.data(), "requiresSerial") && !has(m, "serial")) errors.add("Category " + c.number() + " requires a serial number.");
                    if (Data.bool(c.data(), "requiresWarranty") && !has(m, "warrantyUntil")) errors.add("Category " + c.number() + " requires a warranty or support date.");
                    if (has(c.data(), "equipmentClass") && !has(m, "classCode") && on(PmW4.CFG_CLASSES)) errors.add("Category " + c.number() + " is described by class " + Data.str(c.data(), "equipmentClass") + "; give the class.");
                }
            }
            for (String[] r : new String[][] {{"plannerGroup", PmW4.PLANNER_GROUP, "Planner group"}, {"workCentre", PmW4.WORKCENTRE, "Work centre"}})
                if (has(m, r[0])) { try { ref(r[1], Data.str(m, r[0]), r[2]); } catch (PlatformException.Invalid e) { errors.add(e.getMessage()); } }
            if (has(m, "acquisitionValue") && !has(m, "acquisitionCurrency")) errors.add("An acquisition value needs its currency.");
            if (has(m, "constructionYear") && (Data.lng(m, "constructionYear") < 1800 || Data.lng(m, "constructionYear") > today().getYear() + 1)) errors.add("The year of construction is not plausible.");
            if (has(m, "warrantyUntil") && has(m, "acquisitionDate") && LocalDate.parse(Data.str(m, "warrantyUntil")).isBefore(LocalDate.parse(Data.str(m, "acquisitionDate")))) errors.add("The warranty ends before the acquisition date.");
        }
        if (anyClass) errors.addAll(characteristicProblems(m));
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private static Map<String, String> lines(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text != null) for (String l : text.split("\\R")) { int i = l.indexOf('='); if (i > 0) out.put(l.substring(0, i).trim().toUpperCase(java.util.Locale.ROOT), l.substring(i + 1).trim()); }
        return out;
    }

    private List<String> characteristicProblems(Map<String, Object> m) {
        List<String> errors = new ArrayList<>();
        String cls = Data.str(m, "classCode");
        Map<String, String> values = lines(Data.str(m, "characteristics"));
        if (cls == null) { if (!values.isEmpty()) errors.add("Characteristics need a class."); return errors; }
        Doc c = store().find("ref." + PmW4.EQUIP_CLASS, cls).orElse(null);
        if (c == null || !"ACTIVE".equals(c.status())) { errors.add("Equipment class " + cls + " does not exist or is switched off."); return errors; }
        Map<String, String> defs = new LinkedHashMap<>();
        for (String l : String.valueOf(Data.str(c.data(), "characteristics")).split("\\R")) { int i = l.indexOf(':'); if (i > 0) defs.put(l.substring(0, i).trim().toUpperCase(java.util.Locale.ROOT), l.substring(i + 1).trim()); }
        for (var e : values.entrySet()) {
            String type = defs.get(e.getKey());
            if (type == null) { errors.add("Class " + cls + " has no characteristic " + e.getKey() + "."); continue; }
            if (type.equalsIgnoreCase("NUMBER")) { try { new BigDecimal(e.getValue()); } catch (NumberFormatException x) { errors.add("Characteristic " + e.getKey() + " must be a number."); } }
            else if (type.toUpperCase(java.util.Locale.ROOT).startsWith("LIST(") && type.endsWith(")") && !List.of(type.substring(5, type.length() - 1).split("\\|")).contains(e.getValue())) errors.add("Characteristic " + e.getKey() + " must be one of " + type.substring(5, type.length() - 1) + ".");
        }
        return errors;
    }

    /** PM-R02: install and dismantle with history. */
    public Doc equipmentTransition(Doc d, String action, Map<String, Object> p) {
        if (!"install".equals(action) && !"dismantle".equals(action)) return d;
        need(PmW4.CFG_INSTALL, "Installation history");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        LocalDate day = has(p, "date") ? LocalDate.parse(Data.str(p, "date")) : today();
        if (day.isAfter(today())) throw new PlatformException.Invalid("An installation cannot be dated in the future.");
        List<Object> hist = new ArrayList<>(m.get("installHistory") instanceof List<?> l ? l : List.of());
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("action", action.toUpperCase(java.util.Locale.ROOT)); e.put("date", day.toString());
        if ("install".equals(action)) {
            if (!has(p, "functionalLocation") && !has(p, "parent")) throw new PlatformException.Invalid("Name a functional location or higher-level equipment to install into.");
            if (has(p, "functionalLocation")) m.put("functionalLocation", Data.str(p, "functionalLocation"));
            if (has(p, "parent")) m.put("parent", Data.str(p, "parent"));
            e.put("functionalLocation", Data.str(p, "functionalLocation")); e.put("parent", Data.str(p, "parent")); e.put("note", Data.str(p, "note"));
        } else {
            e.put("fromLocation", Data.str(m, "functionalLocation")); e.put("fromParent", Data.str(m, "parent")); e.put("reason", Data.str(p, "reason"));
            m.remove("functionalLocation"); m.remove("parent");
        }
        hist.add(e);
        m.put("installHistory", hist);
        return maintenance.equipmentBeforeSave(d.withData(m));   // plant match, cycle and existence checks as for every save
    }

    // ---- notification --------------------------------------------------------------------------------------------------------------------------

    private static Instant instant(String s) {
        try { return Instant.parse(s); } catch (RuntimeException e) { /* local date-time */ }
        try { return LocalDateTime.parse(s).toInstant(ZoneOffset.UTC); } catch (RuntimeException e) { throw new PlatformException.Invalid("Date and time look like 2026-12-01T09:30 or 2026-12-01T09:30:00Z."); }
    }

    public Doc notificationSave(Doc d, boolean creating) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        boolean ext = "ACTIVITY".equals(Data.str(m, "type")) || List.of("breakdownStart", "breakdownEnd", "effectOnOperation", "functionalLocation", "requiredStart", "requiredEnd").stream().anyMatch(k -> has(m, k));
        boolean codes = List.of("damageCode", "causeCode", "objectPartCode").stream().anyMatch(k -> has(m, k));
        if (ext) need(PmW4.CFG_NOTIF_EXT, "Notification extensions (activity report, breakdown data)");
        if (codes) need(PmW4.CFG_CATALOGS, "Catalogue codes");
        if (has(m, "plannerGroup")) ref(PmW4.PLANNER_GROUP, Data.str(m, "plannerGroup"), "Planner group");
        if (has(m, "functionalLocation") && store().find(PmDocTypes.FUNCLOC, Data.str(m, "functionalLocation")).isEmpty()) throw new PlatformException.Invalid("Functional location " + Data.str(m, "functionalLocation") + " does not exist.");
        checkCodes(m);
        if (has(m, "breakdownStart") || has(m, "breakdownEnd")) {
            Instant a = has(m, "breakdownStart") ? instant(Data.str(m, "breakdownStart")) : null, b = has(m, "breakdownEnd") ? instant(Data.str(m, "breakdownEnd")) : null;
            if (b != null && a == null) throw new PlatformException.Invalid("A breakdown end needs a breakdown start.");
            if (a != null && b != null) {
                if (b.isBefore(a)) throw new PlatformException.Invalid("The breakdown ends before it starts.");
                m.put("breakdownMinutes", Duration.between(a, b).toMinutes());
            }
        }
        if (creating) {
            if (on(PmW4.CFG_SLA)) sla(m);
            if (on(PmW4.CFG_WARRANTY)) warranty(m, Data.str(m, "equipment"));
        }
        return d.withData(m);
    }

    private void checkCodes(Map<String, Object> m) {
        if (has(m, "damageCode")) catalogCode(Data.str(m, "damageCode"), "DAMAGE", "Damage code");
        if (has(m, "causeCode")) catalogCode(Data.str(m, "causeCode"), "CAUSE", "Cause code");
        if (has(m, "objectPartCode")) catalogCode(Data.str(m, "objectPartCode"), "OBJECT_PART", "Object part code");
        if (has(m, "activityCode")) catalogCode(Data.str(m, "activityCode"), "ACTIVITY", "Activity code");
    }

    private void sla(Map<String, Object> m) {
        Doc r = store().find("ref." + PmW4.PRIORITY_RULE, String.valueOf(Data.str(m, "priority"))).orElse(null);
        if (r == null || !"ACTIVE".equals(r.status())) return;   // no rule for this priority: nothing is required
        LocalDate base = today();
        if (!has(m, "requiredStart")) m.put("requiredStart", base.plusDays((Data.lng(r.data(), "responseHours") + 23) / 24).toString());
        if (!has(m, "requiredEnd")) m.put("requiredEnd", base.plusDays((Data.lng(r.data(), "requiredEndHours") + 23) / 24).toString());
        m.put("raisedAt", Instant.now(clock).toString());
    }

    private void warranty(Map<String, Object> m, String equipment) {
        Doc eq = equipment == null ? null : store().find(PmDocTypes.EQUIPMENT, equipment).orElse(null);
        if (eq == null || !has(eq.data(), "warrantyUntil")) return;
        if (!LocalDate.parse(Data.str(eq.data(), "warrantyUntil")).isBefore(today())) { m.put("underWarranty", true); m.put("warrantyRef", Data.str(eq.data(), "warrantyRef")); m.put("warrantyUntil", Data.str(eq.data(), "warrantyUntil")); }
    }

    /** Notification actions of the wave; null when the action is not one of them (the caller then runs its own logic). */
    public Doc notificationTransition(Doc d, String action, Map<String, Object> p) {
        switch (action) {
            case "postpone": {
                need(PmW4.CFG_NOTIF_EXT, "Postponing a notification");
                if (has(p, "until") && LocalDate.parse(Data.str(p, "until")).isBefore(today())) throw new PlatformException.Invalid("A notification cannot be postponed to a past date.");
                return d.put("postponedUntil", Data.str(p, "until")).put("postponedReason", Data.str(p, "reason"));
            }
            case "resume": need(PmW4.CFG_NOTIF_EXT, "Postponing a notification"); return d;
            case "code": case "code_ordered": {
                need(PmW4.CFG_CATALOGS, "Catalogue codes");
                Map<String, Object> m = new LinkedHashMap<>(d.data());
                for (String k : List.of("damageCode", "causeCode", "objectPartCode")) if (has(p, k)) m.put(k, Data.str(p, k));
                checkCodes(m);
                return d.withData(m);
            }
            case "close": {
                if (on(PmW4.CFG_REQUIRE_CODES) && (!has(d.data(), "damageCode") || !has(d.data(), "causeCode"))) throw new PlatformException.Invalid("Code the damage and the cause before closing the notification (configuration " + PmW4.CFG_REQUIRE_CODES + ").");
                return null;
            }
            default: return null;
        }
    }

    // ---- plan --------------------------------------------------------------------------------------------------------------------------------

    public Doc planSave(Doc d) {
        Map<String, Object> m = d.data();
        if (has(m, "taskList")) { need(PmW4.CFG_TASKLISTS, "Task lists"); Doc t = store().find(PmW4.TASKLIST, Data.str(m, "taskList")).orElseThrow(() -> new PlatformException.Invalid("Task list " + Data.str(m, "taskList") + " does not exist.")); if (!"RELEASED".equals(t.status())) throw new PlatformException.Invalid("Task list " + t.number() + " is " + t.status() + "; only a released task list can be used."); }
        if (has(m, "shiftLatePct")) { need(PmW4.CFG_SHIFT, "The shift factor"); if (Data.lng(m, "shiftLatePct") < 0 || Data.lng(m, "shiftLatePct") > 100) throw new PlatformException.Invalid("The shift factor is between 0 and 100 percent."); }
        if (has(m, "plannerGroup")) ref(PmW4.PLANNER_GROUP, Data.str(m, "plannerGroup"), "Planner group");
        return d;
    }

    // ---- order -----------------------------------------------------------------------------------------------------------------------------------

    public Doc orderSave(Doc d, boolean creating) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (has(m, "taskList")) { need(PmW4.CFG_TASKLISTS, "Task lists"); }
        if (has(m, "plannerGroup")) ref(PmW4.PLANNER_GROUP, Data.str(m, "plannerGroup"), "Planner group");
        if (has(m, "workCentre")) ref(PmW4.WORKCENTRE, Data.str(m, "workCentre"), "Work centre");
        Doc out = d.withData(m);
        if (creating) {
            if (on(PmW4.CFG_WARRANTY)) { Map<String, Object> w = new LinkedHashMap<>(out.data()); warranty(w, Data.str(w, "equipment")); out = out.withData(w); }
            String tl = Data.str(m, "taskList");
            if (tl == null && on(PmW4.CFG_TASKLISTS) && has(m, "plan")) { Doc plan = store().find(PmDocTypes.PLAN, Data.str(m, "plan")).orElse(null); tl = plan == null ? null : Data.str(plan.data(), "taskList"); if (tl != null && !has(m, "plannerGroup") && has(plan.data(), "plannerGroup")) out = out.put("plannerGroup", Data.str(plan.data(), "plannerGroup")); }
            if (tl != null && on(PmW4.CFG_TASKLISTS)) out = copyTaskList(out, tl);
        }
        return out;
    }

    private Doc copyTaskList(Doc order, String number) {
        Doc t = store().find(PmW4.TASKLIST, number).orElseThrow(() -> new PlatformException.Invalid("Task list " + number + " does not exist."));
        if (!"RELEASED".equals(t.status())) throw new PlatformException.Invalid("Task list " + number + " is " + t.status() + "; only a released task list can be used.");
        Map<String, Object> m = new LinkedHashMap<>(order.data());
        List<Map<String, Object>> ops = new ArrayList<>(Data.lines(Data.mapOf("lines", m.get("operations"))));
        List<Map<String, Object>> lines = new ArrayList<>(Data.lines(m));
        for (Map<String, Object> l : Data.lines(t.data())) {
            if ("OPERATION".equals(Data.str(l, "lineType"))) {
                need(PmW4.CFG_OPERATIONS, "Order operations");
                long no = Data.lng(l, "opNo");
                if (ops.stream().anyMatch(o -> Data.lng(o, "opNo") == no)) throw new PlatformException.Invalid("The order already has operation " + no + ".");
                ops.add(operation(no, Data.str(l, "text"), Data.str(l, "workCentre"), Qty.milli(l.get("minutes")), Math.max(1, Data.lng(l, "persons")), Data.str(l, "opKind")));
            } else {
                if (Data.str(m, "storageLocation") == null) throw new PlatformException.Invalid("Give the storage location the spares come from before using a task list with components.");
                long q = Qty.milli(l.get("qty"));
                String mat = Data.str(l, "material");
                Map<String, Object> ex = lines.stream().filter(x -> mat.equals(Data.str(x, "material"))).findFirst().orElse(null);
                if (ex != null) { ex.put("qtyMilli", Data.lng(ex, "qtyMilli") + q); ex.put("qty", Qty.of(Data.lng(ex, "qtyMilli"))); }
                else lines.add(new LinkedHashMap<>(Data.mapOf("material", mat, "qty", Qty.of(q), "uom", Data.str(l, "uom") == null ? "EA" : Data.str(l, "uom"), "qtyMilli", q, "issuedMilli", 0L)));
            }
        }
        ops.sort(java.util.Comparator.comparingLong(o -> Data.lng(o, "opNo")));
        m.put("operations", ops); m.put("lines", lines); m.put("taskList", number);
        return order.withData(m);
    }

    private Map<String, Object> operation(long no, String text, String workCentre, long minutesMilli, long persons, String kind) {
        if (workCentre != null) ref(PmW4.WORKCENTRE, workCentre, "Work centre");
        if (minutesMilli <= 0) throw new PlatformException.Invalid("Operation " + no + ": planned work must be positive.");
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("opNo", no); o.put("text", text); o.put("workCentre", workCentre); o.put("plannedMinutesMilli", minutesMilli); o.put("persons", persons); o.put("opKind", kind == null ? "INTERNAL" : kind); o.put("status", "OPEN"); o.put("actualMinutesMilli", 0L);
        return o;
    }

    /** Order actions of the wave and the gates of the existing actions; {@code std} runs the order's own rules. */
    public Doc orderTransition(Doc d, String action, Map<String, Object> p, String actor, java.util.function.BiFunction<String, Map<String, Object>, Doc> std) {
        switch (action) {
            case "apply_tasklist": { need(PmW4.CFG_TASKLISTS, "Task lists"); return copyTaskList(d, Data.str(p, "taskList")); }
            case "add_operation": {
                need(PmW4.CFG_OPERATIONS, "Order operations");
                Map<String, Object> m = new LinkedHashMap<>(d.data());
                List<Map<String, Object>> ops = new ArrayList<>(Data.lines(Data.mapOf("lines", m.get("operations"))));
                long no = Data.lng(p, "opNo");
                if (ops.stream().anyMatch(o -> Data.lng(o, "opNo") == no)) throw new PlatformException.Invalid("The order already has operation " + no + ".");
                ops.add(operation(no, Data.str(p, "text"), Data.str(p, "workCentre"), Qty.milli(p.get("minutes")), Math.max(1, Data.lng(p, "persons")), Data.str(p, "opKind")));
                ops.sort(java.util.Comparator.comparingLong(o -> Data.lng(o, "opNo")));
                m.put("operations", ops);
                return d.withData(m);
            }
            case "add_bom_spares": return bomSpares(d, p);
            case "add_item": case "add_item_rel": {
                need(PmW4.CFG_EXTRA_ITEMS, "Non-stock and text items");
                if (Data.str(p, "itemKind").equals("NON_STOCK") && !has(p, "qty")) throw new PlatformException.Invalid("A non-stock item needs a quantity.");
                Map<String, Object> m = new LinkedHashMap<>(d.data());
                List<Object> items = new ArrayList<>(m.get("extraItems") instanceof List<?> l ? l : List.of());
                items.add(Data.mapOf("no", (long) items.size() + 1, "itemKind", Data.str(p, "itemKind"), "text", Data.str(p, "text"), "qty", has(p, "qty") ? Qty.of(Qty.milli(p.get("qty"))) : Qty.of(0), "estimatedValue", p.get("estimatedValue") == null ? 0L : Data.lng(p, "estimatedValue")));
                m.put("extraItems", items);
                return d.withData(m);
            }
            case "confirm_operation": return confirmOperation(d, p, actor, std);
            case "set_codes": case "set_codes_done": {
                need(PmW4.CFG_CATALOGS, "Catalogue codes");
                Map<String, Object> m = new LinkedHashMap<>(d.data());
                for (String k : List.of("damageCode", "causeCode", "objectPartCode", "activityCode")) if (has(p, k)) m.put(k, Data.str(p, k));
                checkCodes(m);
                return d.withData(m);
            }
            case "release": { Doc r = std.apply(action, p); return availability(r); }
            case "complete": {
                if (on(PmW4.CFG_OPERATIONS)) {
                    List<Map<String, Object>> ops = Data.lines(Data.mapOf("lines", d.data().get("operations")));
                    long open = ops.stream().filter(o -> !"CONFIRMED".equals(Data.str(o, "status"))).count();
                    if (open > 0) throw new PlatformException.Invalid(open + " operation(s) are not finally confirmed; confirm them before completing the order (configuration " + PmW4.CFG_OPERATIONS + ").");
                }
                if (on(PmW4.CFG_REQUIRE_CODES) && (!has(d.data(), "damageCode") || !has(d.data(), "causeCode"))) throw new PlatformException.Invalid("Code the damage and the cause (set_codes) before completing the order (configuration " + PmW4.CFG_REQUIRE_CODES + ").");
                Doc r = std.apply(action, p);
                return shift(d, r);
            }
            default: return std.apply(action, p);
        }
    }

    private Doc availability(Doc d) {
        String mode = config.string(PmW4.CFG_COMPONENT_CHECK, null);
        if (mode == null || mode.isBlank()) return d;
        if (!List.of("WARN", "REFUSE").contains(mode)) throw new PlatformException.Conflict("Configuration " + PmW4.CFG_COMPONENT_CHECK + " must be blank, WARN or REFUSE.");
        List<Object> short_ = new ArrayList<>();
        StockApi stock = maintenance.stockApi();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long open = Data.lng(l, "qtyMilli") - Data.lng(l, "issuedMilli");
            if (open <= 0) continue;
            long avail = stock.availableIn(Data.str(l, "material"), Data.str(d.data(), "plant"), Data.str(d.data(), "storageLocation"));
            if (avail < open) short_.add(Data.mapOf("material", Data.str(l, "material"), "needed", open, "available", avail, "missing", open - avail));
        }
        if (!short_.isEmpty() && "REFUSE".equals(mode)) throw new PlatformException.Invalid("Spare parts are not available for " + d.number() + ": " + short_.size() + " line(s) short (configuration " + PmW4.CFG_COMPONENT_CHECK + " = REFUSE).");
        return d.put("availabilityCheck", short_).put("availabilityCheckedAt", Instant.now(clock).toString());
    }

    private Doc bomSpares(Doc d, Map<String, Object> p) {
        need(PmW4.CFG_BOM, "The equipment bill of material");
        String eq = Data.str(d.data(), "equipment");
        Doc bom = store().list(RecordStore.Query.of(PmW4.EQUIPBOM).status("ACTIVE").data("equipment", eq).limit(5)).stream().findFirst().orElseThrow(() -> new PlatformException.Invalid("Equipment " + eq + " has no active bill of material."));
        if (Data.str(d.data(), "storageLocation") == null) throw new PlatformException.Invalid("Give the storage location the spares come from first.");
        String only = Data.str(p, "material");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Map<String, Object>> lines = new ArrayList<>(Data.lines(m));
        int added = 0;
        for (Map<String, Object> b : Data.lines(bom.data())) {
            String mat = Data.str(b, "material");
            if (only == null ? !Data.bool(b, "critical") : !only.equals(mat)) continue;
            long q = has(p, "qty") && only != null ? Qty.milli(p.get("qty")) : Qty.milli(b.get("qty"));
            if (q <= 0) throw new PlatformException.Invalid("The quantity must be positive.");
            Map<String, Object> ex = lines.stream().filter(x -> mat.equals(Data.str(x, "material"))).findFirst().orElse(null);
            if (ex != null) { ex.put("qtyMilli", Data.lng(ex, "qtyMilli") + q); ex.put("qty", Qty.of(Data.lng(ex, "qtyMilli"))); }
            else lines.add(new LinkedHashMap<>(Data.mapOf("material", mat, "qty", Qty.of(q), "uom", Data.str(b, "uom") == null ? "EA" : Data.str(b, "uom"), "qtyMilli", q, "issuedMilli", 0L)));
            added++;
        }
        if (added == 0) throw new PlatformException.Invalid(only == null ? "The bill of material " + bom.number() + " has no critical spare." : "Spare part " + only + " is not in the bill of material " + bom.number() + ".");
        m.put("lines", lines);
        return d.withData(m);
    }

    private Doc confirmOperation(Doc d, Map<String, Object> p, String actor, java.util.function.BiFunction<String, Map<String, Object>, Doc> std) {
        need(PmW4.CFG_OPERATIONS, "Order operations");
        String ref = Data.str(p, "clientRef");
        if (ref != null && d.data().get("clientRefs") instanceof List<?> l && l.contains(ref)) return d;
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Map<String, Object>> ops = new ArrayList<>(Data.lines(Data.mapOf("lines", m.get("operations"))));
        long no = Data.lng(p, "opNo");
        Map<String, Object> op = ops.stream().filter(o -> Data.lng(o, "opNo") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("The order has no operation " + no + "."));
        if ("CONFIRMED".equals(Data.str(op, "status"))) throw new PlatformException.Conflict("Operation " + no + " is already finally confirmed.");
        long minutes = Qty.milli(p.get("minutes"));
        if (minutes <= 0) throw new PlatformException.Invalid("Minutes worked must be positive.");
        Instant a = has(p, "startedAt") ? instant(Data.str(p, "startedAt")) : null, b = has(p, "endedAt") ? instant(Data.str(p, "endedAt")) : null;
        if (a != null && b != null && b.isBefore(a)) throw new PlatformException.Invalid("The operation ends before it starts.");
        if (b != null && b.isAfter(Instant.now(clock).plusSeconds(300))) throw new PlatformException.Invalid("An operation cannot end in the future.");
        Map<String, Object> labour = new LinkedHashMap<>();
        labour.put("minutes", p.get("minutes")); if (has(p, "technician")) labour.put("technician", Data.str(p, "technician"));
        Doc booked = maintenance.orderTransition(d, "confirm_labour", labour, actor);   // the order's own labour booking: Controlling only
        Map<String, Object> bm = new LinkedHashMap<>(booked.data());
        List<Map<String, Object>> ops2 = new ArrayList<>(Data.lines(Data.mapOf("lines", bm.get("operations"))));
        Map<String, Object> o2 = ops2.stream().filter(o -> Data.lng(o, "opNo") == no).findFirst().orElseThrow();
        o2.put("actualMinutesMilli", Data.lng(o2, "actualMinutesMilli") + minutes);
        if (a != null && !has(o2, "startedAt")) o2.put("startedAt", Data.str(p, "startedAt")); if (b != null) o2.put("endedAt", Data.str(p, "endedAt"));
        if (has(p, "travelMinutes")) o2.put("travelMinutesMilli", Data.lng(o2, "travelMinutesMilli") + Qty.milli(p.get("travelMinutes")));
        List<Object> by = new ArrayList<>(o2.get("confirmedBy") instanceof List<?> l ? l : List.of());
        by.add(has(p, "technician") ? Data.str(p, "technician") : actor); o2.put("confirmedBy", by);
        if ("YES".equals(Data.str(p, "finalConfirmation"))) o2.put("status", "CONFIRMED");
        bm.put("operations", ops2);
        if (ref != null) { List<Object> refs = new ArrayList<>(bm.get("clientRefs") instanceof List<?> l ? l : List.of()); refs.add(ref); bm.put("clientRefs", refs); }
        return booked.withData(bm);
    }

    /** PM-R17 shift factor: after a calendar plan's order was completed, its next date follows the planned date plus the given share of the delay. */
    private Doc shift(Doc before, Doc after) {
        String plan = Data.str(before.data(), "plan");
        if (!on(PmW4.CFG_SHIFT) || plan == null) return after;
        Doc pl = store().find(PmDocTypes.PLAN, plan).orElse(null);
        if (pl == null || !"CALENDAR".equals(Data.str(pl.data(), "kind")) || !has(pl.data(), "shiftLatePct") || !has(before.data(), "plannedDate")) return after;
        LocalDate planned = LocalDate.parse(Data.str(before.data(), "plannedDate"));
        long late = Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(planned, today()));
        long shift = BigDecimal.valueOf(late).multiply(BigDecimal.valueOf(Data.lng(pl.data(), "shiftLatePct"))).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValue();
        Map<String, Object> pm = new LinkedHashMap<>(pl.data());
        pm.put("nextDueDate", planned.plusDays(shift).plusDays(Data.lng(pl.data(), "intervalDays")).toString());
        store().update(pl.withData(pm));
        return after;
    }

    // ---- task lists, equipment BOM, measuring points ---------------------------------------------------------------------------------------------

    public Doc taskListSave(Doc d) {
        need(PmW4.CFG_TASKLISTS, "Task lists");
        List<String> errors = new ArrayList<>();
        java.util.Set<Long> nos = new java.util.HashSet<>();
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            if ("OPERATION".equals(Data.str(l, "lineType"))) {
                if (!has(l, "opNo")) errors.add("Line " + i + ": an operation needs a number.");
                else if (!nos.add(Data.lng(l, "opNo"))) errors.add("Line " + i + ": operation " + Data.lng(l, "opNo") + " is used twice.");
                if (!has(l, "text")) errors.add("Line " + i + ": say what is done.");
                if (!has(l, "workCentre")) errors.add("Line " + i + ": an operation needs a work centre.");
                else { try { ref(PmW4.WORKCENTRE, Data.str(l, "workCentre"), "Work centre"); } catch (PlatformException.Invalid e) { errors.add("Line " + i + ": " + e.getMessage()); } }
                if (!has(l, "minutes") || Qty.milli(l.get("minutes")) <= 0) errors.add("Line " + i + ": planned work must be positive.");
            } else if (!has(l, "material") || !has(l, "qty") || Qty.milli(l.get("qty")) <= 0) errors.add("Line " + i + ": a component needs a spare part and a positive quantity.");
        }
        if (Data.lines(d.data()).isEmpty()) errors.add("Add at least one operation or component.");
        if ("EQUIPMENT".equals(Data.str(d.data(), "taskType")) && !has(d.data(), "equipment")) errors.add("An equipment task list names the equipment.");
        if ("CATEGORY".equals(Data.str(d.data(), "taskType")) && !has(d.data(), "category")) errors.add("A category task list names the category.");
        if (has(d.data(), "plannerGroup")) { try { ref(PmW4.PLANNER_GROUP, Data.str(d.data(), "plannerGroup"), "Planner group"); } catch (PlatformException.Invalid e) { errors.add(e.getMessage()); } }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc equipBomSave(Doc d) {
        need(PmW4.CFG_BOM, "The equipment bill of material");
        List<String> errors = new ArrayList<>();
        if (store().find(PmDocTypes.EQUIPMENT, Data.str(d.data(), "equipment")).isEmpty()) errors.add("Equipment " + Data.str(d.data(), "equipment") + " does not exist.");
        java.util.Set<String> seen = new java.util.HashSet<>();
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) { i++; if (!seen.add(Data.str(l, "material"))) errors.add("Line " + i + ": spare part " + Data.str(l, "material") + " appears twice; combine the quantities."); if (Qty.milli(l.get("qty")) <= 0) errors.add("Line " + i + ": the quantity must be positive."); }
        if (Data.lines(d.data()).isEmpty()) errors.add("Add at least one spare part.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    /** Activating a BOM retires the active one of the same equipment. */
    public Doc equipBomTransition(Doc d, String action) {
        if (!"activate".equals(action)) return d;
        for (Doc o : store().list(RecordStore.Query.of(PmW4.EQUIPBOM).status("ACTIVE").data("equipment", Data.str(d.data(), "equipment")).limit(20)))
            if (!o.number().equals(d.number())) store().update(o.withStatus("RETIRED").put("supersededBy", d.number()));
        return d;
    }

    public Doc measPointSave(Doc d, boolean creating) {
        need(PmW4.CFG_MEASURING, "Measuring points");
        if (store().find(PmDocTypes.EQUIPMENT, Data.str(d.data(), "equipment")).isEmpty()) throw new PlatformException.Invalid("Equipment " + Data.str(d.data(), "equipment") + " does not exist.");
        if (has(d.data(), "counterMax") && (!"COUNTER".equals(Data.str(d.data(), "pointKind")) || Qty.milli(d.data().get("counterMax")) <= 0)) throw new PlatformException.Invalid("An overflow limit belongs to a counter and must be positive.");
        if (creating) {
            long dup = store().list(RecordStore.Query.of(PmW4.MEASPOINT).data("equipment", Data.str(d.data(), "equipment")).limit(500)).stream().filter(x -> Data.str(d.data(), "name").equalsIgnoreCase(Data.str(x.data(), "name"))).count();
            if (dup > 0) throw new PlatformException.Invalid("Equipment " + Data.str(d.data(), "equipment") + " already has a measuring point named " + Data.str(d.data(), "name") + ".");
            Map<String, Object> m = new LinkedHashMap<>(d.data());
            m.put("lastReadingMilli", 0L); m.put("totalMilli", 0L); m.put("replacements", new ArrayList<>());
            return d.withData(m);
        }
        return d;
    }

    public Doc measPointTransition(Doc d, String action, Map<String, Object> p) {
        if (!"replace_counter".equals(action)) return d;
        if (!"COUNTER".equals(Data.str(d.data(), "pointKind"))) throw new PlatformException.Invalid("Only a counter can be replaced.");
        long start = Qty.milli(p.get("newStart"));
        if (start < 0) throw new PlatformException.Invalid("The reading of the new counter must not be negative.");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Object> reps = new ArrayList<>(m.get("replacements") instanceof List<?> l ? l : List.of());
        reps.add(Data.mapOf("date", today().toString(), "oldReadingMilli", Data.lng(m, "lastReadingMilli"), "newStartMilli", start, "reason", has(p, "reason") ? Data.str(p, "reason") : ""));
        m.put("replacements", reps); m.put("lastReadingMilli", start);
        return d.withData(m);
    }

    /** A measurement document: a counter reading is checked against the last one (overflow and replacement are handled), a valuation code may raise a notification. */
    public Doc measDocSave(Doc d, Principal by) {
        need(PmW4.CFG_MEASURING, "Measurement documents");
        Doc pt = store().findForUpdate(PmW4.MEASPOINT, Data.str(d.data(), "point")).orElseThrow(() -> new PlatformException.Invalid("Measuring point " + Data.str(d.data(), "point") + " does not exist."));
        if (!"ACTIVE".equals(pt.status())) throw new PlatformException.Invalid("Measuring point " + pt.number() + " is switched off.");
        long reading = Qty.milli(d.data().get("reading"));
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        LocalDate day = has(m, "readAt") ? LocalDate.parse(Data.str(m, "readAt")) : today();
        if (day.isAfter(today())) throw new PlatformException.Invalid("A reading cannot be dated in the future.");
        m.put("readAt", day.toString());
        Map<String, Object> pm = new LinkedHashMap<>(pt.data());
        if ("COUNTER".equals(Data.str(pt.data(), "pointKind"))) {
            long last = Data.lng(pt.data(), "lastReadingMilli"), diff = reading - last, max = has(pt.data(), "counterMax") ? Qty.milli(pt.data().get("counterMax")) : 0;
            if (reading < 0) throw new PlatformException.Invalid("A counter reading must not be negative.");
            if (max > 0 && reading > max) throw new PlatformException.Invalid("The reading " + Qty.text(reading) + " is above the counter's largest value " + Qty.text(max) + ".");
            if (diff < 0) {
                if (max <= 0) throw new PlatformException.Invalid("The reading " + Qty.text(reading) + " is below the last reading " + Qty.text(last) + "; replace the counter or give the point an overflow limit.");
                if (reading > max) throw new PlatformException.Invalid("The reading " + Qty.text(reading) + " is above the counter's largest value " + Qty.text(max) + ".");
                diff = max - last + reading; m.put("overflow", true);
            }
            m.put("differenceMilli", diff);
            pm.put("totalMilli", Data.lng(pt.data(), "totalMilli") + diff);
            m.put("totalMilli", Data.lng(pm, "totalMilli"));
        }
        pm.put("lastReadingMilli", reading); pm.put("lastReadAt", day.toString());
        store().update(pt.withData(pm));
        if (has(m, "valuationCode")) {
            Doc v = catalogCode(Data.str(m, "valuationCode"), "VALUATION", "Valuation code");
            if (Data.bool(v.data(), "notify")) m.put("notification", raise(pt, v, reading, by.username()));
        }
        return d.withData(m);
    }

    private String raise(Doc point, Doc valuation, long reading, String by) {
        Instant at = Instant.now(clock);
        String sev = Data.str(valuation.data(), "severity");
        String text = "Measurement " + Qty.text(reading) + (has(point.data(), "unit") ? " " + Data.str(point.data(), "unit") : "") + " on " + Data.str(point.data(), "name") + " valued " + valuation.number() + " (" + Data.str(valuation.data(), "name") + ").";
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("equipment", Data.str(point.data(), "equipment")); n.put("type", "REQUEST"); n.put("description", text); n.put("priority", "ALARM".equals(sev) ? "URGENT" : "WARN".equals(sev) ? "HIGH" : "NORMAL");
        n.put("reportedBy", "measurement-document"); n.put("source", "MEASUREMENT"); n.put("alertKey", Data.str(point.data(), "equipment") + "|" + point.number() + "|" + valuation.number());
        Doc made = store().insert(new Doc(0, PmDocTypes.NOTIFICATION, numbering.next("PM_" + PmDocTypes.NOTIFICATION, "*", 0), null, "OPEN", null, null, null, 0, n, by, at, by, at, 0));
        audit.record(AuditEvent.of(by, "pm", PmDocTypes.NOTIFICATION + "_CREATED", "PM_" + PmDocTypes.NOTIFICATION, made.number()).withAfter(Data.mapOf("number", made.number(), "status", "OPEN")).withDetail("Raised by measurement valuation " + valuation.number()));
        return made.number();
    }

    // ---- row-level access by planner group ------------------------------------------------------------------------------------------------------

    public boolean visible(Doc d, Principal by) {
        if (!on(PmW4.CFG_PLANNER_SCOPE)) return true;
        String g = Data.str(d.data(), "plannerGroup");
        return g == null || by.canAccess(PmW4.SCOPE_PLANNER_GROUP, g);
    }

    public Optional<Doc> find(String kind, String number) { return store().find(kind, number); }
}
