package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.internal.config.WmModuleConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Slotting recommendations (WM-003): fast movers belong in the bins nearest the issue area. Pick frequency comes from confirmed PICK and CROSSDOCK tasks within the look-back window
 * (config wm.slotting.lookback_days); materials are classed A (the first 80 % of picks), B (to 95 %) and C by cumulative share. Materials are ranked by picks and matched with the active
 * storage bins ranked by their sequence (lower = nearer); a material whose bin is further than its ideal bin gets a recommendation, naming the material that sits in the target if any
 * (a swap). Recommendations only: nothing is moved, and bins without a sequence are never proposed as targets.
 */
@Service
public class SlottingService {
    public record Recommendation(String material, String abcClass, long picks, long pickedMilli, String currentBin, long currentSequence, String suggestedBin, long suggestedSequence, String occupant, String action, String reason) {}

    public record Result(int lookbackDays, long pickTasks, List<Recommendation> recommendations, List<String> notes) {}

    private final WarehouseService wm;
    private final ConfigApi config;
    private final Clock clock;

    public SlottingService(WarehouseService wm, ConfigApi config, Clock clock) { this.wm = wm; this.config = config; this.clock = clock; }

    public Result recommend(String plant, String sloc) {
        int days = (int) Math.max(1, config.number(WmModuleConfig.Keys.SLOTTING_LOOKBACK, null));
        Instant from = Instant.now(clock).minus(Duration.ofDays(days));
        Map<String, long[]> picks = new LinkedHashMap<>();   // material -> {count, qty}
        long tasks = 0;
        for (Doc t : wm.store().list(RecordStore.Query.of(WmDocTypes.TASK).status("CONFIRMED").data("loc", plant + "|" + sloc).limit(50000))) {
            String type = Data.str(t.data(), "taskType");
            if (!"PICK".equals(type) && !"CROSSDOCK".equals(type) || t.updatedAt().isBefore(from)) continue;
            long[] a = picks.computeIfAbsent(Data.str(t.data(), "material"), k -> new long[2]);
            a[0]++; a[1] += Qty.milli(t.data(), "qty");
            tasks++;
        }
        List<String> notes = new ArrayList<>();
        List<Doc> targets = new ArrayList<>();
        for (Doc b : wm.bins(plant, sloc)) if ("ACTIVE".equals(b.status()) && wm.role(b).equals("STORAGE") && b.data().get("sequence") != null) targets.add(b);
        targets.sort(Comparator.comparingLong(WarehouseService::seqOf).thenComparing(b -> Data.str(b.data(), "binCode")));
        if (picks.isEmpty()) notes.add("No confirmed picks in the last " + days + " days: nothing to rank.");
        if (targets.isEmpty()) notes.add("No active storage bin has a sequence: set the sequence (distance from the issue area) on the bins.");
        List<Map.Entry<String, long[]>> ranked = new ArrayList<>(picks.entrySet());
        ranked.sort((x, y) -> y.getValue()[0] != x.getValue()[0] ? Long.compare(y.getValue()[0], x.getValue()[0]) : y.getValue()[1] != x.getValue()[1] ? Long.compare(y.getValue()[1], x.getValue()[1]) : x.getKey().compareTo(y.getKey()));
        long totalPicks = Math.max(1, picks.values().stream().mapToLong(a -> a[0]).sum());
        Map<String, String> where = new LinkedHashMap<>();   // material -> bin holding most
        Map<String, List<String>> inBin = new LinkedHashMap<>();
        Map<String, Long> best = new LinkedHashMap<>();
        for (WarehouseService.BinStockRow r : wm.binStock(plant, sloc, null)) {
            if (!"STORAGE".equals(r.role()) || r.qtyMilli() <= 0) continue;
            if (r.qtyMilli() > best.getOrDefault(r.material(), 0L)) { best.put(r.material(), r.qtyMilli()); where.put(r.material(), r.bin()); }
            inBin.computeIfAbsent(r.bin(), k -> new ArrayList<>()).add(r.material());
        }
        List<Recommendation> out = new ArrayList<>();
        long cumulative = 0;
        for (int i = 0; i < ranked.size(); i++) {
            Map.Entry<String, long[]> e = ranked.get(i);
            cumulative += e.getValue()[0];
            String cls = cumulative * 100 <= totalPicks * 80 || i == 0 ? "A" : cumulative * 100 <= totalPicks * 95 ? "B" : "C";
            String cur = where.get(e.getKey());
            if (cur == null || i >= targets.size()) continue;
            Doc target = targets.get(i);
            String tb = Data.str(target.data(), "binCode");
            long curSeq = wm.bin(plant, sloc, cur).map(WarehouseService::seqOf).orElse(1_000_000L), tSeq = WarehouseService.seqOf(target);
            if (cur.equals(tb) || curSeq <= tSeq) continue;
            long cap = target.data().get("capacity") == null ? 0 : Qty.milli(target.data(), "capacity");
            long held = best.getOrDefault(e.getKey(), 0L);
            String occupant = inBin.getOrDefault(tb, List.of()).stream().filter(m -> !m.equals(e.getKey())).findFirst().orElse(null);
            String fixed = Data.str(target.data(), "fixedMaterial");
            String action = fixed != null && !fixed.equals(e.getKey()) ? "BLOCKED" : cap > 0 && cap < held ? "TOO_SMALL" : occupant != null ? "SWAP" : "MOVE";
            String reason = cls + " item (" + e.getValue()[0] + " picks, " + Qty.text(e.getValue()[1]) + " units in " + days + " days) sits in " + cur + " (sequence " + curSeq + "); bin " + tb + " is nearer (sequence " + tSeq + ")"
                    + (action.equals("SWAP") ? " but holds " + occupant : action.equals("BLOCKED") ? " but is reserved for material " + fixed : action.equals("TOO_SMALL") ? " but its capacity " + Qty.text(cap) + " is below the stock " + Qty.text(held) : ".");
            out.add(new Recommendation(e.getKey(), cls, e.getValue()[0], e.getValue()[1], cur, curSeq, tb, tSeq, occupant, action, reason));
        }
        return new Result(days, tasks, out, notes);
    }

    /**
     * Executes recommendations by creating TRANSFER tasks (reference SLOTTING) that move the whole stock of the material from its current bin to the suggested bin; a SWAP also moves the occupant
     * the other way. BLOCKED and TOO_SMALL recommendations are never executed, nor is a material that already has an open slotting task. The tasks still have to be confirmed on the floor
     * (confirm the swap pair in the order given: the first frees the room for the second when capacity is limited).
     */
    public Map<String, Object> execute(String plant, String sloc, List<String> materials, com.alphaxine.alphavyne.platform.security.Principal by) {
        Result r = recommend(plant, sloc);
        Map<String, Long> inBin = new LinkedHashMap<>();
        for (WarehouseService.BinStockRow row : wm.binStock(plant, sloc, null)) if ("STORAGE".equals(row.role()) && row.qtyMilli() > 0) inBin.merge(row.material() + "|" + row.bin(), row.qtyMilli(), Long::sum);
        List<String> openSlotting = new ArrayList<>();
        for (Doc t : wm.store().list(RecordStore.Query.of(WmDocTypes.TASK).status("OPEN").data("loc", plant + "|" + sloc).limit(50000)))
            if ("SLOTTING".equals(Data.str(t.data(), "reference"))) openSlotting.add(Data.str(t.data(), "material"));
        List<String> made = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        List<String> used = new ArrayList<>();
        for (Recommendation rec : r.recommendations()) {
            if (materials != null && !materials.isEmpty() && !materials.contains(rec.material())) continue;
            String why = null;
            if (!List.of("MOVE", "SWAP").contains(rec.action())) why = rec.action() + ": " + rec.reason();
            else if (openSlotting.contains(rec.material()) || (rec.occupant() != null && openSlotting.contains(rec.occupant()))) why = "A slotting task is already open for this material.";
            else if (used.contains(rec.currentBin()) || used.contains(rec.suggestedBin())) why = "A bin of this move is already part of another move in this run; run again after confirming.";
            if (why != null) { skipped.add(Data.mapOf("material", rec.material(), "reason", why)); continue; }
            long q = inBin.getOrDefault(rec.material() + "|" + rec.currentBin(), 0L);
            if (q <= 0) { skipped.add(Data.mapOf("material", rec.material(), "reason", "No stock in bin " + rec.currentBin() + ".")); continue; }
            if ("SWAP".equals(rec.action())) {
                long oq = inBin.getOrDefault(rec.occupant() + "|" + rec.suggestedBin(), 0L);
                if (oq > 0) made.add(wm.newTask("TRANSFER", plant, sloc, rec.occupant(), oq, rec.suggestedBin(), rec.currentBin(), "SLOTTING", by.username()).number());
            }
            made.add(wm.newTask("TRANSFER", plant, sloc, rec.material(), q, rec.currentBin(), rec.suggestedBin(), "SLOTTING", by.username()).number());
            used.add(rec.currentBin()); used.add(rec.suggestedBin());
            openSlotting.add(rec.material());
        }
        if (made.isEmpty() && skipped.isEmpty()) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("There is nothing to re-slot.");
        return Data.mapOf("tasks", made, "skipped", skipped);
    }
}
