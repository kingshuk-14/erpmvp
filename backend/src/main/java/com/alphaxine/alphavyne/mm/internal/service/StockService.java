package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.mm.internal.service.Tracking.Alloc;
import com.alphaxine.alphavyne.mm.internal.service.Tracking.Track;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.wm.api.WarehouseApi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Stock and valuation. Quantity per (material, plant, storage location) lives in STOCK records; value and price control per (material, plant) live on the
 * material valuation setup (MATPLANT): moving-average or standard price. Every movement writes an immutable material document (MATDOC). Callers (goods
 * receipt, movements) post the matching accounting through the PostingApi in the same transaction.
 */
@Service
public class StockService implements StockApi {
    public static final String STOCK = "STOCK", MATDOC = "MATDOC", MATDOC_RANGE = "MM_MATDOC", FIFOLAYER = "FIFOLAYER";

    private final RecordStores stores;
    private final NumberingApi numbering;
    private final ConfigApi config;
    private final AuditLog audit;
    private final WarehouseApi warehouse;
    private final Clock clock;
    final Tracking tracking;

    public StockService(RecordStores stores, NumberingApi numbering, ConfigApi config, AuditLog audit, WarehouseApi warehouse, Clock clock) {
        this.stores = stores;
        this.numbering = numbering;
        this.config = config;
        this.audit = audit;
        this.warehouse = warehouse;
        this.clock = clock;
        this.tracking = new Tracking(this::store, config, clock);
    }

    RecordStore store() { return stores.of("mm"); }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    static String valKey(String material, String plant) { return material + "|" + plant; }

    static String stockKey(String material, String plant, String sloc) { return material + "|" + plant + "|" + sloc; }

    // ---- valuation setup ------------------------------------------------------------------------------------------------------------------

    /** Validation and bookkeeping fields of a material valuation setup. Price control and standard price cannot change while stock exists. */
    Doc beforeSaveSetup(Doc d) {
        String material = Data.str(d.data(), "material"), plant = Data.str(d.data(), "plant");
        List<String> errors = new ArrayList<>();
        String key = valKey(material, plant);
        Doc existing = null;
        for (Doc o : store().list(RecordStore.Query.of(MmDocTypes.MATPLANT).data("key", key).limit(5))) {
            if (!o.number().equals(d.number())) errors.add("Material " + material + " already has a valuation setup for plant " + plant + " (" + o.number() + ").");
            else existing = o;
        }
        String control = Data.str(d.data(), "priceControl");
        String effective = control == null ? config.string(MmConfigKeys.PRICE_CONTROL, d.companyCode()) : control;
        if (!effective.equals("MOVING_AVERAGE") && !effective.equals("STANDARD") && !effective.equals("FIFO")) errors.add("The default price control (config " + MmConfigKeys.PRICE_CONTROL + ") is '" + effective + "'; it must be MOVING_AVERAGE, STANDARD or FIFO.");
        String trk = Data.str(d.data(), "tracking") == null ? "NONE" : Data.str(d.data(), "tracking");
        if (d.data().get("reorderPoint") != null && Qty.milli(d.data(), "reorderPoint") < 0) errors.add("The reorder point cannot be negative.");
        if (d.data().get("reorderQty") != null && Qty.milli(d.data(), "reorderQty") < 0) errors.add("The reorder quantity cannot be negative.");
        if (d.data().get("shelfLifeDays") != null && Data.lng(d.data(), "shelfLifeDays") < 0) errors.add("The shelf life cannot be negative.");
        if (d.data().get("shelfLifeDays") != null && Data.lng(d.data(), "shelfLifeDays") > 0 && !trk.equals("BATCH")) errors.add("A shelf life only applies to batch-managed materials.");
        long std = d.data().get("standardPrice") == null ? 0 : Data.lng(d.data(), "standardPrice");
        if ("STANDARD".equals(effective) && std <= 0) errors.add("A standard price is required for standard price control.");
        if (existing != null && Data.lng(existing.data(), "qtyMilli") != 0) {
            if (!trk.equals(Data.str(existing.data(), "tracking") == null ? "NONE" : Data.str(existing.data(), "tracking"))) errors.add("The traceability (batch or serial) cannot change while the material holds stock (" + Qty.text(Data.lng(existing.data(), "qtyMilli")) + ").");
            if (!effective.equals(Data.str(existing.data(), "effectiveControl")) || std != Data.lng(existing.data(), "standardPrice") && "STANDARD".equals(effective)) {
                errors.add("The price control or standard price cannot change while the material holds stock (" + Qty.text(Data.lng(existing.data(), "qtyMilli")) + "); a revaluation is needed (not built yet).");
            }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("key", key); m.put("effectiveControl", effective); m.put("tracking", trk);
        if (existing != null) { m.put("qtyMilli", existing.data().get("qtyMilli")); m.put("value", existing.data().get("value")); m.put("layerSeq", existing.data().get("layerSeq") == null ? 0L : existing.data().get("layerSeq")); }
        else { m.put("qtyMilli", 0L); m.put("value", 0L); m.put("layerSeq", 0L); }
        return d.withData(m);
    }

    public record Valuation(Doc doc, String number, String companyCode, String valuationClass, String control, long standardPrice, long qtyMilli, long value, String tracking, int shelfLifeDays, long layerSeq) {
        public long movingAveragePrice() { return qtyMilli == 0 ? 0 : BigDecimal.valueOf(value).multiply(BigDecimal.valueOf(1000)).divide(BigDecimal.valueOf(qtyMilli), 0, RoundingMode.HALF_UP).longValue(); }
    }

    private Valuation view(Doc d) {
        return new Valuation(d, d.number(), d.companyCode(), Data.str(d.data(), "valuationClass"), Data.str(d.data(), "effectiveControl"), d.data().get("standardPrice") == null ? 0 : Data.lng(d.data(), "standardPrice"),
                Data.lng(d.data(), "qtyMilli"), Data.lng(d.data(), "value"),
                Data.str(d.data(), "tracking") == null ? "NONE" : Data.str(d.data(), "tracking"), (int) Data.lng(d.data(), "shelfLifeDays"), Data.lng(d.data(), "layerSeq"));
    }

    /** The valuation setup, row-locked until the transaction ends. */
    Valuation valuationForUpdate(String material, String plant) {
        Doc d = store().list(RecordStore.Query.of(MmDocTypes.MATPLANT).data("key", valKey(material, plant)).limit(2)).stream().findFirst()
                .map(x -> store().findForUpdate(MmDocTypes.MATPLANT, x.number()).orElseThrow())
                .orElseThrow(() -> new PlatformException.Invalid("Material " + material + " has no valuation setup for plant " + plant + "; create one under Materials, Valuation setup."));
        return view(d);
    }

    public List<Valuation> valuations(String material, String plant) {
        List<Valuation> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(MmDocTypes.MATPLANT).limit(10000))) {
            if (material != null && !material.equals(Data.str(d.data(), "material"))) continue;
            if (plant != null && !plant.equals(Data.str(d.data(), "plant"))) continue;
            out.add(view(d));
        }
        out.sort(Comparator.comparing(v -> Data.str(v.doc().data(), "key")));
        return out;
    }

    private void saveValuation(Valuation v, long qtyMilli, long value, String actor) { saveValuation(v, qtyMilli, value, actor, null); }

    private void saveValuation(Valuation v, long qtyMilli, long value, String actor, Long layerSeq) {
        Map<String, Object> m = new LinkedHashMap<>(v.doc().data());
        m.put("qtyMilli", qtyMilli); m.put("value", value);
        if (layerSeq != null) m.put("layerSeq", layerSeq);
        Doc d = v.doc();
        if (!store().update(new Doc(d.id(), d.kind(), d.number(), d.companyCode(), d.status(), d.partnerId(), d.docDate(), d.currency(), d.amount(), m, d.createdBy(), d.createdAt(), actor, now(), d.version()))) {
            throw new PlatformException.Conflict("The valuation of " + Data.str(d.data(), "material") + " was changed concurrently; retry.");
        }
    }

    /**
     * Sets the price of the material in the plant (MM-066): a standard price takes the new standard, a moving-average material takes the value quantity x new price. Returns the change of inventory value in minor units
     * (negative = write-down); the caller posts it. FIFO materials are refused (their layers keep their own values). No quantity moves.
     */
    public long revalue(String material, String plant, long newUnitPrice, String source, String actor) {
        if (newUnitPrice < 0) throw new PlatformException.Invalid("The new price must not be negative.");
        Valuation v = valuationForUpdate(material, plant);
        if ("FIFO".equals(v.control())) throw new PlatformException.Invalid("Material " + material + " in plant " + plant + " is valued by FIFO layers; revalue it by a landed-cost or price-change document on the layers instead.");
        long newValue = Qty.value(v.qtyMilli(), newUnitPrice), delta = newValue - v.value();
        Map<String, Object> m = new LinkedHashMap<>(v.doc().data());
        if ("STANDARD".equals(v.control())) m.put("standardPrice", newUnitPrice);
        m.put("value", newValue);
        Doc d = v.doc();
        if (!store().update(new Doc(d.id(), d.kind(), d.number(), d.companyCode(), d.status(), d.partnerId(), d.docDate(), d.currency(), d.amount(), m, d.createdBy(), d.createdAt(), actor, now(), d.version())))
            throw new PlatformException.Conflict("The valuation of " + material + " was changed concurrently; retry.");
        matdoc("REVAL", source, material, plant, "-", 0, delta, actor, "price " + newUnitPrice);
        return delta;
    }

    /** Adds a value (landed cost) to the stock on hand of a moving-average material without moving quantity. Standard-price and FIFO materials are refused: the caller then books the amount to the variance. Returns true if added. */
    public boolean addValue(String material, String plant, long delta, String source, String actor) {
        Valuation v = valuationForUpdate(material, plant);
        if (!"MOVING_AVERAGE".equals(v.control()) || v.qtyMilli() <= 0 || v.value() + delta < 0) return false;
        saveValuation(v, v.qtyMilli(), v.value() + delta, actor);
        matdoc("REVAL", source, material, plant, "-", 0, delta, actor, "landed cost");
        return true;
    }

    // ---- stock rows -----------------------------------------------------------------------------------------------------------------------------

    private Doc stockRow(String material, String plant, String sloc) {
        return store().getOrCreateForUpdate(new Doc(0, STOCK, stockKey(material, plant, sloc), null, "ACTIVE", null, null, null, 0,
                Data.mapOf("material", material, "plant", plant, "storageLocation", sloc, "qtyMilli", 0L), "system", now(), "system", now(), 0));
    }

    public long onHand(String material, String plant, String sloc) {
        return store().find(STOCK, stockKey(material, plant, sloc)).map(r -> Data.lng(r.data(), "qtyMilli")).orElse(0L);
    }

    private void moveStock(String material, String plant, String sloc, long delta, String actor) {
        Doc r = stockRow(material, plant, sloc);
        long next = Data.lng(r.data(), "qtyMilli") + delta;
        if (next < 0 && !config.bool(MmConfigKeys.NEGATIVE, null)) {
            throw new PlatformException.Invalid("Stock of material " + material + " in " + plant + "/" + sloc + " is " + Qty.text(next - delta) + "; cannot take " + Qty.text(-delta) + " (negative stock is not allowed).");
        }
        Map<String, Object> m = new LinkedHashMap<>(r.data());
        m.put("qtyMilli", next);
        if (!store().update(new Doc(r.id(), r.kind(), r.number(), null, "ACTIVE", null, null, null, 0, m, r.createdBy(), r.createdAt(), actor, now(), r.version()))) {
            throw new PlatformException.Conflict("Stock of " + material + " was changed concurrently; retry.");
        }
    }

    public record StockRow(String material, String plant, String storageLocation, long qtyMilli, String valuationClass, String priceControl, long valuePlant, long qtyPlantMilli, long unitPrice, String tracking, long reservedPlantMilli, long availablePlantMilli) {}

    /** Stock per storage location with the plant-level valuation of its material. */
    public List<StockRow> overview(String material, String plant) {
        Map<String, Valuation> vals = new LinkedHashMap<>();
        for (Valuation v : valuations(material, plant)) vals.put(Data.str(v.doc().data(), "key"), v);
        List<StockRow> out = new ArrayList<>();
        for (Doc r : store().list(RecordStore.Query.of(STOCK).limit(50000))) {
            String m = Data.str(r.data(), "material"), p = Data.str(r.data(), "plant");
            if (material != null && !material.equals(m)) continue;
            if (plant != null && !plant.equals(p)) continue;
            Valuation v = vals.get(valKey(m, p));
            long q = Data.lng(r.data(), "qtyMilli");
            if (q == 0) continue;
            long price = v == null ? 0 : priceOf(v);
            long resvd = reservedMilli(m, p, null);
            out.add(new StockRow(m, p, Data.str(r.data(), "storageLocation"), q, v == null ? null : v.valuationClass(), v == null ? null : v.control(), v == null ? 0 : v.value(), v == null ? 0 : v.qtyMilli(), price, v == null ? "NONE" : v.tracking(), resvd, (v == null ? 0 : v.qtyMilli()) - resvd));
        }
        out.sort(Comparator.comparing(StockRow::material).thenComparing(StockRow::plant).thenComparing(StockRow::storageLocation));
        return out;
    }

    // ---- FIFO layers, reservations ----------------------------------------------------------------------------------------------------------------

    /** Price per base unit of the material now: standard price, the moving average, or the price of the oldest FIFO layer still holding stock. */
    public long priceOf(Valuation v) {
        if ("STANDARD".equals(v.control())) return v.standardPrice();
        if ("FIFO".equals(v.control())) {
            List<Doc> ls = layers(Data.str(v.doc().data(), "key"));
            return ls.isEmpty() ? 0 : unitOfLayer(ls.get(0));
        }
        return v.movingAveragePrice();
    }

    private static long unitOfLayer(Doc l) {
        return BigDecimal.valueOf(Data.lng(l.data(), "remainingValue")).multiply(BigDecimal.valueOf(1000)).divide(BigDecimal.valueOf(Data.lng(l.data(), "remainingMilli")), 0, RoundingMode.HALF_UP).longValue();
    }

    /** Layers of a material and plant that still hold stock, oldest first. */
    public List<Doc> layers(String key) {
        List<Doc> out = new ArrayList<>();
        for (Doc l : store().list(RecordStore.Query.of(FIFOLAYER).data("key", key).limit(100000))) if (Data.lng(l.data(), "remainingMilli") > 0) out.add(l);
        out.sort(Comparator.comparingLong(l -> Data.lng(l.data(), "seq")));
        return out;
    }

    private void addLayer(Valuation v, long qtyMilli, long value, String source, String actor, long newQty, long newValue) {
        long seq = v.layerSeq() + 1;
        String key = Data.str(v.doc().data(), "key");
        store().insert(new Doc(0, FIFOLAYER, key + "|" + String.format("%07d", seq), null, "ACTIVE", null, now().atZone(java.time.ZoneOffset.UTC).toLocalDate(), null, value,
                Data.mapOf("key", key, "material", Data.str(v.doc().data(), "material"), "plant", Data.str(v.doc().data(), "plant"), "seq", seq, "originalMilli", qtyMilli, "remainingMilli", qtyMilli,
                        "remainingValue", value, "source", source, "receivedOn", now().atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()), actor, now(), actor, now(), 0));
        saveValuation(v, newQty, newValue, actor, seq);
    }

    /** Consumes the oldest layers first; returns the value taken. A deficit (negative stock allowed) is valued at nothing. */
    private long consumeLayers(Valuation v, long qtyMilli, String actor) {
        long need = qtyMilli, value = 0;
        for (Doc l : layers(Data.str(v.doc().data(), "key"))) {
            if (need == 0) break;
            Doc locked = store().findForUpdate(FIFOLAYER, l.number()).orElseThrow();
            long rem = Data.lng(locked.data(), "remainingMilli"), remV = Data.lng(locked.data(), "remainingValue");
            long take = Math.min(need, rem);
            long tv = take == rem ? remV : BigDecimal.valueOf(remV).multiply(BigDecimal.valueOf(take)).divide(BigDecimal.valueOf(rem), 0, RoundingMode.HALF_UP).longValueExact();
            Map<String, Object> m = new LinkedHashMap<>(locked.data());
            m.put("remainingMilli", rem - take); m.put("remainingValue", remV - tv);
            if (!store().update(new Doc(locked.id(), locked.kind(), locked.number(), null, take == rem ? "CONSUMED" : "ACTIVE", null, locked.docDate(), null, locked.amount(), m, locked.createdBy(), locked.createdAt(), actor, now(), locked.version()))) {
                throw new PlatformException.Conflict("A FIFO layer of " + Data.str(m, "material") + " was changed concurrently; retry.");
            }
            value += tv; need -= take;
        }
        return value;
    }

    /** Takes back a receipt's layer; refused when part of it has already been issued. Returns nothing: the value is the layer's. */
    private void removeLayer(Valuation v, long qtyMilli, String source, String actor) {
        for (Doc l : store().list(RecordStore.Query.of(FIFOLAYER).data("key", Data.str(v.doc().data(), "key")).limit(100000))) {
            if (!source.equals(Data.str(l.data(), "source")) || Data.lng(l.data(), "originalMilli") != qtyMilli) continue;
            if (Data.lng(l.data(), "remainingMilli") != qtyMilli) throw new PlatformException.Invalid("Part of the receipt " + source + " of " + Data.str(l.data(), "material") + " has already been issued (FIFO); it cannot be reversed.");
            Doc locked = store().findForUpdate(FIFOLAYER, l.number()).orElseThrow();
            Map<String, Object> m = new LinkedHashMap<>(locked.data());
            m.put("remainingMilli", 0L); m.put("remainingValue", 0L);
            store().update(new Doc(locked.id(), locked.kind(), locked.number(), null, "REVERSED", null, locked.docDate(), null, locked.amount(), m, locked.createdBy(), locked.createdAt(), actor, now(), locked.version()));
            return;
        }
        throw new PlatformException.Invalid("The FIFO layer of receipt " + source + " was not found.");
    }

    /** Quantity of the material in the plant earmarked by open reservations (other than {@code except}). */
    public long reservedMilli(String material, String plant, String except) {
        long sum = 0;
        for (Doc r : store().list(RecordStore.Query.of(MmDocTypes.RESV).data("plant", plant).limit(100000))) {
            if (!r.status().equals("OPEN") && !r.status().equals("PARTIALLY_ISSUED")) continue;
            if (except != null && except.equals(r.number())) continue;
            for (Map<String, Object> l : Data.lines(r.data())) if (material.equals(Data.str(l, "material"))) sum += Math.max(0, Qty.milli(l, "qty") - Data.lng(l, "issuedMilli"));
        }
        return sum;
    }

    /** Quantity of the material in the plant that can be promised: stock minus open reservations minus stock in quality inspection or blocked. */
    public long atp(String material, String plant) { return available(material, plant) - reservedMilli(material, plant, null) - restrictedMilli(material, plant); }

    // ---- quality and blocked stock (MM-009) -----------------------------------------------------------------------------------------------------

    /** Storage location that holds stock in quality inspection (config {@code mm.stock.quality_sloc}, default QI). */
    public String qualitySloc() { String s = config.string(MmConfigKeys.QUALITY_SLOC, null); return s == null || s.isBlank() ? "QI" : s.trim(); }

    /** Storage location that holds blocked stock (config {@code mm.stock.blocked_sloc}, default BL). */
    public String blockedSloc() { String s = config.string(MmConfigKeys.BLOCKED_SLOC, null); return s == null || s.isBlank() ? "BL" : s.trim(); }

    /** Stock of the material in the plant that is in quality inspection or blocked, so neither promised nor issuable. */
    public long restrictedMilli(String material, String plant) { return onHand(material, plant, qualitySloc()) + onHand(material, plant, blockedSloc()) + onHand(material, plant, transitSloc()); }

    /** Storage location that holds goods in transit between warehouses (config {@code mm.stock.transit_sloc}, default TR); it belongs to the shipping plant until the goods are received. */
    public String transitSloc() { String s = config.string(MmConfigKeys.TRANSIT_SLOC, null); return s == null || s.isBlank() ? "TR" : s.trim(); }

    private void requireUnrestricted(String sloc, String what) {
        if (sloc.equals(qualitySloc())) throw new PlatformException.Invalid("Stock in " + sloc + " is in quality inspection and cannot be " + what + "; take the usage decision on its inspection lot first.");
        if (sloc.equals(transitSloc())) throw new PlatformException.Invalid("Stock in " + sloc + " is in transit on a stock transfer order and cannot be " + what + "; receive the transfer order first.");
        if (sloc.equals(blockedSloc())) throw new PlatformException.Invalid("Stock in " + sloc + " is blocked after a rejected inspection and cannot be " + what + "; move it to a return or scrap location first.");
    }

    /** Release or block of stock by a usage decision: the one transfer out of quality stock. */
    void moveFromQuality(String material, String plant, String to, long qtyMilli, String source, String actor, Track t) {
        transferCore(material, plant, qualitySloc(), to, qtyMilli, source, actor, t);
    }

    // ---- movements --------------------------------------------------------------------------------------------------------------------------------

    /** What a movement did to valuation: the class (account determination), the inventory value moved and, for receipts, the order value for GR/IR. */
    public record Moved(String valuationClass, String control, long inventoryValue, long referenceValue, List<Alloc> allocs) {
        public Moved(String valuationClass, String control, long inventoryValue, long referenceValue) { this(valuationClass, control, inventoryValue, referenceValue, List.of()); }
    }

    private void matdoc(String type, String source, String material, String plant, String sloc, long qtyMilli, long value, String actor, String note) {
        matdoc(type, source, material, plant, sloc, qtyMilli, value, actor, note, null);
    }

    private void matdoc(String type, String source, String material, String plant, String sloc, long qtyMilli, long value, String actor, String note, Alloc a) {
        Instant at = now();
        String number = numbering.next(MATDOC_RANGE, "*", 0);
        Map<String, Object> d = Data.mapOf("movementType", type, "source", source, "material", material, "plant", plant, "storageLocation", sloc, "qtyMilli", qtyMilli, "value", value, "note", note == null ? "" : note);
        if (a != null && a.batch() != null) { d.put("batch", a.batch()); if (a.expiry() != null) d.put("expiryDate", a.expiry()); }
        if (a != null && !a.serials().isEmpty()) d.put("serials", String.join(",", a.serials()));
        store().insert(new Doc(0, MATDOC, number, null, "POSTED", null, at.atZone(java.time.ZoneOffset.UTC).toLocalDate(), null, value, d, actor, at, actor, at, 0));
    }

    /** One material document per batch slice (or one for the whole quantity); the value is split in proportion, the last slice takes the rest. */
    private void matdocs(String type, String source, String material, String plant, String sloc, long qtyMilli, long value, String actor, String note, List<Alloc> allocs) {
        if (allocs == null || allocs.isEmpty()) { matdoc(type, source, material, plant, sloc, qtyMilli, value, actor, note); return; }
        long total = 0, valueLeft = value;
        for (Alloc x : allocs) total += x.qtyMilli();
        for (int i = 0; i < allocs.size(); i++) {
            Alloc x = allocs.get(i);
            long share = i == allocs.size() - 1 ? valueLeft : BigDecimal.valueOf(value).multiply(BigDecimal.valueOf(x.qtyMilli())).divide(BigDecimal.valueOf(total), 0, RoundingMode.HALF_UP).longValue();
            valueLeft -= share;
            matdoc(type, source, material, plant, sloc, Math.signum((double) qtyMilli) < 0 ? -x.qtyMilli() : x.qtyMilli(), share, actor, note, x);
        }
    }

    /** Goods receipt against a purchase order: stock + valuation. {@code orderValue} is quantity times the order price. */
    public Moved receive(String material, String plant, String sloc, long qtyMilli, long orderValue, String source, String actor) {
        return receive(material, plant, sloc, qtyMilli, orderValue, source, actor, Track.NONE);
    }

    public Moved receive(String material, String plant, String sloc, long qtyMilli, long orderValue, String source, String actor, Track t) {
        Valuation v = valuationForUpdate(material, plant);
        long inv = "STANDARD".equals(v.control()) ? Qty.value(qtyMilli, v.standardPrice()) : orderValue;
        List<Alloc> allocs = tracking.in(v.tracking(), material, plant, sloc, qtyMilli, t, v.shelfLifeDays(), source, actor);
        if ("FIFO".equals(v.control())) addLayer(v, qtyMilli, inv, source, actor, v.qtyMilli() + qtyMilli, v.value() + inv);
        else saveValuation(v, v.qtyMilli() + qtyMilli, v.value() + inv, actor);
        moveStock(material, plant, sloc, qtyMilli, actor);
        matdocs("GR_PO", source, material, plant, sloc, qtyMilli, inv, actor, null, allocs);
        if (warehouse.isManaged(plant, sloc)) warehouse.receive(plant, sloc, material, qtyMilli, source, actor);
        return new Moved(v.valuationClass(), v.control(), inv, orderValue, allocs);
    }

    /** Takes a goods receipt back: removes the quantity and the value it added. Refused if the stock is gone. */
    public void reverseReceipt(String material, String plant, String sloc, long qtyMilli, long inventoryValue, String source, String actor) {
        reverseReceipt(material, plant, sloc, qtyMilli, inventoryValue, source, actor, Track.NONE);
    }

    public void reverseReceipt(String material, String plant, String sloc, long qtyMilli, long inventoryValue, String source, String actor, Track t) {
        Valuation v = valuationForUpdate(material, plant);
        if (v.qtyMilli() < qtyMilli) throw new PlatformException.Invalid("Only " + Qty.text(v.qtyMilli()) + " of material " + material + " is left in plant " + plant + "; the receipt of " + Qty.text(qtyMilli) + " cannot be reversed.");
        if (onHand(material, plant, sloc) < qtyMilli) throw new PlatformException.Invalid("Only " + Qty.text(onHand(material, plant, sloc)) + " of material " + material + " is left in " + plant + "/" + sloc + "; the receipt of " + Qty.text(qtyMilli) + " cannot be reversed.");
        if (warehouse.isManaged(plant, sloc)) warehouse.reverseReceipt(plant, sloc, material, qtyMilli, source, actor);
        tracking.reverseIn(v.tracking(), material, plant, sloc, qtyMilli, t == null ? Track.NONE : t, source, actor);
        if ("FIFO".equals(v.control())) removeLayer(v, qtyMilli, source, actor);
        saveValuation(v, v.qtyMilli() - qtyMilli, v.value() - inventoryValue, actor);
        moveStock(material, plant, sloc, -qtyMilli, actor);
        matdoc("GR_PO_REVERSAL", source, material, plant, sloc, -qtyMilli, -inventoryValue, actor, null, t == null || t.empty() ? null : new Alloc(t.batch(), t.expiry(), qtyMilli, t.serials()));
    }

    /** Goods issue to a cost object at the current price (moving average, standard, or FIFO layers). The last unit takes the whole remaining value. */
    public Moved issueInternal(String material, String plant, String sloc, long qtyMilli, String source, String actor) {
        return issueInternal(material, plant, sloc, qtyMilli, source, actor, Track.NONE, null);
    }

    /** @param reservation the open reservation this issue consumes (its earmarked stock may be taken), or null. */
    public Moved issueInternal(String material, String plant, String sloc, long qtyMilli, String source, String actor, Track t, String reservation) {
        requireUnrestricted(sloc, "issued");
        Valuation v = valuationForUpdate(material, plant);
        boolean neg = config.bool(MmConfigKeys.NEGATIVE, null);
        if (v.qtyMilli() < qtyMilli && !neg) throw new PlatformException.Invalid("Plant " + plant + " holds only " + Qty.text(v.qtyMilli()) + " of material " + material + "; cannot issue " + Qty.text(qtyMilli) + ".");
        if (onHand(material, plant, sloc) < qtyMilli && !neg) throw new PlatformException.Invalid("Stock of material " + material + " in " + plant + "/" + sloc + " is " + Qty.text(onHand(material, plant, sloc)) + "; cannot take " + Qty.text(qtyMilli) + " (negative stock is not allowed).");
        if (!config.bool(MmConfigKeys.PROTECT_RESERVED, null)) {
            long others = reservedMilli(material, plant, reservation);
            if (v.qtyMilli() - others < qtyMilli) throw new PlatformException.Invalid("Material " + material + " in plant " + plant + ": " + Qty.text(v.qtyMilli()) + " in stock, " + Qty.text(others) + " reserved for other cost objects; only "
                    + Qty.text(Math.max(0, v.qtyMilli() - others)) + " can be issued" + (reservation == null ? "" : " besides " + reservation) + " (config " + MmConfigKeys.PROTECT_RESERVED + ").");
        }
        List<Alloc> allocs = tracking.out(v.tracking(), material, plant, sloc, qtyMilli, t, source, actor);
        long value;
        if ("STANDARD".equals(v.control())) value = Qty.value(qtyMilli, v.standardPrice());
        else if ("FIFO".equals(v.control())) value = consumeLayers(v, qtyMilli, actor);
        else if (v.qtyMilli() == qtyMilli) value = v.value();
        else value = BigDecimal.valueOf(v.value()).multiply(BigDecimal.valueOf(qtyMilli)).divide(BigDecimal.valueOf(v.qtyMilli()), 0, RoundingMode.HALF_UP).longValueExact();
        if (warehouse.isManaged(plant, sloc)) warehouse.issue(plant, sloc, material, qtyMilli, source, actor);
        moveStock(material, plant, sloc, -qtyMilli, actor);
        saveValuation(v, v.qtyMilli() - qtyMilli, v.value() - value, actor);
        matdocs("GI_COST_OBJECT", source, material, plant, sloc, -qtyMilli, -value, actor, null, allocs);
        return new Moved(v.valuationClass(), v.control(), value, value, allocs);
    }

    /** Initial stock or inventory count: the stock becomes {@code countedMilli}; the difference is valued at the current price (or {@code unitPrice} when there is none). Returns the signed value of the difference. */
    public Moved adjust(String material, String plant, String sloc, long countedMilli, long unitPrice, boolean initial, String source, String actor) {
        return adjust(material, plant, sloc, countedMilli, unitPrice, initial, source, actor, Track.NONE);
    }

    /** For a batch-managed material the counted quantity is that of the named batch; for a serial-managed material the serial numbers gained or lost are listed. */
    public Moved adjust(String material, String plant, String sloc, long countedMilli, long unitPrice, boolean initial, String source, String actor, Track track) {
        if (warehouse.isManaged(plant, sloc)) throw new PlatformException.Invalid("Storage location " + plant + "/" + sloc + " is managed by WM: counts and initial stock for bins are not built yet.");
        Valuation v = valuationForUpdate(material, plant);
        final Track t = track == null ? Track.NONE : track;
        long book = onHand(material, plant, sloc);
        if ("BATCH".equals(v.tracking())) {
            if (t.batch() == null) throw new PlatformException.Invalid("Material " + material + " is batch managed; name the batch that was counted.");
            book = tracking.batches(material, plant, true).stream().filter(b -> sloc.equals(Data.str(b.data(), "storageLocation")) && t.batch().equals(Data.str(b.data(), "batch"))).mapToLong(b -> Data.lng(b.data(), "qtyMilli")).sum();
        }
        long diff = countedMilli - book;
        if (diff == 0) throw new PlatformException.Invalid("Material " + material + ": the counted quantity equals the book quantity (" + Qty.text(book) + "); nothing to post.");
        long price = "STANDARD".equals(v.control()) ? v.standardPrice() : v.qtyMilli() > 0 ? 0 : unitPrice;
        long value;
        List<Alloc> allocs;
        if (diff > 0) {
            if ("STANDARD".equals(v.control())) value = Qty.value(diff, v.standardPrice());
            else if (v.qtyMilli() > 0 && !initial) value = BigDecimal.valueOf(v.value()).multiply(BigDecimal.valueOf(diff)).divide(BigDecimal.valueOf(v.qtyMilli()), 0, RoundingMode.HALF_UP).longValueExact();
            else value = Qty.value(diff, unitPrice);
            if (value <= 0) throw new PlatformException.Invalid("Material " + material + ": a unit value is needed to value a quantity gain.");
            allocs = tracking.in(v.tracking(), material, plant, sloc, diff, t, v.shelfLifeDays(), source, actor);
            if ("FIFO".equals(v.control())) addLayer(v, diff, value, source, actor, v.qtyMilli() + diff, v.value() + value);
            else saveValuation(v, v.qtyMilli() + diff, v.value() + value, actor);
        } else {
            long take = -diff;
            if (v.qtyMilli() < take) throw new PlatformException.Invalid("Plant " + plant + " holds only " + Qty.text(v.qtyMilli()) + " of material " + material + "; the count implies a loss of " + Qty.text(take) + ".");
            if ("SERIAL".equals(v.tracking()) && t.serials().isEmpty()) throw new PlatformException.Invalid("Material " + material + " is serial managed; list the serial numbers that are missing.");
            allocs = tracking.out(v.tracking(), material, plant, sloc, take, t, source, actor);
            if ("STANDARD".equals(v.control())) value = -Qty.value(take, v.standardPrice());
            else if ("FIFO".equals(v.control())) value = -consumeLayers(v, take, actor);
            else if (v.qtyMilli() == take) value = -v.value();
            else value = -BigDecimal.valueOf(v.value()).multiply(BigDecimal.valueOf(take)).divide(BigDecimal.valueOf(v.qtyMilli()), 0, RoundingMode.HALF_UP).longValueExact();
            saveValuation(v, v.qtyMilli() - take, v.value() + value, actor);
        }
        moveStock(material, plant, sloc, diff, actor);
        matdocs(initial ? "INITIAL_STOCK" : "STOCK_ADJUSTMENT", source, material, plant, sloc, diff, value, actor, null, allocs);
        return new Moved(v.valuationClass(), v.control(), value, price, allocs);
    }

    /** Moves stock between two storage locations of one plant (valuation does not change; no accounting). Batches keep their expiry, serial numbers follow. */
    public void transfer(String material, String plant, String from, String to, long qtyMilli, String source, String actor) {
        transfer(material, plant, from, to, qtyMilli, source, actor, Track.NONE);
    }

    public void transfer(String material, String plant, String from, String to, long qtyMilli, String source, String actor, Track t) {
        if (from.equals(qualitySloc())) requireUnrestricted(from, "transferred");
        transferCore(material, plant, from, to, qtyMilli, source, actor, t);
    }

    private void transferCore(String material, String plant, String from, String to, long qtyMilli, String source, String actor, Track t) { transferCore(material, plant, from, to, qtyMilli, source, actor, t, false); }

    /** @param order true for a stock transfer order: a WM-managed shipping location must have the goods staged in its issue bin, a WM-managed target gets put-away tasks. */
    private void transferCore(String material, String plant, String from, String to, long qtyMilli, String source, String actor, Track t, boolean order) {
        if (from.equals(to)) throw new PlatformException.Invalid("From and to storage location are the same.");
        if (!order && (warehouse.isManaged(plant, from) || warehouse.isManaged(plant, to))) throw new PlatformException.Invalid("A storage location of this transfer is managed by WM; move stock with transfer tasks.");
        if (order && warehouse.isManaged(plant, from)) warehouse.issue(plant, from, material, qtyMilli, source, actor);
        Valuation v = valuationForUpdate(material, plant);
        if (onHand(material, plant, from) < qtyMilli) throw new PlatformException.Invalid("Stock of material " + material + " in " + plant + "/" + from + " is " + Qty.text(onHand(material, plant, from)) + "; cannot take " + Qty.text(qtyMilli) + " (negative stock is not allowed).");
        List<Alloc> allocs = tracking.out(v.tracking(), material, plant, from, qtyMilli, t, source, actor);
        tracking.inAlloc(v.tracking(), material, plant, to, allocs, source, actor);
        moveStock(material, plant, from, -qtyMilli, actor);
        moveStock(material, plant, to, qtyMilli, actor);
        matdocs("TRANSFER_OUT", source, material, plant, from, -qtyMilli, 0, actor, "to " + to, allocs);
        matdocs("TRANSFER_IN", source, material, plant, to, qtyMilli, 0, actor, "from " + from, allocs);
        if (order && warehouse.isManaged(plant, to)) warehouse.receive(plant, to, material, qtyMilli, source, actor);
    }

    /** Stock transfer order, shipping side: the goods leave the storage location for the in-transit location of the same plant (valuation stays in the plant). */
    public void ship(String material, String plant, String from, long qtyMilli, String source, String actor, Track t) {
        requireUnrestricted(from, "shipped");
        transferCore(material, plant, from, transitSloc(), qtyMilli, source, actor, t, true);
    }

    /**
     * Stock transfer order, receiving side. Same plant: in transit to the target location. Another plant (same company): the goods leave the shipping plant
     * at the value they carry there and enter the receiving plant at that value, so no accounting entry is needed; this is refused unless valuation class,
     * price control, tracking and (at standard price) the standard price are the same in both plants, because a difference would need a posting.
     */
    public void receiveTransfer(String material, String fromPlant, String toPlant, String toSloc, long qtyMilli, String source, String actor, Track t) {
        String transit = transitSloc();
        if (fromPlant.equals(toPlant)) { transferCore(material, fromPlant, transit, toSloc, qtyMilli, source, actor, t, true); return; }
        Valuation s = valuationForUpdate(material, fromPlant), d = valuationForUpdate(material, toPlant);
        if (!java.util.Objects.equals(s.companyCode(), d.companyCode())) throw new PlatformException.Invalid("Material " + material + ": plants " + fromPlant + " and " + toPlant + " belong to different company codes; a transfer between companies is a sale and is not supported here.");
        if (!java.util.Objects.equals(s.valuationClass(), d.valuationClass()) || !s.control().equals(d.control()) || !java.util.Objects.equals(s.tracking(), d.tracking()))
            throw new PlatformException.Invalid("Material " + material + " is valued differently in plants " + fromPlant + " and " + toPlant + " (valuation class, price control or batch/serial tracking); align the valuation setup first.");
        if ("STANDARD".equals(s.control()) && s.standardPrice() != d.standardPrice()) throw new PlatformException.Invalid("Material " + material + " has different standard prices in plants " + fromPlant + " and " + toPlant + "; a transfer would create a price difference that needs a posting.");
        if (onHand(material, fromPlant, transit) < qtyMilli) throw new PlatformException.Invalid("Only " + Qty.text(onHand(material, fromPlant, transit)) + " of material " + material + " is in transit from plant " + fromPlant + "; cannot receive " + Qty.text(qtyMilli) + ".");
        long value;
        if ("STANDARD".equals(s.control())) value = Qty.value(qtyMilli, s.standardPrice());
        else if ("FIFO".equals(s.control())) value = consumeLayers(s, qtyMilli, actor);
        else if (s.qtyMilli() == qtyMilli) value = s.value();
        else value = BigDecimal.valueOf(s.value()).multiply(BigDecimal.valueOf(qtyMilli)).divide(BigDecimal.valueOf(s.qtyMilli()), 0, RoundingMode.HALF_UP).longValueExact();
        List<Alloc> allocs = tracking.out(s.tracking(), material, fromPlant, transit, qtyMilli, t, source, actor);
        moveStock(material, fromPlant, transit, -qtyMilli, actor);
        saveValuation(s, s.qtyMilli() - qtyMilli, s.value() - value, actor);
        matdocs("TRANSFER_PLANT_OUT", source, material, fromPlant, transit, -qtyMilli, -value, actor, "to " + toPlant + "/" + toSloc, allocs);
        tracking.inAlloc(d.tracking(), material, toPlant, toSloc, allocs, source, actor);
        if ("FIFO".equals(d.control())) addLayer(d, qtyMilli, value, source, actor, d.qtyMilli() + qtyMilli, d.value() + value);
        else saveValuation(d, d.qtyMilli() + qtyMilli, d.value() + value, actor);
        moveStock(material, toPlant, toSloc, qtyMilli, actor);
        matdocs("TRANSFER_PLANT_IN", source, material, toPlant, toSloc, qtyMilli, value, actor, "from " + fromPlant + "/" + transit, allocs);
        if (warehouse.isManaged(toPlant, toSloc)) warehouse.receive(toPlant, toSloc, material, qtyMilli, source, actor);
    }

    public List<Doc> history(String material, String plant, int limit) {
        List<Doc> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(MATDOC).limit(Math.max(1, limit)))) {
            if (material != null && !material.equals(Data.str(d.data(), "material"))) continue;
            if (plant != null && !plant.equals(Data.str(d.data(), "plant"))) continue;
            out.add(d);
        }
        return out;
    }

    void audit(String actor, String action, String id, String detail) { audit.record(AuditEvent.of(actor, "mm", action, "MM_STOCK", id).withDetail(detail)); }

    // ---- StockApi (other modules) -------------------------------------------------------------------------------------------------------------

    @Override public long available(String material, String plant) {
        return valuations(material, plant).stream().mapToLong(Valuation::qtyMilli).sum();
    }

    @Override public long availableIn(String material, String plant, String sloc) { return onHand(material, plant, sloc); }

    @Override public long availableToPromise(String material, String plant) { return atp(material, plant); }

    @Override public long unitPrice(String material, String plant) {
        return valuations(material, plant).stream().findFirst().map(this::priceOf).orElse(0L);
    }

    @Override public StockApi.Moved issue(String material, String plant, String sloc, long qtyMilli, String source, String actor) {
        Moved m = issueInternal(material, plant, sloc, qtyMilli, source, actor);
        return new StockApi.Moved(m.valuationClass(), m.control(), m.inventoryValue());
    }

    @Override public StockApi.Moved issue(String material, String plant, String sloc, long qtyMilli, String source, String actor, String reservation) {
        Moved m = issueInternal(material, plant, sloc, qtyMilli, source, actor, Track.NONE, reservation);
        return new StockApi.Moved(m.valuationClass(), m.control(), m.inventoryValue());
    }

    /** Receipts from other modules into a batch- or serial-managed material get the source document as batch, or source-1, source-2... as serial numbers. */
    @Override public StockApi.Moved receive(String material, String plant, String sloc, long qtyMilli, long value, String movementType, String source, String actor) {
        if (qtyMilli <= 0) throw new PlatformException.Invalid("Quantity must be greater than zero.");
        Valuation v = valuationForUpdate(material, plant);
        long inv = "STANDARD".equals(v.control()) ? Qty.value(qtyMilli, v.standardPrice()) : value;
        Track t = Track.NONE;
        if ("BATCH".equals(v.tracking())) t = new Track(source.replace(':', '-'), null, List.of());
        else if ("SERIAL".equals(v.tracking())) {
            long base = tracking.serials(material, null).size();
            List<String> sn = new ArrayList<>();
            for (long i = 1; i <= qtyMilli / 1000; i++) sn.add(source.replace(':', '-') + "-" + (base + i));
            t = new Track(null, null, sn);
        }
        List<Alloc> allocs = tracking.in(v.tracking(), material, plant, sloc, qtyMilli, t, v.shelfLifeDays(), source, actor);
        if ("FIFO".equals(v.control())) addLayer(v, qtyMilli, inv, source, actor, v.qtyMilli() + qtyMilli, v.value() + inv);
        else saveValuation(v, v.qtyMilli() + qtyMilli, v.value() + inv, actor);
        moveStock(material, plant, sloc, qtyMilli, actor);
        matdocs(movementType, source, material, plant, sloc, qtyMilli, inv, actor, null, allocs);
        if (warehouse.isManaged(plant, sloc)) warehouse.receive(plant, sloc, material, qtyMilli, source, actor);
        return new StockApi.Moved(v.valuationClass(), v.control(), inv);
    }
}
