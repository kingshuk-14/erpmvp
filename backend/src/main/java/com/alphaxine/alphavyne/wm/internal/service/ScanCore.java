package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.internal.config.WmModuleConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Barcode resolution and the session rules that need only the store (no document engine): what a scanned code is (GS1 element string, bare GTIN, internal label, RFID tag), session
 * validation, the cycle-count variance computed when a count session is closed, and which bins are due for counting. Applying scans to tasks is {@link ScanService}.
 */
@Service
public class ScanCore {
    /** A scanned item resolved to a material. {@code qtyMilli} is the quantity this scan stands for (units per scan times the count in the barcode, default 1). */
    public record Item(String material, long unitMilli, long count, String gtin14, String batch, String serial, String expiry, String how) {
        public long qtyMilli() { return Math.multiplyExact(unitMilli, count); }
        public static Item of(String material, long qtyMilli, String how) { return new Item(material, qtyMilli, 1, null, null, null, null, how); }
    }

    private final RecordStores stores;
    private final MasterDataDirectory master;
    private final WarehouseService wm;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;

    public ScanCore(RecordStores stores, MasterDataDirectory master, WarehouseService wm, ConfigApi config, AuditLog audit, Clock clock) {
        this.stores = stores; this.master = master; this.wm = wm; this.config = config; this.audit = audit; this.clock = clock;
    }

    RecordStore store() { return stores.of("wm"); }

    // ---- resolution -------------------------------------------------------------------------------------------------------------------

    /** Resolves a scanned barcode to a material. Throws Invalid with a reason a warehouse worker can act on. */
    public Item resolve(String code) {
        Gs1.Parsed p = Gs1.parse(code);
        if (!p.valid()) throw new PlatformException.Invalid(String.join(" ", p.errors()));
        if (p.sscc() != null && p.gtin14() == null) throw new PlatformException.Invalid("Pallet label (SSCC " + p.sscc() + ") scanned: pallet content registry is not built; scan the item barcodes.");
        String key = p.gtin14() != null ? p.gtin14() : p.ais().get("code");
        Doc map = lookup(key);
        long unit = 1000;
        String material;
        String how;
        if (map != null) {
            material = Data.str(map.data(), "material");
            if (map.data().get("unitQty") != null && Qty.milli(map.data(), "unitQty") > 0) unit = Qty.milli(map.data(), "unitQty");
            how = "barcode map";
        } else if (p.ais().get("code") != null && master.materialExists(key)) {
            material = key; how = "material number";
        } else {
            throw new PlatformException.Invalid("Barcode " + key + " is not in the barcode map and is not a material number. Add it under Warehouse configuration, Barcode map.");
        }
        if (!master.materialExists(material)) throw new PlatformException.Invalid("Barcode " + key + " maps to material " + material + ", which does not exist or is inactive.");
        long count = p.count() > 0 ? p.count() : 1;
        return new Item(material, unit, count, p.gtin14(), p.batch(), p.serial(), p.expiry(), how);
    }

    public Item resolveTag(String epc) {
        Sgtin96.Tag t = Sgtin96.decode(epc).orElseThrow(() -> new PlatformException.Invalid("Tag " + epc + " is not an SGTIN-96 EPC."));
        Item i = resolve(t.gtin14());
        return new Item(i.material(), i.unitMilli(), 1, t.gtin14(), null, t.serial(), null, "RFID " + i.how());
    }

    private Doc lookup(String key) {
        String k = key.matches("\\d{8,14}") ? Gs1.gtin14(key) : key;
        for (Doc d : store().list(RecordStore.Query.of("ref." + WmDocTypes.BARCODE_MAP).status("ACTIVE").limit(20000))) {
            String c = d.number();
            if ((c.matches("\\d{8,14}") ? Gs1.gtin14(c) : c).equalsIgnoreCase(k)) return d;
        }
        return null;
    }

    /** Bin code from a scanned label: "BIN:A-01-1", or the plain code. */
    public static String binCode(String scanned) {
        String s = scanned == null ? "" : scanned.trim().toUpperCase(java.util.Locale.ROOT);
        if (s.startsWith("BIN:")) s = s.substring(4);
        return s;
    }

    // ---- session rules --------------------------------------------------------------------------------------------------------------------

    public Doc beforeSaveSession(Doc d) {
        String sloc = Data.str(d.data(), "storageLocation");
        List<String> errors = new ArrayList<>();
        if (sloc == null || !sloc.matches("[A-Za-z0-9\\-]{1,10}")) errors.add("Storage location must be 1-10 characters: letters, digits and -.");
        else if (!wm.isManaged(Data.str(d.data(), "plant"), sloc)) errors.add("Storage location " + sloc + " has no storage bins: scanning needs a warehouse-managed location.");
        if (Data.bool(d.data(), "blind") && !"COUNT".equals(Data.str(d.data(), "process"))) errors.add("Only a count can be blind.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> list(Map<String, Object> data, String key) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (data.get(key) instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m) out.add(new LinkedHashMap<>((Map<String, Object>) m));
        return out;
    }

    public record Variance(String bin, String material, long bookMilli, long countedMilli, long diffMilli, long diffBp, String status) {}

    /** Closing a session: a count compares what was counted with the bin stock; the other processes summarise what was applied and refused. */
    public Doc onSessionTransition(Doc d, String action, Principal by) {
        if (!"close".equals(action)) return d;
        String process = Data.str(d.data(), "process");
        List<Map<String, Object>> events = list(d.data(), "events");
        long applied = events.stream().filter(e -> "APPLIED".equals(e.get("result"))).count(), rejected = events.stream().filter(e -> "REJECTED".equals(e.get("result"))).count();
        Doc out = d.put("appliedCount", applied).put("rejectedCount", rejected).put("closedBy", by.username()).put("closedAt", Instant.now(clock).toString());
        if (!"COUNT".equals(process)) return out;
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation");
        Map<String, Long> counted = new LinkedHashMap<>();
        Set<String> bins = new LinkedHashSet<>();
        for (Map<String, Object> c : list(d.data(), "counts")) { counted.put(c.get("bin") + "|" + c.get("material"), Data.lng(c, "countedMilli")); bins.add(String.valueOf(c.get("bin"))); }
        for (Object b : d.data().get("binsTouched") instanceof List<?> l ? l : List.of()) bins.add(String.valueOf(b));
        if (bins.isEmpty()) throw new PlatformException.Invalid("Nothing was counted: scan at least one bin before closing.");
        Map<String, Long> book = new LinkedHashMap<>();
        for (WarehouseService.BinStockRow r : wm.binStock(plant, sloc, null)) if (bins.contains(r.bin())) book.put(r.bin() + "|" + r.material(), r.qtyMilli());
        Set<String> keys = new LinkedHashSet<>(book.keySet());
        keys.addAll(counted.keySet());
        long tol = config.number(WmModuleConfig.Keys.COUNT_TOLERANCE_BP, null);
        List<Map<String, Object>> rows = new ArrayList<>();
        long recount = 0;
        for (String k : keys.stream().sorted().toList()) {
            String[] p = k.split("\\|", 2);
            long b = book.getOrDefault(k, 0L), c = counted.getOrDefault(k, 0L), diff = c - b;
            long bp = diff == 0 ? 0 : Math.abs(diff) * 10_000 / Math.max(1, b);
            String status = diff == 0 ? "MATCH" : bp > tol ? "RECOUNT_REQUIRED" : "WITHIN_TOLERANCE";
            if ("RECOUNT_REQUIRED".equals(status)) recount++;
            rows.add(new LinkedHashMap<>(Data.mapOf("bin", p[0], "material", p[1], "bookMilli", b, "countedMilli", c, "diffMilli", diff, "diffBp", bp, "status", status)));
        }
        audit.record(AuditEvent.of(by.username(), "wm", "COUNT_CLOSED", "WM_SCANSESSION", d.number()).withDetail(rows.size() + " lines, " + recount + " need a recount (nothing is posted; see approval A-222)"));
        return out.put("variances", rows).put("recountRequired", recount).put("countedBins", new ArrayList<>(bins));
    }

    /** Bins not counted within the configured interval, oldest first (never counted first). Only bins of closed count sessions count as counted. */
    public List<Map<String, Object>> dueBins(String plant, String sloc) {
        Map<String, Instant> last = lastCounted(plant, sloc);
        long interval = config.number(WmModuleConfig.Keys.COUNT_INTERVAL_DAYS, null);
        return dueBins(plant, sloc, last, b -> interval);
    }

    /** When each bin was last counted (closed count sessions only). */
    public Map<String, Instant> lastCounted(String plant, String sloc) {
        Map<String, Instant> last = new LinkedHashMap<>();
        for (Doc s : store().list(RecordStore.Query.of(WmDocTypes.SCANSESSION).status("CLOSED").limit(5000))) {
            if (!"COUNT".equals(Data.str(s.data(), "process")) || !plant.equals(Data.str(s.data(), "plant")) || !sloc.equals(Data.str(s.data(), "storageLocation"))) continue;
            if (s.data().get("countedBins") instanceof List<?> l) for (Object b : l) last.merge(String.valueOf(b), s.updatedAt(), (a, c) -> a.isAfter(c) ? a : c);
        }
        return last;
    }

    /** Bins not counted within the interval the function gives for the bin (days), oldest first. */
    public List<Map<String, Object>> dueBins(String plant, String sloc, Map<String, Instant> last, java.util.function.ToLongFunction<Doc> intervalOf) {
        Instant now = Instant.now(clock);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc b : wm.bins(plant, sloc)) {
            if (!"ACTIVE".equals(b.status()) || !wm.role(b).equals("STORAGE")) continue;
            String code = Data.str(b.data(), "binCode");
            Instant at = last.get(code);
            long days = at == null ? -1 : Duration.between(at, now).toDays();
            if (at == null || days >= intervalOf.applyAsLong(b)) out.add(new LinkedHashMap<>(Data.mapOf("bin", code, "lastCounted", at == null ? "" : at.toString(), "daysSince", days)));
        }
        out.sort(Comparator.comparingLong((Map<String, Object> m) -> Data.lng(m, "daysSince") < 0 ? Long.MAX_VALUE : Data.lng(m, "daysSince")).reversed().thenComparing(m -> String.valueOf(m.get("bin"))));
        return out;
    }
}
