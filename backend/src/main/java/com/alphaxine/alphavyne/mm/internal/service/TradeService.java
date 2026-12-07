package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmMaterialsDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmMaterialsConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Import / export documentation, configurable compliance checks and landed-cost tracking (MM-011). A shipment file records the transport and customs references as issued (not
 * validated), the documents received and the items with their value and declared local content. The compliance checks are configuration (kind, direction, parameter, severity); the
 * product contains no customs, duty or regulatory rule. Landed cost allocates entered costs (freight, insurance, duty as assessed...) over the shipment lines by value or quantity
 * and reports the landed unit cost per material; it does not change inventory valuation (see approval A-122).
 */
@Service
public class TradeService {
    private final RecordStores stores;
    private final ConfigApi config;

    public TradeService(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    private RecordStore store() { return stores.of("mm"); }

    public Doc shipmentBeforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        if ("IMPORT".equals(Data.str(d.data(), "direction")) && Data.str(d.data(), "vendor") == null) errors.add("An import file names the vendor.");
        for (Map<String, Object> l : Data.lines(d.data())) {
            if (Qty.milli(l, "qty") <= 0) errors.add("Line " + Data.lng(l, "lineNo") + ": quantity must be greater than zero.");
            if (l.get("localContentBp") != null && (Data.lng(l, "localContentBp") < 0 || Data.lng(l, "localContentBp") > 10_000)) errors.add("Line " + Data.lng(l, "lineNo") + ": local content is 0 to 10000 basis points.");
        }
        if (Data.lines(d.data()).isEmpty()) errors.add("A shipment file needs at least one item.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (m.get("documents") == null) m.put("documents", new ArrayList<>());
        long total = 0, weighted = 0, withLc = 0;
        for (Map<String, Object> l : Data.lines(d.data())) { total += Data.lng(l, "goodsValue"); if (l.get("localContentBp") != null) { weighted += Data.lng(l, "goodsValue") * Data.lng(l, "localContentBp"); withLc += Data.lng(l, "goodsValue"); } }
        m.put("goodsTotal", total);
        if (withLc > 0) m.put("localContentBp", Math.round((double) weighted / withLc));
        return d.withData(m).withAmount(total);
    }

    public Doc shipmentTransition(Doc d, String action, Map<String, Object> p, String by) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if ("document".equals(action)) {
            String type = Data.str(p, "type");
            Doc dt = store().find("ref." + MmMaterialsDocTypes.TRADE_DOC, type).orElse(null);
            String dir = dt == null ? null : Data.str(dt.data(), "direction");
            if (dir != null && !dir.equals(Data.str(d.data(), "direction"))) throw new PlatformException.Invalid("Document type " + type + " is for " + dir + " files.");
            List<Object> docs = new ArrayList<>(m.get("documents") instanceof List<?> x ? x : List.of());
            docs.add(Data.mapOf("type", type, "reference", Data.str(p, "reference"), "date", Data.str(p, "date"), "by", by));
            m.put("documents", docs);
            return d.withData(m);
        }
        if ("clear".equals(action)) {
            List<Map<String, Object>> results = checks(d);
            boolean blocked = results.stream().anyMatch(r -> "FAIL".equals(r.get("result")) && "BLOCK".equals(r.get("severity")));
            if (blocked && config.bool(MmMaterialsConfigKeys.TRADE_BLOCK, null)) {
                throw new PlatformException.Invalid(results.stream().filter(r -> "FAIL".equals(r.get("result")) && "BLOCK".equals(r.get("severity"))).map(r -> r.get("check") + ": " + r.get("detail")).toList());
            }
            m.put("clearedBy", by); m.put("checkResults", results);
            return d.withData(m);
        }
        return d;
    }

    /** Evaluates every active check that applies to the file's direction. */
    public List<Map<String, Object>> checks(Doc d) {
        String dir = Data.str(d.data(), "direction");
        String origin = Data.str(d.data(), "countryOfOrigin") == null ? "" : Data.str(d.data(), "countryOfOrigin").toUpperCase(Locale.ROOT);
        List<String> have = new ArrayList<>();
        if (d.data().get("documents") instanceof List<?> ds) for (Object o : ds) if (o instanceof Map<?, ?> mm) have.add(String.valueOf(mm.get("type")));
        List<Map<String, Object>> out = new ArrayList<>();
        List<Doc> defs = new ArrayList<>(store().list(RecordStore.Query.of("ref." + MmMaterialsDocTypes.TRADE_CHECK).status("ACTIVE").limit(1000)));
        defs.sort(java.util.Comparator.comparing(Doc::number));
        for (Doc c : defs) {
            String cd = Data.str(c.data(), "direction");
            if (cd != null && !cd.equals(dir)) continue;
            String kind = Data.str(c.data(), "kind"), par = Data.str(c.data(), "parameter");
            List<String> list = Arrays.stream(par.split(",")).map(s -> s.trim().toUpperCase(Locale.ROOT)).filter(s -> !s.isEmpty()).toList();
            boolean ok; String detail;
            switch (kind) {
                case "REQUIRED_DOCUMENT" -> { ok = have.stream().anyMatch(h -> h.equalsIgnoreCase(par.trim())); detail = ok ? "document " + par.trim() + " recorded" : "document " + par.trim() + " is missing"; }
                case "MIN_LOCAL_CONTENT_BP" -> {
                    long min = new BigDecimal(par.trim()).longValue();
                    Object lc = d.data().get("localContentBp");
                    ok = lc != null && Data.lng(d.data(), "localContentBp") >= min;
                    detail = lc == null ? "no local content declared (minimum " + min + " bp)" : "local content " + Data.lng(d.data(), "localContentBp") + " bp against minimum " + min + " bp";
                }
                case "MAX_SHIPMENT_VALUE" -> { long max = new BigDecimal(par.trim()).longValue(); ok = Data.lng(d.data(), "goodsTotal") <= max; detail = "value " + Data.lng(d.data(), "goodsTotal") + " against maximum " + max; }
                case "ALLOWED_ORIGINS" -> { ok = list.contains(origin); detail = "origin " + (origin.isEmpty() ? "(none)" : origin) + (ok ? " is allowed" : " is not in " + list); }
                default -> { ok = !list.contains(origin); detail = "origin " + (origin.isEmpty() ? "(none)" : origin) + (ok ? " is not blocked" : " is blocked"); }
            }
            out.add(Data.mapOf("check", c.number(), "name", Data.str(c.data(), "name"), "kind", kind, "severity", Data.str(c.data(), "severity"), "result", ok ? "PASS" : "FAIL", "detail", detail));
        }
        return out;
    }

    public List<Map<String, Object>> checks(String shipment) {
        return checks(store().find(MmMaterialsDocTypes.IMPSHIP, shipment).orElseThrow(() -> new PlatformException.NotFound("Shipment file " + shipment + " not found.")));
    }

    // ---- landed cost -------------------------------------------------------------------------------------------------------------------------

    public Doc landedBeforeSave(Doc d) {
        Doc ship = store().find(MmMaterialsDocTypes.IMPSHIP, Data.str(d.data(), "shipment")).orElseThrow(() -> new PlatformException.Invalid("Shipment file " + Data.str(d.data(), "shipment") + " does not exist."));
        List<String> errors = new ArrayList<>();
        if (!java.util.Objects.equals(ship.currency(), d.currency())) errors.add("The currency must be that of the shipment file (" + ship.currency() + ").");
        if ("CANCELLED".equals(ship.status())) errors.add("The shipment file is cancelled.");
        if (Data.lines(d.data()).isEmpty()) errors.add("List at least one cost.");
        for (Map<String, Object> l : Data.lines(d.data())) if (Data.lng(l, "amount") <= 0) errors.add("Cost " + Data.str(l, "costType") + ": the amount must be greater than zero.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        long total = 0;
        for (Map<String, Object> l : Data.lines(d.data())) total += Data.lng(l, "amount");
        return d.withAmount(total);
    }

    /** Largest-remainder split of {@code amount} over weights, so the parts add up exactly. */
    static long[] split(long amount, long[] w) {
        long sum = 0;
        for (long x : w) sum += x;
        long[] out = new long[w.length];
        if (sum <= 0) return out;
        long given = 0;
        long[] rem = new long[w.length];
        for (int i = 0; i < w.length; i++) { out[i] = amount * w[i] / sum; rem[i] = amount * w[i] % sum; given += out[i]; }
        for (long left = amount - given; left > 0; left--) {
            int best = 0;
            for (int i = 1; i < w.length; i++) if (rem[i] > rem[best]) best = i;
            out[best]++; rem[best] = -1;
        }
        return out;
    }

    public Doc landedTransition(Doc d, String action) {
        if (!"post".equals(action)) return d;
        Doc ship = store().find(MmMaterialsDocTypes.IMPSHIP, Data.str(d.data(), "shipment")).orElseThrow();
        List<Map<String, Object>> sl = Data.lines(ship.data());
        long[] w = new long[sl.size()];
        boolean byQty = "QUANTITY".equals(Data.str(d.data(), "basis"));
        for (int i = 0; i < w.length; i++) w[i] = byQty ? Qty.milli(sl.get(i), "qty") : Data.lng(sl.get(i), "goodsValue");
        if (java.util.Arrays.stream(w).sum() <= 0) throw new PlatformException.Invalid("The shipment lines carry no " + (byQty ? "quantity" : "value") + " to allocate over.");
        List<Map<String, Object>> alloc = new ArrayList<>();
        for (Map<String, Object> c : Data.lines(d.data())) {
            long[] parts = split(Data.lng(c, "amount"), w);
            for (int i = 0; i < parts.length; i++) alloc.add(Data.mapOf("shipmentLine", Data.lng(sl.get(i), "lineNo"), "material", Data.str(sl.get(i), "material"), "costType", Data.str(c, "costType").toUpperCase(Locale.ROOT), "amount", parts[i]));
        }
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("allocation", alloc);
        return d.withData(m);
    }

    /** Landed cost per shipment line: goods value plus the posted allocations, by cost type, and the unit cost. */
    public Map<String, Object> landedCost(String shipment) {
        Doc ship = store().find(MmMaterialsDocTypes.IMPSHIP, shipment).orElseThrow(() -> new PlatformException.NotFound("Shipment file " + shipment + " not found."));
        Map<Long, Map<String, Long>> byLine = new LinkedHashMap<>();
        List<String> docs = new ArrayList<>();
        for (Doc lc : store().list(RecordStore.Query.of(MmMaterialsDocTypes.LANDEDCOST).data("shipment", shipment).status("POSTED").limit(10000))) {
            docs.add(lc.number());
            if (lc.data().get("allocation") instanceof List<?> al) for (Object o : al) {
                @SuppressWarnings("unchecked") Map<String, Object> a = (Map<String, Object>) o;
                byLine.computeIfAbsent(Data.lng(a, "shipmentLine"), k -> new LinkedHashMap<>()).merge(Data.str(a, "costType"), Data.lng(a, "amount"), Long::sum);
            }
        }
        List<Map<String, Object>> lines = new ArrayList<>();
        long goods = 0, costs = 0;
        for (Map<String, Object> l : Data.lines(ship.data())) {
            Map<String, Long> by = byLine.getOrDefault(Data.lng(l, "lineNo"), Map.of());
            long extra = by.values().stream().mapToLong(Long::longValue).sum(), g = Data.lng(l, "goodsValue"), q = Qty.milli(l, "qty");
            goods += g; costs += extra;
            lines.add(Data.mapOf("line", Data.lng(l, "lineNo"), "material", Data.str(l, "material"), "qtyMilli", q, "goodsValue", g, "costs", new LinkedHashMap<>(by), "costTotal", extra, "landedValue", g + extra,
                    "landedUnitCost", q == 0 ? 0L : BigDecimal.valueOf(g + extra).multiply(BigDecimal.valueOf(1000)).divide(BigDecimal.valueOf(q), 0, java.math.RoundingMode.HALF_UP).longValue()));
        }
        return Data.mapOf("shipment", shipment, "currency", ship.currency(), "goodsValue", goods, "costTotal", costs, "landedValue", goods + costs, "uplift_bp", goods == 0 ? 0L : costs * 10_000 / goods, "documents", docs, "lines", lines);
    }
}
