package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.TablePdf;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.wm.api.ImStockLookup;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.api.WmW4;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/** Read-only reports and printouts of Warehouse Management added in wave W4: reconciliation with book stock, monitor, KPIs, ABC count list, printable lists. */
@Service
public class WmW4Reports {
    private final RecordStores stores;
    private final ConfigApi config;
    private final WarehouseService wh;
    private final ScanCore core;
    private final Clock clock;
    private List<ImStockLookup> lookups = List.of();

    public WmW4Reports(RecordStores stores, ConfigApi config, WarehouseService wh, ScanCore core, Clock clock) { this.stores = stores; this.config = config; this.wh = wh; this.core = core; this.clock = clock; }

    /** Optional: without a book-stock source the reconciliation says so instead of guessing. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setLookups(List<ImStockLookup> lookups) { this.lookups = lookups == null ? List.of() : lookups; }

    RecordStore store() { return stores.of("wm"); }

    private static String s(Object o) { return o == null ? "" : String.valueOf(o); }

    // ---- reconciliation ---------------------------------------------------------------------------------------------------------------------------

    /** Bin stock of a storage location against the book stock of Inventory Management, per material. A difference is a finding to investigate; nothing is corrected or posted. */
    public Map<String, Object> reconcile(String plant, String sloc) {
        if (lookups.isEmpty()) throw new PlatformException.Conflict("No book-stock source is installed, so bin stock cannot be reconciled.");
        if (!wh.isManaged(plant, sloc)) throw new PlatformException.Invalid("Storage location " + plant + "/" + sloc + " is not managed by the warehouse (it has no bins).");
        Map<String, long[]> by = new TreeMap<>();
        for (WarehouseService.BinStockRow r : wh.binStock(plant, sloc, null)) by.computeIfAbsent(r.material(), k -> new long[2])[0] += r.qtyMilli();
        for (ImStockLookup l : lookups) for (ImStockLookup.Row r : l.stockAt(plant, sloc)) by.computeIfAbsent(r.material(), k -> new long[2])[1] += r.qtyMilli();
        List<Map<String, Object>> rows = new ArrayList<>();
        long diffs = 0;
        for (var e : by.entrySet()) {
            long bin = e.getValue()[0], book = e.getValue()[1];
            String st = bin == book ? "MATCH" : "DIFFERENCE";
            if (bin != book) diffs++;
            rows.add(Data.mapOf("material", e.getKey(), "binMilli", bin, "bookMilli", book, "differenceMilli", bin - book, "status", st));
        }
        return Data.mapOf("plant", plant, "storageLocation", sloc, "materials", (long) rows.size(), "differences", diffs, "rows", rows);
    }

    // ---- monitor ----------------------------------------------------------------------------------------------------------------------------------

    public Map<String, Object> monitor(String plant, String sloc) {
        Instant now = Instant.now(clock);
        long stuckHours = config.number(WmW4.CFG_STUCK_HOURS, null);
        String loc = plant + "|" + sloc;
        List<Map<String, Object>> open = new ArrayList<>(), stuck = new ArrayList<>(), shorts = new ArrayList<>();
        Map<String, Long> byType = new TreeMap<>();
        for (Doc t : store().list(RecordStore.Query.of(WmDocTypes.TASK).data("loc", loc).limit(20000))) {
            if ("OPEN".equals(t.status())) {
                long hours = Duration.between(t.createdAt(), now).toHours();
                byType.merge(Data.str(t.data(), "taskType"), 1L, Long::sum);
                Map<String, Object> row = Data.mapOf("task", t.number(), "type", Data.str(t.data(), "taskType"), "material", Data.str(t.data(), "material"), "fromBin", Data.str(t.data(), "fromBin"), "toBin", s(Data.str(t.data(), "toBin")), "ageHours", hours, "reference", s(Data.str(t.data(), "reference")));
                open.add(row);
                if (stuckHours > 0 && hours >= stuckHours) stuck.add(row);
                else if (Data.str(t.data(), "toBin") == null || Data.str(t.data(), "toBin").isBlank()) stuck.add(row);   // a putaway nobody can place
            } else if ("CONFIRMED".equals(t.status()) && Data.lng(t.data(), "shortMilli") > 0)
                shorts.add(Data.mapOf("task", t.number(), "material", Data.str(t.data(), "material"), "bin", Data.str(t.data(), "fromBin"), "plannedMilli", Data.lng(t.data(), "plannedQtyMilli"), "shortMilli", Data.lng(t.data(), "shortMilli"), "reason", s(Data.str(t.data(), "differenceReason"))));
        }
        List<Map<String, Object>> bins = new ArrayList<>();
        for (Doc b : wh.bins(plant, sloc)) {
            List<String> why = new ArrayList<>();
            if (!"ACTIVE".equals(b.status())) why.add("BLOCKED");
            if (Data.bool(b.data(), "putawayBlock")) why.add("PUTAWAY_BLOCK");
            if (Data.bool(b.data(), "removalBlock")) why.add("REMOVAL_BLOCK");
            if (Data.bool(b.data(), "countFrozen")) why.add("COUNT_FREEZE");
            if (Data.bool(b.data(), "recountRequested")) why.add("RECOUNT_REQUESTED");
            if (!why.isEmpty()) bins.add(Data.mapOf("bin", Data.str(b.data(), "binCode"), "reasons", why));
        }
        List<Map<String, Object>> reqs = new ArrayList<>(), late = new ArrayList<>();
        for (Doc r : store().list(RecordStore.Query.of(WmW4.TRANSFER_REQ).limit(5000)))
            if (loc.equals(Data.str(r.data(), "plant") + "|" + Data.str(r.data(), "storageLocation")) && ("OPEN".equals(r.status()) || "PLANNED".equals(r.status()))) reqs.add(Data.mapOf("requirement", r.number(), "status", r.status(), "material", Data.str(r.data(), "material"), "requiredBy", s(Data.str(r.data(), "requiredBy"))));
        for (Doc l : store().list(RecordStore.Query.of(WmW4.LOADING).status("PLANNED").limit(5000)))
            if (loc.equals(Data.str(l.data(), "plant") + "|" + Data.str(l.data(), "storageLocation")) && Data.str(l.data(), "plannedAt") != null && java.time.LocalDateTime.parse(Data.str(l.data(), "plannedAt")).toInstant(ZoneOffset.UTC).isBefore(now))
                late.add(Data.mapOf("loading", l.number(), "reference", Data.str(l.data(), "reference"), "plannedAt", Data.str(l.data(), "plannedAt"), "door", s(Data.str(l.data(), "door"))));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("plant", plant); r.put("storageLocation", sloc); r.put("asOf", now.toString()); r.put("openTasks", (long) open.size()); r.put("openByType", byType); r.put("stuckTasks", stuck); r.put("pickDifferences", shorts);
        r.put("blockedBins", bins); r.put("openRequirements", reqs); r.put("lateLoadings", late); r.put("countDue", countDue(plant, sloc));
        return r;
    }

    // ---- count list by ABC class --------------------------------------------------------------------------------------------------------------------------

    /** Bins due for counting. With the ABC switch on, a bin's interval is the shortest of its materials' classes (A, B, C); otherwise the single configured interval. Bins marked for a recount come first. */
    public List<Map<String, Object>> countDue(String plant, String sloc) {
        List<Map<String, Object>> out;
        if (!config.bool(WmW4.CFG_ABC_COUNT, null)) out = new ArrayList<>(core.dueBins(plant, sloc));
        else {
            Map<String, Long> intervalByBin = new LinkedHashMap<>();
            long a = config.number(WmW4.CFG_COUNT_A, null), b = config.number(WmW4.CFG_COUNT_B, null), c = config.number(WmW4.CFG_COUNT_C, null);
            for (WarehouseService.BinStockRow r : wh.binStock(plant, sloc, null)) {
                Doc lg = store().find("ref." + WmW4.MAT_LOGISTICS, r.material()).orElse(null);
                String cls = lg == null ? null : Data.str(lg.data(), "abcClass");
                long iv = "A".equals(cls) ? a : "B".equals(cls) ? b : c;
                intervalByBin.merge(r.bin(), iv, Math::min);
            }
            long dflt = c;
            out = new ArrayList<>(core.dueBins(plant, sloc, core.lastCounted(plant, sloc), bin -> intervalByBin.getOrDefault(Data.str(bin.data(), "binCode"), dflt)));
        }
        for (Map<String, Object> row : out) {
            Doc b = wh.bin(plant, sloc, s(row.get("bin"))).orElse(null);
            row.put("recountRequested", b != null && Data.bool(b.data(), "recountRequested"));
        }
        // bins marked for a recount are due whatever their interval
        for (Doc b : wh.bins(plant, sloc)) if (Data.bool(b.data(), "recountRequested") && out.stream().noneMatch(r -> s(r.get("bin")).equals(Data.str(b.data(), "binCode"))))
            out.add(new LinkedHashMap<>(Data.mapOf("bin", Data.str(b.data(), "binCode"), "lastCounted", "", "daysSince", -1L, "recountRequested", true)));
        out.sort(Comparator.comparing((Map<String, Object> r) -> !Boolean.TRUE.equals(r.get("recountRequested"))));
        return out;
    }

    // ---- KPIs -------------------------------------------------------------------------------------------------------------------------------------------

    public Map<String, Object> kpis(String plant, String sloc, LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give a period.");
        String loc = plant + "|" + sloc;
        Map<String, Long> confirmed = new TreeMap<>();
        Map<String, Long> minutes = new TreeMap<>();
        long picks = 0, shortPicks = 0;
        for (Doc t : store().list(RecordStore.Query.of(WmDocTypes.TASK).status("CONFIRMED").data("loc", loc).limit(50000))) {
            LocalDate done = LocalDate.ofInstant(t.updatedAt(), ZoneOffset.UTC);
            if (done.isBefore(from) || done.isAfter(to)) continue;
            String type = Data.str(t.data(), "taskType");
            confirmed.merge(type, 1L, Long::sum);
            minutes.merge(type, Duration.between(t.createdAt(), t.updatedAt()).toMinutes(), Long::sum);
            if ("PICK".equals(type)) { picks++; if (Data.lng(t.data(), "shortMilli") > 0) shortPicks++; }
        }
        Map<String, Long> avg = new TreeMap<>();
        confirmed.forEach((k, v) -> avg.put(k, minutes.getOrDefault(k, 0L) / Math.max(1, v)));
        long cap = 0, load = 0, used = 0, bins = 0, dwellDays = 0, dwellRows = 0;
        Instant now = Instant.now(clock);
        Map<String, Long> loadByBin = new LinkedHashMap<>();
        for (WarehouseService.BinStockRow r : wh.binStock(plant, sloc, null)) {
            if (!"STORAGE".equals(r.role())) continue;
            loadByBin.merge(r.bin(), r.qtyMilli(), Long::sum);
            if (r.since() != null && !r.since().isBlank()) { dwellDays += Duration.between(Instant.parse(r.since()), now).toDays(); dwellRows++; }
        }
        List<Map<String, Object>> util = new ArrayList<>();
        for (Doc b : wh.bins(plant, sloc)) {
            if (!"STORAGE".equals(wh.role(b)) || b.data().get("capacity") == null) continue;
            long c = Qty.milli(b.data(), "capacity");
            if (c <= 0) continue;
            long l = loadByBin.getOrDefault(Data.str(b.data(), "binCode"), 0L);
            cap += c; load += l; bins++; if (l > 0) used++;
            util.add(Data.mapOf("bin", Data.str(b.data(), "binCode"), "utilisationBp", l * 10000 / c));
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("plant", plant); r.put("storageLocation", sloc); r.put("from", from.toString()); r.put("to", to.toString());
        r.put("confirmedByType", confirmed); r.put("avgMinutesOpenToConfirm", avg); r.put("pickAccuracyBp", picks == 0 ? null : (picks - shortPicks) * 10000 / picks);
        r.put("binsWithCapacity", bins); r.put("binsInUse", used); r.put("utilisationBp", cap == 0 ? null : load * 10000 / cap); r.put("avgDwellDays", dwellRows == 0 ? null : dwellDays / dwellRows); r.put("bins", util);
        return r;
    }

    // ---- print ------------------------------------------------------------------------------------------------------------------------------------------

    private long seq(String plant, String sloc, String bin) { return wh.bin(plant, sloc, bin).map(WarehouseService::seqOf).orElse(Long.MAX_VALUE); }

    /** PICKLIST, PUTAWAYLIST (open tasks of the location, in bin sequence), TRANSFERORDER (one task), COUNTSHEET (bins due; blind leaves the book quantity out), BINLABELS (bins as labels; the code is printed between asterisks for a Code 39 font). */
    public byte[] print(String what, String plant, String sloc, String reference, boolean blind) {
        String k = what == null ? "" : what.toUpperCase(Locale.ROOT);
        String loc = plant + "|" + sloc;
        TablePdf pdf;
        List<List<String>> rows = new ArrayList<>();
        switch (k) {
            case "PICKLIST", "PUTAWAYLIST" -> {
                String type = "PICKLIST".equals(k) ? "PICK" : "PUTAWAY";
                List<Doc> tasks = new ArrayList<>();
                for (Doc t : store().list(RecordStore.Query.of(WmDocTypes.TASK).status("OPEN").data("loc", loc).limit(20000)))
                    if (type.equals(Data.str(t.data(), "taskType")) && (reference == null || reference.equals(Data.str(t.data(), "reference")))) tasks.add(t);
                tasks.sort(Comparator.comparingLong((Doc t) -> seq(plant, sloc, Data.str(t.data(), "PICK".equals(type) ? "fromBin" : "toBin"))).thenComparing(Doc::number));
                for (Doc t : tasks) rows.add(List.of(t.number(), s(Data.str(t.data(), "fromBin")), s(Data.str(t.data(), "toBin")), s(Data.str(t.data(), "material")), Qty.text(Qty.milli(t.data(), "qty")), s(Data.str(t.data(), "reference")), ""));
                pdf = new TablePdf(null, ("PICK".equals(type) ? "Pick list " : "Putaway list ") + plant + "/" + sloc, reference == null ? "All open tasks" : "Reference " + reference, "Open tasks " + tasks.size());
                pdf.table(List.of("Task", "From", "To", "Material", "Quantity", "Reference", "Done"), new double[] {2, 1.5, 1.5, 3, 1.5, 2, 1}, new boolean[] {false, false, false, false, true, false, false}, rows);
            }
            case "TRANSFERORDER" -> {
                Doc t = store().find(WmDocTypes.TASK, reference == null ? "" : reference).orElseThrow(() -> new PlatformException.NotFound("Task " + reference + " not found."));
                rows.add(List.of(t.number(), s(Data.str(t.data(), "taskType")), s(Data.str(t.data(), "fromBin")), s(Data.str(t.data(), "toBin")), s(Data.str(t.data(), "material")), Qty.text(Qty.milli(t.data(), "qty")), t.status()));
                pdf = new TablePdf(null, "Transfer order " + t.number(), Data.str(t.data(), "plant") + "/" + Data.str(t.data(), "storageLocation"), "Reference " + s(Data.str(t.data(), "reference")));
                pdf.table(List.of("Task", "Type", "From", "To", "Material", "Quantity", "Status"), new double[] {2, 1.5, 1.5, 1.5, 3, 1.5, 1.5}, new boolean[] {false, false, false, false, false, true, false}, rows);
            }
            case "COUNTSHEET" -> {
                for (Map<String, Object> due : countDue(plant, sloc)) {
                    String bin = s(due.get("bin"));
                    List<WarehouseService.BinStockRow> held = wh.binStock(plant, sloc, null).stream().filter(r -> r.bin().equals(bin)).toList();
                    if (held.isEmpty()) rows.add(List.of(bin, "", blind ? "" : "0", "", s(due.get("lastCounted"))));
                    for (WarehouseService.BinStockRow r : held) rows.add(List.of(bin, r.material(), blind ? "" : Qty.text(r.qtyMilli()), "", s(due.get("lastCounted"))));
                }
                pdf = new TablePdf(null, "Count sheet " + plant + "/" + sloc, blind ? "Blind count: the book quantity is not printed" : "With book quantity", "Bins " + rows.size());
                pdf.table(List.of("Bin", "Material", "Book", "Counted", "Last counted"), new double[] {2, 3, 1.5, 1.5, 3}, new boolean[] {false, false, true, true, false}, rows);
            }
            case "BINLABELS" -> {
                for (Doc b : wh.bins(plant, sloc)) rows.add(List.of("*" + Data.str(b.data(), "binCode") + "*", Data.str(b.data(), "binCode"), s(Data.str(b.data(), "storageType")), s(Data.str(b.data(), "sectionCode")), s(Data.str(b.data(), "aisle")) + "-" + s(Data.str(b.data(), "level")) + "-" + s(Data.str(b.data(), "position"))));
                pdf = new TablePdf(null, "Bin labels " + plant + "/" + sloc, "Print the first column in a Code 39 font", "Bins " + rows.size());
                pdf.table(List.of("Barcode", "Bin", "Type", "Section", "Aisle-level-position"), new double[] {3, 2, 1.5, 1.5, 3}, new boolean[] {false, false, false, false, false}, rows);
            }
            default -> throw new PlatformException.Invalid("Print PICKLIST, PUTAWAYLIST, TRANSFERORDER, COUNTSHEET or BINLABELS.");
        }
        return pdf.build();
    }
}
