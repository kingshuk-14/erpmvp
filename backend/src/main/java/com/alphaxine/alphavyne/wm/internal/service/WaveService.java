package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Wave and batch picking (WM-003). A wave collects order or delivery lines of one warehouse. BATCH mode picks one total per material (one trip per bin instead of one per order) and
 * records how the picked quantity is split back to the orders (sort or put-wall list); DISCRETE mode creates one pick per line. Releasing plans every material first, so a wave is
 * released whole or refused. Tasks are ordinary PICK tasks (reference = the wave), listed as a route in bin-sequence order. Completing needs every task confirmed.
 */
@Service
public class WaveService {
    private final WarehouseService wm;
    private final AuditLog audit;

    public WaveService(WarehouseService wm, AuditLog audit) { this.wm = wm; this.audit = audit; }

    public Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation");
        if (!wm.isManaged(plant, sloc)) errors.add("Storage location " + sloc + " has no storage bins: waves need a warehouse-managed location.");
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) errors.add("A wave needs at least one line.");
        int i = 0;
        for (Map<String, Object> l : lines) {
            i++;
            try { if (Qty.milli(l, "qty") <= 0) errors.add("Line " + i + ": quantity must be greater than zero."); } catch (IllegalArgumentException e) { errors.add("Line " + i + ": " + e.getMessage()); }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc onTransition(Doc d, String action, Principal by) {
        return switch (action) {
            case "release" -> release(d, by);
            case "complete" -> complete(d);
            case "cancel" -> cancel(d, by);
            default -> d;
        };
    }

    private Doc release(Doc d, Principal by) {
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation"), mode = Data.str(d.data(), "mode");
        List<Map<String, Object>> lines = Data.lines(d.data());
        Map<String, Long> total = new LinkedHashMap<>();
        for (Map<String, Object> l : lines) total.merge(Data.str(l, "material"), Qty.milli(l, "qty"), Long::sum);
        long discreteStops = 0;
        for (Map<String, Object> l : lines) discreteStops += wm.planPick(plant, sloc, Data.str(l, "material"), Qty.milli(l, "qty")).size();
        for (Map.Entry<String, Long> t : total.entrySet()) wm.planPick(plant, sloc, t.getKey(), t.getValue());   // refuses the whole wave if any material is short
        List<Doc> tasks = new ArrayList<>();
        if ("DISCRETE".equals(mode)) {
            for (Map<String, Object> l : lines) tasks.addAll(wm.createPickTasks(plant, sloc, Data.str(l, "material"), Qty.milli(l, "qty"), d.number() + ":" + Data.str(l, "reference"), by));
        } else {
            for (Map.Entry<String, Long> t : total.entrySet()) tasks.addAll(wm.createPickTasks(plant, sloc, t.getKey(), t.getValue(), d.number(), by));
        }
        List<Map<String, Object>> route = new ArrayList<>();
        for (Doc t : tasks) route.add(new LinkedHashMap<>(Data.mapOf("task", t.number(), "bin", Data.str(t.data(), "fromBin"), "material", Data.str(t.data(), "material"), "qty", t.data().get("qty"),
                "sequence", wm.bin(plant, sloc, Data.str(t.data(), "fromBin")).map(WarehouseService::seqOf).orElse(1_000_000L))));
        for (Map<String, Object> r : route) r.put("zone", wm.bin(plant, sloc, String.valueOf(r.get("bin"))).map(b -> Data.str(b.data(), "zone")).orElse(null));
        boolean byZone = Boolean.TRUE.equals(d.data().get("byZone"));
        route.sort(Comparator.comparing((Map<String, Object> r) -> byZone ? String.valueOf(r.get("zone")) : "").thenComparingLong((Map<String, Object> r) -> Data.lng(r, "sequence")).thenComparing(r -> String.valueOf(r.get("bin"))).thenComparing(r -> String.valueOf(r.get("material"))));
        List<Map<String, Object>> sort = new ArrayList<>();
        for (Map<String, Object> l : lines) sort.add(new LinkedHashMap<>(Data.mapOf("reference", Data.str(l, "reference"), "material", Data.str(l, "material"), "qty", l.get("qty"))));
        audit.record(AuditEvent.of(by.username(), "wm", "WAVE_RELEASED", "WM_WAVE", d.number()).withDetail(tasks.size() + " pick tasks for " + lines.size() + " lines (" + mode + ")"));
        List<Map<String, Object>> zones = new ArrayList<>();
        if (byZone) {
            Map<String, long[]> z = new java.util.TreeMap<>();
            for (Map<String, Object> r : route) z.computeIfAbsent(r.get("zone") == null ? "(no zone)" : String.valueOf(r.get("zone")), k -> new long[1])[0]++;
            z.forEach((k, v) -> zones.add(Data.mapOf("zone", k, "stops", v[0])));
        }
        return d.put("zones", zones).put("tasks", tasks.stream().map(Doc::number).toList()).put("route", route).put("sortList", sort).put("pickStops", (long) tasks.size()).put("stopsIfDiscrete", discreteStops)
                .put("stopsSaved", "DISCRETE".equals(mode) ? 0L : Math.max(0, discreteStops - tasks.size()));
    }

    private Doc complete(Doc d) {
        long open = 0, cancelled = 0;
        List<String> openNos = new ArrayList<>();
        for (Object n : d.data().get("tasks") instanceof List<?> l ? l : List.of()) {
            Doc t = wm.store().find(WmDocTypes.TASK, String.valueOf(n)).orElse(null);
            if (t == null) continue;
            if ("OPEN".equals(t.status())) { open++; openNos.add(t.number()); }
            if ("CANCELLED".equals(t.status())) cancelled++;
        }
        if (open > 0) throw new PlatformException.Invalid(open + " pick task(s) of this wave are still open: " + String.join(", ", openNos) + ". Confirm them first.");
        return d.put("cancelledTasks", cancelled);
    }

    private Doc cancel(Doc d, Principal by) {
        if (!"RELEASED".equals(d.status())) return d;
        List<String> confirmed = new ArrayList<>(), open = new ArrayList<>();
        for (Object n : d.data().get("tasks") instanceof List<?> l ? l : List.of()) {
            Doc t = wm.store().find(WmDocTypes.TASK, String.valueOf(n)).orElse(null);
            if (t == null) continue;
            if ("CONFIRMED".equals(t.status())) confirmed.add(t.number()); else if ("OPEN".equals(t.status())) open.add(t.number());
        }
        if (!confirmed.isEmpty()) throw new PlatformException.Invalid("Pick task(s) " + String.join(", ", confirmed) + " are already confirmed; the picked goods are staged at the issue bin and the wave cannot be cancelled.");
        for (String n : open) wm.cancelTask(n, by.username());
        return d;
    }
}
