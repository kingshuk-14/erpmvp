package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.api.WmW4;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Wave W4 processes that move stock in bins through the warehouse's own tasks: pick differences, transfer requirements and the opening stock load. Nothing here posts to Finance or changes book stock. */
@Service
public class WmW4Flows {
    private final WarehouseService wh;
    private final WmW4Service rules;
    private final RecordStores stores;
    private final AuditLog audit;
    private final Clock clock;

    public WmW4Flows(WarehouseService wh, WmW4Service rules, RecordStores stores, AuditLog audit, Clock clock) { this.wh = wh; this.rules = rules; this.stores = stores; this.audit = audit; this.clock = clock; }

    RecordStore store() { return stores.of("wm"); }

    private void need(String key, String what) { if (!rules.on(key)) throw new PlatformException.Invalid(what + " is switched off (configuration " + key + ")."); }

    // ---- pick difference ----------------------------------------------------------------------------------------------------------------------

    /** Confirms a pick task with less than planned: the quantity found moves, the shortfall and its reason stay on the task, and the source bin is marked for a recount. */
    public Doc confirmShort(Doc t, Map<String, Object> p, Principal by) {
        need(WmW4.CFG_PICK_DIFF, "Pick differences");
        if (!"PICK".equals(Data.str(t.data(), "taskType"))) throw new PlatformException.Invalid("Only a pick task can be confirmed with a shortfall.");
        long planned = Qty.milli(t.data(), "qty"), actual = Qty.milli(p.get("actualQty"));
        String reason = Data.str(p, "reason");
        if (reason == null || reason.isBlank()) throw new PlatformException.Invalid("Give the reason for the difference.");
        if (actual < 0 || actual >= planned) throw new PlatformException.Invalid("The quantity found must be at least zero and less than the planned " + Qty.text(planned) + "; confirm normally when everything was found.");
        Doc t2 = t.put("qty", Qty.of(actual)).put("plannedQtyMilli", planned).put("shortMilli", planned - actual).put("differenceReason", reason).put("differenceBy", by.username());
        Doc out;
        Map<String, Object> params = new LinkedHashMap<>();
        if (Data.str(p, "toBin") != null) params.put("toBin", Data.str(p, "toBin"));
        if (actual > 0) out = wh.onTaskTransition(t2, "confirm", params, by);
        else out = t2.put("confirmedBy", by.username());
        String plant = Data.str(t.data(), "plant"), sloc = Data.str(t.data(), "storageLocation"), from = Data.str(t.data(), "fromBin");
        wh.bin(plant, sloc, from).ifPresent(b -> {
            Doc lock = store().findForUpdate(WmDocTypes.BIN, b.number()).orElse(b);
            Map<String, Object> m = new LinkedHashMap<>(lock.data());
            m.put("recountRequested", true); m.put("recountReason", "Pick " + t.number() + " found " + Qty.text(actual) + " of " + Qty.text(planned) + " of " + Data.str(t.data(), "material"));
            store().update(new Doc(lock.id(), lock.kind(), lock.number(), lock.companyCode(), lock.status(), lock.partnerId(), lock.docDate(), lock.currency(), lock.amount(), m, lock.createdBy(), lock.createdAt(), by.username(), Instant.now(clock), lock.version()));
        });
        audit.record(AuditEvent.of(by.username(), "wm", "PICK_SHORT", "WM_TASK", t.number()).withDetail("Found " + Qty.text(actual) + " of " + Qty.text(planned) + " of " + Data.str(t.data(), "material") + " in " + from + ": " + reason + " (nothing is posted; the bin is marked for a recount)"));
        return out;
    }

    // ---- transfer requirements ------------------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static List<String> tasksOf(Doc d) { return d.data().get("tasks") instanceof List<?> l ? new ArrayList<>((List<String>) l) : new ArrayList<>(); }

    public Doc requirementAct(Doc d, String action, Map<String, Object> p, Principal by) {
        need(WmW4.CFG_TRANSFER_REQ, "Transfer requirements");
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation"), material = Data.str(d.data(), "material");
        switch (action) {
            case "plan" -> {
                String to = Data.str(p, "toBin") != null ? Data.str(p, "toBin") : Data.str(d.data(), "toBin");
                if (to == null) throw new PlatformException.Invalid("Name the destination bin.");
                to = to.toUpperCase(java.util.Locale.ROOT);
                long qty = Qty.milli(d.data(), "qty");
                List<String> made = new ArrayList<>();
                for (WarehouseService.PickLine l : wh.planPick(plant, sloc, material, qty)) {
                    if (l.fromBin().equals(to)) throw new PlatformException.Invalid("Bin " + to + " already holds the material; name another destination or reduce the requirement.");
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("taskType", "TRANSFER"); data.put("plant", plant); data.put("storageLocation", sloc); data.put("material", material); data.put("qty", Qty.of(l.qtyMilli())); data.put("uom", Data.str(d.data(), "uom") == null ? "EA" : Data.str(d.data(), "uom"));
                    data.put("fromBin", l.fromBin()); data.put("toBin", to);
                    wh.beforeSaveTask(new Doc(0, WmDocTypes.TASK, "", null, "OPEN", null, null, null, 0, data, by.username(), Instant.now(clock), by.username(), Instant.now(clock), 0));   // every task rule applies (blocks, capacity, load, freeze)
                    made.add(wh.newTask("TRANSFER", plant, sloc, material, l.qtyMilli(), l.fromBin(), to, d.number(), by.username()).number());
                }
                return d.put("toBin", to).put("tasks", made);
            }
            case "close" -> {
                List<String> open = new ArrayList<>();
                for (String n : tasksOf(d)) { Doc t = store().find(WmDocTypes.TASK, n).orElse(null); if (t == null || !"CONFIRMED".equals(t.status())) open.add(n); }
                if (!open.isEmpty()) throw new PlatformException.Invalid("Not every transfer task is confirmed: " + String.join(", ", open) + ".");
                return d.put("closedBy", by.username());
            }
            case "cancel" -> {
                for (String n : tasksOf(d)) { Doc t = store().find(WmDocTypes.TASK, n).orElse(null); if (t != null && "OPEN".equals(t.status())) wh.cancelTask(n, by.username()); }
                return d;
            }
            default -> { return d; }
        }
    }

    // ---- opening stock ------------------------------------------------------------------------------------------------------------------------------

    /** The reason a bin cannot take an opening quantity, or null. Opening stock goes only into empty storage bins that are active and have room. */
    public String openingProblem(String plant, String sloc, String bin, String material, long qtyMilli) {
        if (qtyMilli <= 0) return "Quantity must be greater than zero.";
        Doc b = wh.bin(plant, sloc, bin.toUpperCase(java.util.Locale.ROOT)).orElse(null);
        if (b == null) return "Bin " + bin + " does not exist in " + plant + "/" + sloc + ".";
        if (!"ACTIVE".equals(b.status())) return "Bin " + bin + " is blocked.";
        if (!"STORAGE".equals(wh.role(b))) return "Opening stock goes into storage bins; " + bin + " is a " + wh.role(b).toLowerCase() + " bin.";
        String fixed = Data.str(b.data(), "fixedMaterial");
        if (fixed != null && !fixed.equals(material)) return "Bin " + bin + " is reserved for material " + fixed + ".";
        if (wh.onHand(material, plant, sloc, b.data().get("binCode").toString()) != 0) return "Bin " + bin + " already holds material " + material + "; the opening load is for empty bins.";
        long cap = b.data().get("capacity") == null ? 0 : Qty.milli(b.data(), "capacity");
        if (cap > 0 && wh.binLoadPublic(plant, sloc, Data.str(b.data(), "binCode")) + qtyMilli > cap) return "Bin " + bin + " capacity " + Qty.text(cap) + " would be exceeded.";
        return null;
    }

    public void openingStock(String plant, String sloc, String bin, String material, long qtyMilli, String actor) {
        String problem = openingProblem(plant, sloc, bin, material, qtyMilli);
        if (problem != null) throw new PlatformException.Invalid(problem);
        String code = bin.toUpperCase(java.util.Locale.ROOT);
        wh.adjust(material, plant, sloc, code, qtyMilli, actor);
        audit.record(AuditEvent.of(actor, "wm", "BIN_STOCK_OPENED", "WM_BINSTOCK", plant + "|" + sloc + "|" + code).withDetail("Opening stock " + Qty.text(qtyMilli) + " of " + material + " in " + code + " (no book stock is posted; reconcile with Inventory Management)"));
    }
}
