package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.wm.api.ReplenishmentForecastProvider;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.internal.config.WmModuleConfig;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Real-time inventory visibility and demand-driven replenishment suggestions (WM-005). Visibility is computed from the bin stock on every call (no cache), split by receiving, storage and
 * issue bins, with the latest confirmed movements. Replenishment: demand is the daily quantity of confirmed picks over the look-back window. Statistical baseline: mean mu and standard
 * deviation sigma of daily demand, safety stock = z * sigma * sqrt(lead time), reorder point = mu * lead time + safety stock, order-up-to = mu * (lead time + review period) + safety
 * stock; when the storage position is at or below the reorder point the suggestion is the order-up-to level less the position. A forecast provider (config wm.replen.provider) may supply mu
 * and sigma instead; an unknown provider falls back to the baseline and says so. Fixed pick-face bins at or below a share of their capacity are refilled from reserve bins with suggested
 * TRANSFER tasks. Statistics use doubles; quantities leave this class as rounded thousandths. Suggestions only: nothing is ordered, and tasks are created only on request.
 */
@Service
public class InventoryInsightService {
    public record Position(String plant, String storageLocation, String material, long receivingMilli, long storageMilli, long issuingMilli, long onHandMilli, long reservedOutMilli, long availableMilli) {}

    public record Movement(String task, String type, String material, long qtyMilli, String fromBin, String toBin, String at, String by) {}

    public record Visibility(String asOf, List<Position> positions, List<Movement> recent) {}

    public record Suggestion(String kind, String plant, String storageLocation, String material, long positionMilli, long meanPerDayMilli, long stdPerDayMilli, long safetyStockMilli, long reorderPointMilli,
                             long orderUpToMilli, long suggestedQtyMilli, String fromBin, String toBin, String model, String rationale) {}

    public record Replenishment(String asOf, String provider, int lookbackDays, List<Suggestion> suggestions, List<String> notes) {}

    private final WarehouseService wm;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;
    private final List<ReplenishmentForecastProvider> providers;

    public InventoryInsightService(WarehouseService wm, ConfigApi config, AuditLog audit, Clock clock, List<ReplenishmentForecastProvider> providers) {
        this.wm = wm; this.config = config; this.audit = audit; this.clock = clock; this.providers = providers;
    }

    // ---- visibility -------------------------------------------------------------------------------------------------------------------

    public Visibility visibility(String plant, String sloc, String material, java.util.function.Predicate<String> plantAllowed) {
        Map<String, long[]> agg = new LinkedHashMap<>();   // key -> {recv, storage, issue, reservedOut, available}
        Map<String, String[]> keys = new LinkedHashMap<>();
        for (WarehouseService.BinStockRow r : wm.binStock(plant, sloc, material)) {
            if (!plantAllowed.test(r.plant())) continue;
            String k = r.plant() + "|" + r.storageLocation() + "|" + r.material();
            keys.putIfAbsent(k, new String[] {r.plant(), r.storageLocation(), r.material()});
            long[] a = agg.computeIfAbsent(k, x -> new long[5]);
            switch (String.valueOf(r.role())) { case "RECEIVING" -> a[0] += r.qtyMilli(); case "ISSUING" -> a[2] += r.qtyMilli(); default -> a[1] += r.qtyMilli(); }
            a[3] += r.reservedOutMilli();
            a[4] += r.availableMilli();
        }
        List<Position> positions = new ArrayList<>();
        for (Map.Entry<String, long[]> e : agg.entrySet()) {
            String[] k = keys.get(e.getKey());
            long[] a = e.getValue();
            positions.add(new Position(k[0], k[1], k[2], a[0], a[1], a[2], a[0] + a[1] + a[2], a[3], a[4]));
        }
        List<Movement> recent = new ArrayList<>();
        for (Doc t : wm.store().list(RecordStore.Query.of(WmDocTypes.TASK).status("CONFIRMED").limit(50000))) {
            String p = Data.str(t.data(), "plant");
            if (!plantAllowed.test(p) || plant != null && !plant.equals(p) || sloc != null && !sloc.equals(Data.str(t.data(), "storageLocation")) || material != null && !material.equals(Data.str(t.data(), "material"))) continue;
            recent.add(new Movement(t.number(), Data.str(t.data(), "taskType"), Data.str(t.data(), "material"), Qty.milli(t.data(), "qty"), Data.str(t.data(), "fromBin"), Data.str(t.data(), "toBin"), t.updatedAt().toString(), t.updatedBy()));
        }
        recent.sort(Comparator.comparing(Movement::at).reversed().thenComparing(Movement::task, Comparator.reverseOrder()));
        return new Visibility(Instant.now(clock).toString(), positions, recent.size() > 15 ? new ArrayList<>(recent.subList(0, 15)) : recent);
    }

    // ---- replenishment -----------------------------------------------------------------------------------------------------------------

    /** Daily demand per material (confirmed picks and cross-docks), oldest day first, over the look-back window ending today. */
    Map<String, List<Long>> demand(String plant, String sloc, int days) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        Map<String, long[]> by = new LinkedHashMap<>();
        for (Doc t : wm.store().list(RecordStore.Query.of(WmDocTypes.TASK).status("CONFIRMED").data("loc", plant + "|" + sloc).limit(50000))) {
            String type = Data.str(t.data(), "taskType");
            if (!"PICK".equals(type) && !"CROSSDOCK".equals(type)) continue;
            long ago = java.time.temporal.ChronoUnit.DAYS.between(t.updatedAt().atZone(ZoneOffset.UTC).toLocalDate(), today);
            if (ago < 0 || ago >= days) continue;
            by.computeIfAbsent(Data.str(t.data(), "material"), k -> new long[days])[(int) (days - 1 - ago)] += Qty.milli(t.data(), "qty");
        }
        Map<String, List<Long>> out = new LinkedHashMap<>();
        by.forEach((m, a) -> { List<Long> l = new ArrayList<>(); for (long v : a) l.add(v); out.put(m, l); });
        return out;
    }

    static double[] meanStd(List<Long> s) {
        double mean = s.stream().mapToLong(Long::longValue).sum() / (double) Math.max(1, s.size()), ss = 0;
        for (long v : s) ss += (v - mean) * (v - mean);
        return new double[] {mean, s.size() > 1 ? Math.sqrt(ss / (s.size() - 1)) : 0};
    }

    public Replenishment replenishment(String plant, String sloc) {
        int days = (int) Math.max(1, config.number(WmModuleConfig.Keys.REPLEN_LOOKBACK, null));
        double lead = Math.max(1, config.number(WmModuleConfig.Keys.REPLEN_LEAD_DAYS, null)), review = Math.max(0, config.number(WmModuleConfig.Keys.REPLEN_REVIEW_DAYS, null)), z = config.number(WmModuleConfig.Keys.REPLEN_Z_MILLI, null) / 1000.0;
        String wanted = config.string(WmModuleConfig.Keys.REPLEN_PROVIDER, null);
        ReplenishmentForecastProvider provider = wanted == null || wanted.isBlank() || wanted.equalsIgnoreCase("BASELINE") ? null : providers.stream().filter(p -> p.id().equalsIgnoreCase(wanted)).findFirst().orElse(null);
        List<String> notes = new ArrayList<>();
        if (wanted != null && !wanted.isBlank() && !wanted.equalsIgnoreCase("BASELINE") && provider == null) notes.add("Forecast provider '" + wanted + "' is not installed: the statistical baseline was used.");
        Map<String, Long> position = new LinkedHashMap<>();
        for (WarehouseService.BinStockRow r : wm.binStock(plant, sloc, null)) if ("STORAGE".equals(r.role()) || "RECEIVING".equals(r.role())) position.merge(r.material(), r.qtyMilli(), Long::sum);
        List<Suggestion> out = new ArrayList<>();
        for (Map.Entry<String, List<Long>> d : demand(plant, sloc, days).entrySet()) {
            double[] ms = meanStd(d.getValue());
            String model = "baseline-mean-std", why = "mean " + round(ms[0] / 1000) + " and std " + round(ms[1] / 1000) + " per day over " + days + " days";
            if (provider != null) {
                ReplenishmentForecastProvider.Forecast f = provider.forecast(new ReplenishmentForecastProvider.Series(d.getKey(), plant, sloc, d.getValue()));
                ms = new double[] {f.meanMilliPerDay(), f.stdMilliPerDay()}; model = f.model(); why = f.rationale();
            }
            if (ms[0] <= 0) continue;
            long pos = position.getOrDefault(d.getKey(), 0L);
            long ss = Math.round(z * ms[1] * Math.sqrt(lead)), rop = Math.round(ms[0] * lead) + ss, upTo = Math.round(ms[0] * (lead + review)) + ss;
            if (pos > rop) continue;
            out.add(new Suggestion("REORDER", plant, sloc, d.getKey(), pos, Math.round(ms[0]), Math.round(ms[1]), ss, rop, upTo, Math.max(0, upTo - pos), null, null, model,
                    "Position " + Qty.text(pos) + " is at or below the reorder point " + Qty.text(rop) + " (" + why + "; lead time " + (long) lead + " d, service factor " + z + "). Order up to " + Qty.text(upTo) + "."));
        }
        // pick-face refill
        long minBp = config.number(WmModuleConfig.Keys.PICKFACE_MIN_BP, null);
        Map<String, List<WarehouseService.BinStockRow>> reserve = new LinkedHashMap<>();
        List<WarehouseService.BinStockRow> rows = wm.binStock(plant, sloc, null);
        for (WarehouseService.BinStockRow r : rows) if ("STORAGE".equals(r.role()) && r.availableMilli() > 0) reserve.computeIfAbsent(r.material(), k -> new ArrayList<>()).add(r);
        for (Doc b : wm.bins(plant, sloc)) {
            String fixed = Data.str(b.data(), "fixedMaterial"), code = Data.str(b.data(), "binCode");
            long cap = b.data().get("capacity") == null ? 0 : Qty.milli(b.data(), "capacity");
            if (fixed == null || cap <= 0 || !"ACTIVE".equals(b.status()) || !wm.role(b).equals("STORAGE")) continue;
            long inFace = rows.stream().filter(r -> r.bin().equals(code) && r.material().equals(fixed)).mapToLong(WarehouseService.BinStockRow::qtyMilli).sum();
            for (Doc t : wm.store().list(RecordStore.Query.of(WmDocTypes.TASK).status("OPEN").data("loc", plant + "|" + sloc).limit(5000)))
                if (code.equals(Data.str(t.data(), "toBin")) && fixed.equals(Data.str(t.data(), "material"))) inFace += Qty.milli(t.data(), "qty");   // refills already on their way count as stock
            if (inFace * 10_000 > cap * minBp) continue;
            long need = cap - inFace;
            for (WarehouseService.BinStockRow src : reserve.getOrDefault(fixed, List.of()).stream().filter(r -> !r.bin().equals(code)).sorted(Comparator.comparingLong(WarehouseService.BinStockRow::availableMilli).reversed().thenComparing(WarehouseService.BinStockRow::bin)).toList()) {
                if (need <= 0) break;
                long take = Math.min(need, src.availableMilli());
                out.add(new Suggestion("PICKFACE", plant, sloc, fixed, inFace, 0, 0, 0, 0, cap, take, src.bin(), code, "pick-face",
                        "Pick-face " + code + " holds " + Qty.text(inFace) + " of " + Qty.text(cap) + " (at or below " + minBp / 100.0 + " %); refill " + Qty.text(take) + " from reserve bin " + src.bin() + "."));
                need -= take;
            }
        }
        out.sort(Comparator.comparing(Suggestion::kind).thenComparing(Suggestion::material).thenComparing(s -> String.valueOf(s.toBin())));
        return new Replenishment(Instant.now(clock).toString(), provider == null ? "BASELINE" : provider.id(), days, out, notes);
    }

    private static String round(double v) { return String.valueOf(Math.round(v * 100) / 100.0); }

    /** Creates TRANSFER tasks for the pick-face suggestions of a warehouse; they still have to be confirmed. */
    public List<Doc> createRefillTasks(String plant, String sloc, Principal by) {
        List<Doc> out = new ArrayList<>();
        for (Suggestion s : replenishment(plant, sloc).suggestions()) {
            if (!"PICKFACE".equals(s.kind())) continue;
            out.add(wm.newTask("TRANSFER", plant, sloc, s.material(), s.suggestedQtyMilli(), s.fromBin(), s.toBin(), "REPLEN", by.username()));
        }
        if (out.isEmpty()) throw new PlatformException.Invalid("No pick-face needs a refill.");
        audit.record(AuditEvent.of(by.username(), "wm", "REPLENISHMENT_TASKS", "WM_TASK", plant + "/" + sloc).withDetail(out.size() + " transfer tasks created"));
        return out;
    }
}
