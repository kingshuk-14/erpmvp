package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Cross-docking for pass-through flows (WM-004). A cross-dock ties a quantity of an inbound goods receipt to an outbound delivery or order. Allocating it takes that quantity out of the
 * receipt's putaway tasks (cancelling or shrinking them) and creates one CROSSDOCK task from the receiving bin straight to the issue bin, so the goods are never put away. Confirming the
 * task (on the task screen or by an outbound scan at the receiving bin) stages the stock for the goods issue; dispatching records that. Cancelling before the move restores the putaway.
 */
@Service
public class CrossDockService {
    private final WarehouseService wm;
    private final AuditLog audit;

    private final com.alphaxine.alphavyne.platform.config.api.ConfigApi config;
    private final java.time.Clock clock;

    private final List<com.alphaxine.alphavyne.wm.api.OutboundDemandLookup> outbound;

    public CrossDockService(WarehouseService wm, AuditLog audit, com.alphaxine.alphavyne.platform.config.api.ConfigApi config, java.time.Clock clock, List<com.alphaxine.alphavyne.wm.api.OutboundDemandLookup> outbound) { this.wm = wm; this.audit = audit; this.config = config; this.clock = clock; this.outbound = outbound; }

    static List<String> refs(String inbound) {
        List<String> out = new ArrayList<>();
        if (inbound != null) for (String r : inbound.split("[,;]")) if (!r.isBlank()) out.add(r.trim());
        return out;
    }

    public Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        if (!wm.isManaged(Data.str(d.data(), "plant"), Data.str(d.data(), "storageLocation"))) errors.add("Storage location " + Data.str(d.data(), "storageLocation") + " has no storage bins: cross-docking needs a warehouse-managed location.");
        try { if (Qty.milli(d.data(), "qty") <= 0) errors.add("Quantity must be greater than zero."); } catch (IllegalArgumentException e) { errors.add(e.getMessage()); }
        String out = Data.str(d.data(), "outboundRef");
        if (out != null && !outbound.isEmpty() && config.bool(com.alphaxine.alphavyne.wm.internal.config.WmModuleConfig.Keys.XDOCK_VERIFY, null) && outbound.stream().noneMatch(l -> l.exists(out)))
            errors.add("Outbound reference " + out + " is not a delivery or a sales order in Sales.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc onTransition(Doc d, String action, Principal by) {
        return switch (action) {
            case "allocate" -> allocate(d, by);
            case "dispatch" -> dispatch(d);
            case "cancel" -> cancel(d, by);
            default -> d;
        };
    }

    private List<Doc> putawayTasks(Doc d) {
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation");
        List<Doc> out = new ArrayList<>();
        for (Doc t : wm.store().list(RecordStore.Query.of(WmDocTypes.TASK).status("OPEN").data("loc", plant + "|" + sloc).limit(5000))) {
            if ("PUTAWAY".equals(Data.str(t.data(), "taskType")) && Data.str(d.data(), "material").equals(Data.str(t.data(), "material")) && refs(Data.str(d.data(), "inboundRef")).contains(Data.str(t.data(), "reference"))) out.add(t);
        }
        List<String> order = refs(Data.str(d.data(), "inboundRef"));
        out.sort(Comparator.comparingInt((Doc t) -> order.indexOf(Data.str(t.data(), "reference"))).thenComparing(Doc::number));   // receipts in the order they were named, then oldest task first
        return out;
    }

    private Doc allocate(Doc d, Principal by) {
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation"), material = Data.str(d.data(), "material");
        long qty = Qty.milli(d.data(), "qty");
        List<Doc> tasks = putawayTasks(d);
        long waiting = tasks.stream().mapToLong(t -> Qty.milli(t.data(), "qty")).sum();
        if (waiting < qty) throw new PlatformException.Invalid("Only " + Qty.text(waiting) + " of material " + material + " from receipt " + Data.str(d.data(), "inboundRef") + " is waiting for putaway; " + Qty.text(qty) + " cannot be cross-docked.");
        String recv = Data.str(wm.zone(plant, sloc, "RECEIVING").data(), "binCode");
        long need = qty;
        java.util.Map<String, Long> taken = new java.util.LinkedHashMap<>();
        for (Doc t : tasks) {
            if (need <= 0) break;
            long tq = Qty.milli(t.data(), "qty");
            if (tq <= need) { wm.cancelTask(t.number(), by.username()); need -= tq; taken.merge(Data.str(t.data(), "reference"), tq, Long::sum); }
            else { wm.setTaskQty(t.number(), tq - need, by.username()); taken.merge(Data.str(t.data(), "reference"), need, Long::sum); need = 0; }
        }
        String issue = Data.str(wm.zone(plant, sloc, "ISSUING").data(), "binCode");
        Doc task = wm.newTask("CROSSDOCK", plant, sloc, material, qty, recv, issue, Data.str(d.data(), "outboundRef"), by.username());
        audit.record(AuditEvent.of(by.username(), "wm", "CROSSDOCK_ALLOCATED", "WM_XDOCK", d.number()).withDetail(Qty.text(qty) + " of " + material + " from " + Data.str(d.data(), "inboundRef") + " to " + Data.str(d.data(), "outboundRef") + ", task " + task.number()));
        List<Object> sources = new ArrayList<>();
        taken.forEach((ref, q) -> sources.add(Data.mapOf("receipt", ref, "qtyMilli", q)));
        return d.put("taskNumber", task.number()).put("sources", sources).put("allocatedAt", java.time.Instant.now(clock).toString());
    }

    private Doc dispatch(Doc d) {
        Doc t = wm.store().find(WmDocTypes.TASK, Data.str(d.data(), "taskNumber")).orElseThrow(() -> new PlatformException.Invalid("The cross-dock task is missing."));
        if (!"CONFIRMED".equals(t.status())) throw new PlatformException.Invalid("Confirm cross-dock task " + t.number() + " first (Transfer tasks, or scan the goods at the receiving bin).");
        return d.put("dispatchedNote", "Goods staged at the issue bin for " + Data.str(d.data(), "outboundRef") + "; post the goods issue against the delivery.");
    }

    private Doc cancel(Doc d, Principal by) {
        if (!"ALLOCATED".equals(d.status())) return d;
        String number = Data.str(d.data(), "taskNumber");
        Doc t = wm.store().find(WmDocTypes.TASK, number).orElse(null);
        if (t != null && "CONFIRMED".equals(t.status())) throw new PlatformException.Invalid("Task " + number + " is already confirmed: the goods are at the issue bin.");
        if (t != null) wm.cancelTask(number, by.username());
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation"), material = Data.str(d.data(), "material");
        String recv = Data.str(wm.zone(plant, sloc, "RECEIVING").data(), "binCode");
        List<Map<String, Object>> sources = Data.lines(Data.mapOf("lines", d.data().get("sources")));
        if (sources.isEmpty()) sources = List.of(Data.mapOf("receipt", Data.str(d.data(), "inboundRef"), "qtyMilli", Qty.milli(d.data(), "qty")));
        for (Map<String, Object> src : sources)
            for (WarehouseService.PutawayLine l : wm.planPutaway(plant, sloc, material, Data.lng(src, "qtyMilli"))) wm.newTask("PUTAWAY", plant, sloc, material, l.qtyMilli(), recv, l.bin().isEmpty() ? null : l.bin(), Data.str(src, "receipt"), by.username());
        return d;
    }

    /** Allocated cross-docks whose dock-to-dock task is still open: age in hours and whether it is over the configured dwell limit (config wm.xdock.dwell_hours; 0 = no limit). */
    public Map<String, Object> dwell(String plant, String sloc) {
        long limit = Math.max(0, config.number(com.alphaxine.alphavyne.wm.internal.config.WmModuleConfig.Keys.XDOCK_DWELL_HOURS, null));
        java.time.Instant now = java.time.Instant.now(clock);
        List<Object> rows = new ArrayList<>();
        long overdue = 0;
        for (Doc x : wm.store().list(RecordStore.Query.of(WmDocTypes.XDOCK).status("ALLOCATED").limit(5000))) {
            if (!plant.equals(Data.str(x.data(), "plant")) || !sloc.equals(Data.str(x.data(), "storageLocation"))) continue;
            Doc t = wm.store().find(WmDocTypes.TASK, Data.str(x.data(), "taskNumber")).orElse(null);
            if (t == null || !"OPEN".equals(t.status())) continue;
            long hours = java.time.Duration.between(Data.str(x.data(), "allocatedAt") == null ? t.createdAt() : java.time.Instant.parse(Data.str(x.data(), "allocatedAt")), now).toHours();
            boolean over = limit > 0 && hours >= limit;
            if (over) overdue++;
            rows.add(Data.mapOf("crossDock", x.number(), "task", t.number(), "material", Data.str(x.data(), "material"), "qty", x.data().get("qty"), "outbound", Data.str(x.data(), "outboundRef"), "ageHours", hours, "overdue", over));
        }
        return Data.mapOf("plant", plant, "storageLocation", sloc, "limitHours", limit, "open", (long) rows.size(), "overdue", overdue, "rows", rows);
    }

    /**
     * Cross-dock candidates: goods waiting for putaway (open PUTAWAY tasks per receipt and material) that an OPEN pick wave of the same warehouse needs. WM sees outbound demand only
     * through its own waves; open sales deliveries are not read (a delivery creates its own pick tasks in Sales). Quantity proposed = the smaller of waiting and needed.
     */
    public List<Map<String, Object>> candidates(String plant, String sloc) {
        Map<String, Long> needed = new java.util.LinkedHashMap<>();   // material|reference -> qty
        for (Doc w : wm.store().list(RecordStore.Query.of(WmDocTypes.WAVE).status("OPEN").limit(2000))) {
            if (!plant.equals(Data.str(w.data(), "plant")) || !sloc.equals(Data.str(w.data(), "storageLocation"))) continue;
            for (Map<String, Object> l : Data.lines(w.data())) needed.merge(Data.str(l, "material") + "|" + Data.str(l, "reference") + "|" + w.number(), Qty.milli(l, "qty"), Long::sum);
        }
        Map<String, Long> waiting = new java.util.LinkedHashMap<>();  // material|receipt -> qty
        for (Doc t : wm.store().list(RecordStore.Query.of(WmDocTypes.TASK).status("OPEN").data("loc", plant + "|" + sloc).limit(5000)))
            if ("PUTAWAY".equals(Data.str(t.data(), "taskType")) && Data.str(t.data(), "reference") != null) waiting.merge(Data.str(t.data(), "material") + "|" + Data.str(t.data(), "reference"), Qty.milli(t.data(), "qty"), Long::sum);
        for (var lookup : outbound) for (var l : lookup.openDeliveryLines(plant, sloc)) needed.merge(l.material() + "|" + l.delivery() + "|open delivery", l.qtyMilli(), Long::sum);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<String, Long> n : needed.entrySet()) {
            String[] k = n.getKey().split("\\|", 3);
            long need = n.getValue();
            for (Map.Entry<String, Long> w : new ArrayList<>(waiting.entrySet())) {
                if (need <= 0) break;
                String[] wk = w.getKey().split("\\|", 2);
                if (!wk[0].equals(k[0]) || w.getValue() <= 0) continue;
                long take = Math.min(need, w.getValue());
                out.add(Data.mapOf("material", k[0], "inboundRef", wk[1], "outboundRef", k[1], "wave", k[2], "qtyMilli", take));
                waiting.put(w.getKey(), w.getValue() - take); need -= take;
            }
        }
        return out;
    }
}
