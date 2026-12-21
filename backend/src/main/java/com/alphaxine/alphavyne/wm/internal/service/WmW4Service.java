package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.api.WmW4;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import org.springframework.stereotype.Service;

/**
 * Wave W4 rules of Warehouse Management. Reads and checks only (no dependency on the warehouse service, which calls into this class): bin master data, putaway and removal rules, load check, count freeze,
 * authorisation by storage type, transfer requirement and loading documents. No posting; stock in bins moves only through the existing tasks.
 */
@Service
public class WmW4Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public WmW4Service(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    RecordStore store() { return stores.of("wm"); }

    public boolean on(String key) { return config.bool(key, null); }

    private void need(String key, String what) {
        if (!on(key)) throw new PlatformException.Invalid(what + " is switched off (configuration " + key + ").");
    }

    private static boolean has(Map<String, Object> m, String k) { Object v = m.get(k); return v != null && !(v instanceof String s && s.isBlank()); }

    Doc ref(String kind, String code) {
        if (code == null) return null;
        Doc d = store().find("ref." + kind, code).orElse(null);
        return d == null || !"ACTIVE".equals(d.status()) ? null : d;
    }

    private static List<String> csv(String s) {
        List<String> out = new ArrayList<>();
        if (s != null) for (String x : s.split(",")) if (!x.isBlank()) out.add(x.trim());
        return out;
    }

    // ---- bin master data ------------------------------------------------------------------------------------------------------------------------

    public Doc binSave(Doc d) {
        Map<String, Object> m = d.data();
        boolean any = WmW4.BIN_FIELDS.stream().anyMatch(k -> has(m, k) && !Boolean.FALSE.equals(m.get(k)));
        if (!any && !on(WmW4.CFG_MASTER)) return d;
        need(WmW4.CFG_MASTER, "Warehouse numbers, sections, bin types, coordinates and putaway or removal blocks");
        List<String> errors = new ArrayList<>();
        String plant = Data.str(m, "plant"), sloc = Data.str(m, "storageLocation");
        Doc wh = ref(WmW4.WAREHOUSE, Data.str(m, "warehouse"));
        if (Data.str(m, "warehouse") == null) errors.add("Name the warehouse number the bin belongs to.");
        else if (wh == null) errors.add("Warehouse number " + Data.str(m, "warehouse") + " does not exist or is switched off.");
        else if (!plant.equals(Data.str(wh.data(), "plant")) || !csv(Data.str(wh.data(), "storageLocations")).contains(sloc)) errors.add("Plant " + plant + " storage location " + sloc + " is not managed by warehouse number " + wh.number() + ".");
        if (has(m, "sectionCode") && ref(WmW4.SECTION, Data.str(m, "sectionCode")) == null) errors.add("Storage section " + Data.str(m, "sectionCode") + " does not exist or is switched off.");
        if (has(m, "binType") && ref(WmW4.BIN_TYPE, Data.str(m, "binType")) == null) errors.add("Bin type " + Data.str(m, "binType") + " does not exist or is switched off.");
        for (String k : List.of("maxWeightGrams", "maxVolumeMl")) if (has(m, k) && Data.lng(m, k) < 0) errors.add(k + " must not be negative.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private String roleOf(Doc bin) { Doc t = store().find("ref." + WmDocTypes.STORAGE_TYPE, Data.str(bin.data(), "storageType")).orElse(null); return t == null ? "STORAGE" : Data.str(t.data(), "role"); }

    /** Freeze or release a bin for counting. */
    public Doc binAct(Doc d, String action, Map<String, Object> p, Principal by) {
        if (!"freeze_count".equals(action) && !"release_count".equals(action)) return d;
        need(WmW4.CFG_COUNT_FREEZE, "Count freeze");
        boolean frozen = Data.bool(d.data(), "countFrozen");
        if ("freeze_count".equals(action)) {
            if (frozen) throw new PlatformException.Conflict("Bin " + Data.str(d.data(), "binCode") + " is already frozen for counting.");
            String code = Data.str(d.data(), "binCode");
            for (Doc t : store().list(RecordStore.Query.of(WmDocTypes.TASK).status("OPEN").data("loc", Data.str(d.data(), "loc")).limit(5000)))
                if (code.equals(Data.str(t.data(), "fromBin")) || code.equals(Data.str(t.data(), "toBin"))) throw new PlatformException.Conflict("Task " + t.number() + " is still open for bin " + code + "; confirm or cancel it before freezing the bin.");
            return d.put("countFrozen", true).put("frozenBy", by.username()).put("frozenAt", Instant.now(clock).toString()).put("frozenReason", Data.str(p, "reason"));
        }
        if (!frozen) throw new PlatformException.Conflict("Bin " + Data.str(d.data(), "binCode") + " is not frozen for counting.");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.remove("countFrozen"); m.remove("frozenBy"); m.remove("frozenAt"); m.remove("frozenReason"); m.remove("recountRequested");
        return d.withData(m);
    }

    // ---- putaway and removal rules -----------------------------------------------------------------------------------------------------------------

    /** Empty: the bin is not a candidate for the material. Otherwise the rank that comes before the storage type's own strategy (0 = no rule applies). */
    public OptionalLong putawayPre(Doc bin, String material) {
        boolean master = on(WmW4.CFG_MASTER), rules = on(WmW4.CFG_PUTAWAY_RULES);
        if (master && Data.bool(bin.data(), "putawayBlock")) return OptionalLong.empty();
        if (on(WmW4.CFG_COUNT_FREEZE) && Data.bool(bin.data(), "countFrozen")) return OptionalLong.empty();
        if (!rules) return OptionalLong.of(0);
        Doc lg = ref(WmW4.MAT_LOGISTICS, material);
        if (lg == null) return OptionalLong.of(0);
        long pre = 0;
        String type = Data.str(bin.data(), "storageType");
        List<String> seq = csv(Data.str(lg.data(), "storageTypeSequence"));
        if (!seq.isEmpty()) { int i = seq.indexOf(type); if (i < 0) return OptionalLong.empty(); pre = i * 10L; }
        Doc section = ref(WmW4.SECTION, Data.str(bin.data(), "sectionCode"));
        if (Data.bool(lg.data(), "hazard")) {
            Doc st = store().find("ref." + WmDocTypes.STORAGE_TYPE, type).orElse(null);
            if (st == null || !Data.bool(st.data(), "hazardAllowed")) return OptionalLong.empty();
            if (section != null && !Data.bool(section.data(), "hazardAllowed")) return OptionalLong.empty();
        }
        String zone = section == null ? null : Data.str(section.data(), "abcZone"), abc = Data.str(lg.data(), "abcClass");
        if (zone != null && abc != null && !zone.equals(abc)) pre += 1;
        return OptionalLong.of(pre);
    }

    public boolean removalBlocked(Doc bin) {
        return (on(WmW4.CFG_MASTER) && Data.bool(bin.data(), "removalBlock")) || (on(WmW4.CFG_COUNT_FREEZE) && Data.bool(bin.data(), "countFrozen"));
    }

    /** FIFO, LIFO or SMALLEST_FIRST when the material names one and the switch is on; null = the storage type's strategy decides. */
    public String removalRule(String material) {
        if (!on(WmW4.CFG_REMOVAL_RULES)) return null;
        Doc lg = ref(WmW4.MAT_LOGISTICS, material);
        return lg == null ? null : Data.str(lg.data(), "removalRule");
    }

    // ---- task checks (blocks, freeze, load) --------------------------------------------------------------------------------------------------------------

    public void taskChecks(Doc task, Doc fb, Doc tb, String material, long qtyMilli, List<String> errors, String self) {
        String fcode = Data.str(fb.data(), "binCode"), tcode = Data.str(tb.data(), "binCode");
        if (on(WmW4.CFG_MASTER)) {
            if (Data.bool(tb.data(), "putawayBlock")) errors.add("Bin " + tcode + " is blocked for putaway.");
            if (Data.bool(fb.data(), "removalBlock")) errors.add("Bin " + fcode + " is blocked for removal.");
        }
        if (on(WmW4.CFG_COUNT_FREEZE)) for (Doc b : List.of(fb, tb)) if (Data.bool(b.data(), "countFrozen")) errors.add("Bin " + Data.str(b.data(), "binCode") + " is frozen for counting.");
        if (on(WmW4.CFG_LOAD) && "STORAGE".equals(roleOf(tb))) {
            Doc type = ref(WmW4.BIN_TYPE, Data.str(tb.data(), "binType"));
            long maxW = has(tb.data(), "maxWeightGrams") ? Data.lng(tb.data(), "maxWeightGrams") : type == null ? 0 : Data.lng(type.data(), "maxWeightGrams");
            long maxV = has(tb.data(), "maxVolumeMl") ? Data.lng(tb.data(), "maxVolumeMl") : type == null ? 0 : Data.lng(type.data(), "maxVolumeMl");
            if (maxW > 0) checkLoad(tb, material, qtyMilli, maxW, "unitWeightGrams", "weight", "g", errors, self);
            if (maxV > 0) checkLoad(tb, material, qtyMilli, maxV, "unitVolumeMl", "volume", "ml", errors, self);
        }
    }

    private long unit(String material, String field) { Doc lg = ref(WmW4.MAT_LOGISTICS, material); return lg == null ? 0 : Data.lng(lg.data(), field); }

    private static long scaled(long qtyMilli, long perUnit) { return Math.multiplyExact(qtyMilli, perUnit) / 1000 + (Math.multiplyExact(qtyMilli, perUnit) % 1000 == 0 ? 0 : 1); }

    private void checkLoad(Doc bin, String material, long qtyMilli, long max, String field, String what, String uom, List<String> errors, String self) {
        String code = Data.str(bin.data(), "binCode"), loc = Data.str(bin.data(), "loc");
        long add = unit(material, field);
        if (add <= 0) { errors.add("Bin " + code + " has a largest " + what + " but material " + material + " has no " + what + " in the logistics data."); return; }
        long load = 0;
        Map<String, Long> per = new LinkedHashMap<>();
        for (Doc r : store().list(RecordStore.Query.of(WarehouseService.BINSTOCK).limit(20000)))
            if (loc.equals(Data.str(r.data(), "plant") + "|" + Data.str(r.data(), "storageLocation")) && code.equals(Data.str(r.data(), "bin"))) per.merge(Data.str(r.data(), "material"), Data.lng(r.data(), "qtyMilli"), Long::sum);
        for (Doc t : store().list(RecordStore.Query.of(WmDocTypes.TASK).status("OPEN").data("loc", loc).limit(5000)))
            if (!t.number().equals(self) && code.equals(Data.str(t.data(), "toBin"))) per.merge(Data.str(t.data(), "material"), Qty.milli(t.data(), "qty"), Long::sum);
        for (var e : per.entrySet()) {
            if (e.getValue() <= 0) continue;
            long u = unit(e.getKey(), field);
            if (u <= 0) { errors.add("Bin " + code + " holds material " + e.getKey() + " that has no " + what + " in the logistics data, so its load cannot be checked."); return; }
            load += scaled(e.getValue(), u);
        }
        long need = scaled(qtyMilli, add);
        if (load + need > max) errors.add("Bin " + code + " largest " + what + " " + max + " " + uom + " would be exceeded (" + load + " " + uom + " held or inbound, " + need + " " + uom + " more).");
    }

    // ---- authorisation by storage type -------------------------------------------------------------------------------------------------------------------

    private String typeOfBin(String plant, String sloc, String code) {
        if (code == null || code.isBlank()) return null;
        return store().list(RecordStore.Query.of(WmDocTypes.BIN).data("key", WarehouseService.binKey(plant, sloc, code)).limit(2)).stream().findFirst().map(b -> Data.str(b.data(), "storageType")).orElse(null);
    }

    public boolean visible(Doc d, Principal by) {
        if (!on(WmW4.CFG_TYPE_SCOPE)) return true;
        if (WmDocTypes.BIN.equals(d.kind())) return by.canAccess(WmW4.SCOPE_STORAGE_TYPE, Data.str(d.data(), "storageType"));
        String p = Data.str(d.data(), "plant"), s = Data.str(d.data(), "storageLocation");
        for (String c : new String[] {Data.str(d.data(), "fromBin"), Data.str(d.data(), "toBin")}) { String t = typeOfBin(p, s, c); if (t != null && by.canAccess(WmW4.SCOPE_STORAGE_TYPE, t)) return true; }
        return false;
    }

    // ---- transfer requirements and loading -----------------------------------------------------------------------------------------------------------------

    public Doc requirementSave(Doc d) {
        need(WmW4.CFG_TRANSFER_REQ, "Transfer requirements");
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation");
        if (Qty.milli(d.data(), "qty") <= 0) throw new PlatformException.Invalid("Quantity must be greater than zero.");
        if (store().list(RecordStore.Query.of(WmDocTypes.BIN).data("loc", plant + "|" + sloc).limit(1)).isEmpty()) throw new PlatformException.Invalid("Storage location " + plant + "/" + sloc + " is not managed by the warehouse (it has no bins).");
        return d;
    }

    private static LocalDateTime at(String s) {
        try { return LocalDateTime.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Times look like 2026-12-01T09:00."); }
    }

    public Doc loadingSave(Doc d) {
        need(WmW4.CFG_LOADING, "Loading, doors and staging areas");
        Map<String, Object> m = d.data();
        String plant = Data.str(m, "plant"), sloc = Data.str(m, "storageLocation");
        List<String> errors = new ArrayList<>();
        if (store().list(RecordStore.Query.of(WmDocTypes.BIN).data("loc", plant + "|" + sloc).limit(1)).isEmpty()) errors.add("Storage location " + plant + "/" + sloc + " is not managed by the warehouse (it has no bins).");
        for (String[] k : new String[][] {{"door", "DOOR"}, {"stagingArea", "STAGING"}}) {
            if (!has(m, k[0])) continue;
            Doc dock = ref(WmW4.DOCK, Data.str(m, k[0]));
            if (dock == null) errors.add(k[0] + " " + Data.str(m, k[0]) + " does not exist or is switched off.");
            else if (!k[1].equals(Data.str(dock.data(), "dockKind"))) errors.add(Data.str(m, k[0]) + " is not a " + k[1].toLowerCase() + ".");
            else if (Data.str(dock.data(), "plant") != null && (!plant.equals(Data.str(dock.data(), "plant")) || (Data.str(dock.data(), "storageLocation") != null && !sloc.equals(Data.str(dock.data(), "storageLocation"))))) errors.add(Data.str(m, k[0]) + " belongs to another plant or storage location.");
        }
        long slot = has(m, "slotMinutes") ? Data.lng(m, "slotMinutes") : 60;
        if (slot <= 0 || slot > 24 * 60) errors.add("The door slot is between 1 and 1440 minutes.");
        if (has(m, "door") && !has(m, "plannedAt")) errors.add("A door needs a planned loading start.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (has(m, "door")) {
            LocalDateTime from = at(Data.str(m, "plannedAt")), to = from.plusMinutes(slot);
            for (String st : new String[] {"PLANNED", "LOADING"}) for (Doc o : store().list(RecordStore.Query.of(WmW4.LOADING).status(st).limit(5000))) {
                if (o.number().equals(d.number()) || !Data.str(m, "door").equals(Data.str(o.data(), "door")) || !has(o.data(), "plannedAt")) continue;
                LocalDateTime of = at(Data.str(o.data(), "plannedAt")), ot = of.plusMinutes(has(o.data(), "slotMinutes") ? Data.lng(o.data(), "slotMinutes") : 60);
                if (from.isBefore(ot) && of.isBefore(to)) throw new PlatformException.Conflict("Door " + Data.str(m, "door") + " is booked from " + of + " to " + ot + " by " + o.number() + ".");
            }
        }
        return d;
    }

    public Doc loadingAct(Doc d, String action, Map<String, Object> p, Principal by) {
        if (!"confirm_loaded".equals(action)) return d;
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation"), ref = Data.str(d.data(), "reference");
        long confirmed = 0;
        List<String> open = new ArrayList<>();
        for (Doc t : store().list(RecordStore.Query.of(WmDocTypes.TASK).data("loc", plant + "|" + sloc).limit(20000))) {
            if (!ref.equals(Data.str(t.data(), "reference")) || !List.of("PICK", "CROSSDOCK").contains(Data.str(t.data(), "taskType"))) continue;
            if ("OPEN".equals(t.status())) open.add(t.number()); else if ("CONFIRMED".equals(t.status())) confirmed++;
        }
        if (!open.isEmpty()) throw new PlatformException.Invalid("Not everything of " + ref + " is picked: task" + (open.size() > 1 ? "s " : " ") + String.join(", ", open) + " still open.");
        if (confirmed == 0) throw new PlatformException.Invalid("No pick task of " + ref + " is confirmed, so there is nothing to load.");
        return d.put("loadedBy", by.username()).put("loadedAt", Instant.now(clock).toString()).put("pickTasks", confirmed);
    }

    static Instant startOf(Doc loading) { return at(Data.str(loading.data(), "plannedAt")).toInstant(ZoneOffset.UTC); }
}
