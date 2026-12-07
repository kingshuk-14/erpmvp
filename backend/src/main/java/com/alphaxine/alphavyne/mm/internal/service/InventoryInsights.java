package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Read-side reports and triggers of inventory: reorder proposals (and the requisitions they create), ageing and obsolescence, batch expiry, batch and serial trace. */
@Service
public class InventoryInsights {
    private final RecordStores stores;
    private final StockService stock;
    private final ConfigApi config;
    private final MasterDataDirectory master;
    private final DocEngine engine;
    private final Clock clock;

    public InventoryInsights(RecordStores stores, StockService stock, ConfigApi config, MasterDataDirectory master, DocEngine engine, Clock clock) {
        this.stores = stores;
        this.stock = stock;
        this.config = config;
        this.master = master;
        this.engine = engine;
        this.clock = clock;
    }

    RecordStore store() { return stores.of("mm"); }

    private LocalDate today() { return LocalDate.ofInstant(Instant.now(clock), ZoneOffset.UTC); }

    private long num(String key, long dflt) { long v = config.number(key, null); return v <= 0 ? dflt : v; }

    // ---- reorder --------------------------------------------------------------------------------------------------------------------------------

    private long openOrderMilli(String material, String plant) {
        long sum = 0;
        for (Doc po : store().list(RecordStore.Query.of(MmDocTypes.PO).data("plant", plant).limit(100000))) {
            if (!po.status().equals("RELEASED") && !po.status().equals("PARTIALLY_RECEIVED")) continue;
            for (Map<String, Object> l : Data.lines(po.data())) if (material.equals(Data.str(l, "material"))) sum += Math.max(0, Qty.milli(l, "qty") - Data.lng(l, "receivedMilli"));
        }
        return sum;
    }

    private long openRequisitionMilli(String material, String plant) {
        long sum = 0;
        for (Doc pr : store().list(RecordStore.Query.of(MmDocTypes.PR).data("plant", plant).limit(100000))) {
            if (!pr.status().equals("DRAFT") && !pr.status().equals("APPROVED")) continue;
            for (Map<String, Object> l : Data.lines(pr.data())) if (material.equals(Data.str(l, "material"))) sum += Qty.milli(l, "qty");
        }
        return sum;
    }

    /** Materials whose position (stock + open orders + open requisitions - reservations) is at or below the reorder point. */
    public List<Map<String, Object>> reorder(String plant, Principal by) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (StockService.Valuation v : stock.valuations(null, plant)) {
            long point = v.doc().data().get("reorderPoint") == null ? 0 : Qty.milli(v.doc().data(), "reorderPoint");
            if (point <= 0) continue;
            String m = Data.str(v.doc().data(), "material"), p = Data.str(v.doc().data(), "plant");
            if (!by.canAccess(Principal.SCOPE_PLANT, p)) continue;
            long qty = v.qtyMilli(), resv = stock.reservedMilli(m, p, null), po = openOrderMilli(m, p), pr = openRequisitionMilli(m, p), position = qty - resv + po + pr;
            if (position > point) continue;
            long fixed = v.doc().data().get("reorderQty") == null ? 0 : Qty.milli(v.doc().data(), "reorderQty");
            long suggest = Math.max(fixed, point - position);
            out.add(Data.mapOf("material", m, "plant", p, "companyCode", v.companyCode(), "stockMilli", qty, "reservedMilli", resv, "openOrderMilli", po, "openRequisitionMilli", pr, "positionMilli", position,
                    "reorderPointMilli", point, "reorderQtyMilli", fixed, "suggestedMilli", suggest, "unitPrice", stock.priceOf(v), "currency", Data.str(v.doc().data(), "currency")));
        }
        out.sort(Comparator.comparing((Map<String, Object> r) -> (String) r.get("plant")).thenComparing(r -> (String) r.get("material")));
        return out;
    }

    /** Creates one draft requisition per company and plant for the proposals (optionally only the named materials). Needs the create permission on requisitions. */
    public List<Doc> createRequisitions(String plant, List<String> materials, Principal by) {
        Map<String, List<Map<String, Object>>> byKey = new LinkedHashMap<>();
        for (Map<String, Object> r : reorder(plant, by)) {
            if (materials != null && !materials.isEmpty() && !materials.contains(r.get("material"))) continue;
            byKey.computeIfAbsent(r.get("companyCode") + "|" + r.get("plant") + "|" + r.get("currency"), k -> new ArrayList<>()).add(r);
        }
        if (byKey.isEmpty()) throw new PlatformException.Invalid("No material is at or below its reorder point" + (materials == null || materials.isEmpty() ? "." : " among the ones named."));
        List<Doc> made = new ArrayList<>();
        for (var e : byKey.entrySet()) {
            String[] k = e.getKey().split("\\|");
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", k[0]); h.put("plant", k[1]); h.put("currency", k[2]); h.put("docDate", today().toString()); h.put("requester", by.username()); h.put("note", "Created from the reorder proposals");
            List<Map<String, Object>> lines = new ArrayList<>();
            for (Map<String, Object> r : e.getValue()) {
                String uom = master.materialBaseUom((String) r.get("material")).orElseThrow(() -> new PlatformException.Invalid("Material " + r.get("material") + " has no base unit of measure."));
                Map<String, Object> l = new LinkedHashMap<>();
                l.put("material", r.get("material")); l.put("qty", Qty.of((Long) r.get("suggestedMilli"))); l.put("uom", uom);
                if ((Long) r.get("unitPrice") > 0) l.put("estimatedPrice", r.get("unitPrice"));
                lines.add(l);
            }
            made.add(engine.create("mm", MmDocTypes.PR, h, lines, by));
        }
        return made;
    }

    // ---- ageing, obsolescence, expiry -----------------------------------------------------------------------------------------------------------

    /** Stock value by days since the last movement of the material in the plant, with the obsolescence-prone list. */
    public Map<String, Object> ageing(String plant, Principal by) {
        long b1 = num(MmConfigKeys.AGE_1, 90), b2 = num(MmConfigKeys.AGE_2, 180), b3 = num(MmConfigKeys.AGE_3, 365), obsolete = num(MmConfigKeys.OBSOLETE_DAYS, 365);
        Map<String, LocalDate> last = new LinkedHashMap<>();
        for (Doc d : store().list(RecordStore.Query.of(StockService.MATDOC).limit(1_000_000))) {
            String k = Data.str(d.data(), "material") + "|" + Data.str(d.data(), "plant");
            if (d.docDate() != null && (last.get(k) == null || d.docDate().isAfter(last.get(k)))) last.put(k, d.docDate());
        }
        String[] names = {"0-" + b1 + " days", (b1 + 1) + "-" + b2 + " days", (b2 + 1) + "-" + b3 + " days", "over " + b3 + " days"};
        long[] values = new long[4];
        List<Map<String, Object>> rows = new ArrayList<>(), obs = new ArrayList<>();
        for (StockService.Valuation v : stock.valuations(null, plant)) {
            if (v.qtyMilli() <= 0) continue;
            String m = Data.str(v.doc().data(), "material"), p = Data.str(v.doc().data(), "plant");
            if (!by.canAccess(Principal.SCOPE_PLANT, p)) continue;
            LocalDate lm = last.get(m + "|" + p);
            long days = lm == null ? 0 : ChronoUnit.DAYS.between(lm, today());
            int bucket = days <= b1 ? 0 : days <= b2 ? 1 : days <= b3 ? 2 : 3;
            values[bucket] += v.value();
            Map<String, Object> row = Data.mapOf("material", m, "plant", p, "qtyMilli", v.qtyMilli(), "value", v.value(), "lastMovement", lm == null ? null : lm.toString(), "daysSinceMovement", days, "bucket", names[bucket], "obsolescenceProne", days >= obsolete);
            rows.add(row);
            if (days >= obsolete) obs.add(row);
        }
        List<Map<String, Object>> buckets = new ArrayList<>();
        for (int i = 0; i < 4; i++) buckets.add(Data.mapOf("bucket", names[i], "value", values[i]));
        long total = 0, obsValue = 0;
        for (long x : values) total += x;
        for (Map<String, Object> o : obs) obsValue += (Long) o.get("value");
        return Data.mapOf("asOf", today().toString(), "buckets", buckets, "totalValue", total, "obsolescenceDays", obsolete, "obsolescenceValue", obsValue, "rows", rows, "obsolete", obs);
    }

    /** Batches that expired or expire within the warning period. */
    public List<Map<String, Object>> expiring(String plant, Long withinDays, Principal by) {
        long warn = withinDays != null ? withinDays : num(MmConfigKeys.EXPIRY_WARN, 30);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc b : stock.tracking.batches(null, plant, false)) {
            String exp = Data.str(b.data(), "expiryDate");
            if (exp == null || !by.canAccess(Principal.SCOPE_PLANT, Data.str(b.data(), "plant"))) continue;
            long left = ChronoUnit.DAYS.between(today(), LocalDate.parse(exp));
            if (left > warn) continue;
            out.add(Data.mapOf("material", Data.str(b.data(), "material"), "plant", Data.str(b.data(), "plant"), "storageLocation", Data.str(b.data(), "storageLocation"), "batch", Data.str(b.data(), "batch"),
                    "qtyMilli", Data.lng(b.data(), "qtyMilli"), "expiryDate", exp, "daysLeft", left, "status", left < 0 ? "EXPIRED" : "EXPIRING"));
        }
        out.sort(Comparator.comparingLong(r -> (Long) r.get("daysLeft")));
        return out;
    }

    public List<Map<String, Object>> batches(String material, String plant, Principal by) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc b : stock.tracking.batches(material, plant, false)) if (by.canAccess(Principal.SCOPE_PLANT, String.valueOf(b.data().get("plant")))) out.add(b.data());
        return out;
    }

    public List<Map<String, Object>> serials(String material, String status, Principal by) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc s : stock.tracking.serials(material, status)) if (by.canAccess(Principal.SCOPE_PLANT, String.valueOf(s.data().get("plant")))) out.add(s.data());
        return out;
    }

    // ---- trace ----------------------------------------------------------------------------------------------------------------------------------

    /** Where a batch or serial number came from and went: the stock now, every material document, the receipt and its vendor. */
    public Map<String, Object> trace(String material, String batch, String serial, Principal by) {
        if (material == null) throw new PlatformException.Invalid("Name the material.");
        if (batch == null && serial == null) throw new PlatformException.Invalid("Name a batch or a serial number.");
        List<Map<String, Object>> moves = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(StockService.MATDOC).data("material", material).limit(1_000_000))) {
            boolean hit = batch != null ? batch.equals(Data.str(d.data(), "batch")) : java.util.Arrays.asList(String.valueOf(Data.str(d.data(), "serials")).split(",")).contains(serial);
            if (!hit || !by.canAccess(Principal.SCOPE_PLANT, Data.str(d.data(), "plant"))) continue;
            moves.add(Data.mapOf("document", d.number(), "date", d.docDate() == null ? null : d.docDate().toString(), "movementType", Data.str(d.data(), "movementType"), "source", Data.str(d.data(), "source"), "plant", Data.str(d.data(), "plant"),
                    "storageLocation", Data.str(d.data(), "storageLocation"), "qtyMilli", Data.lng(d.data(), "qtyMilli"), "value", Data.lng(d.data(), "value")));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("material", material); out.put("batch", batch); out.put("serial", serial);
        if (batch != null) {
            List<Map<String, Object>> rows = new ArrayList<>();
            for (Doc b : stock.tracking.batches(material, null, true)) if (batch.equals(Data.str(b.data(), "batch"))) rows.add(Data.mapOf("plant", Data.str(b.data(), "plant"), "storageLocation", Data.str(b.data(), "storageLocation"), "qtyMilli", Data.lng(b.data(), "qtyMilli"), "expiryDate", Data.str(b.data(), "expiryDate")));
            out.put("stock", rows);
        } else {
            Doc s = store().find(Tracking.SERIAL, Tracking.serialKey(material, serial)).orElseThrow(() -> new PlatformException.NotFound("Serial number " + serial + " of material " + material + " is unknown."));
            out.put("stock", Data.mapOf("status", Data.str(s.data(), "status"), "plant", Data.str(s.data(), "plant"), "storageLocation", Data.str(s.data(), "storageLocation"), "lastSource", Data.str(s.data(), "lastSource")));
        }
        out.put("movements", moves);
        for (Map<String, Object> m : moves) {
            String src = (String) m.get("source");
            if ("GR_PO".equals(m.get("movementType")) && src != null) {
                store().find(MmDocTypes.GR, src).ifPresent(gr -> out.put("origin", Data.mapOf("receipt", gr.number(), "purchaseOrder", Data.str(gr.data(), "po"), "vendor", Data.str(gr.data(), "vendor"), "deliveryNote", Data.str(gr.data(), "deliveryNote"))));
            }
        }
        return out;
    }
}
