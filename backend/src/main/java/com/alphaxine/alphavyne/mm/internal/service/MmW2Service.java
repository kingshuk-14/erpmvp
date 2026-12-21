package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW2;
import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * Wave W2 Materials rules: the physical inventory count (MM-056). Counting starts by freezing the book quantity of every line; a count that is posted after the stock moved is refused (recount); a difference above the tolerance
 * must be approved by someone other than the person who finished the count; the posted result is one STOCK_ADJUSTMENT movement of the lines that differ, so quantity, value and accounting are those of the existing movement.
 * Batch- and serial-managed materials and WM-managed locations are not counted here (the movement refuses them).
 */
@Service
public class MmW2Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final StockApi stock;
    private final com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory master;
    private final Supplier<DocEngine> engines;
    private java.util.List<com.alphaxine.alphavyne.mm.api.VendorPayables> payables = java.util.List.of();
    private java.util.List<com.alphaxine.alphavyne.mm.api.PlannedRequirements> planned = java.util.List.of();

    @Autowired(required = false)
    public void setPlanned(java.util.List<com.alphaxine.alphavyne.mm.api.PlannedRequirements> planned) { this.planned = planned; }
    private java.time.Clock clock = java.time.Clock.systemDefaultZone();

    @Autowired(required = false)
    public void setPayables(java.util.List<com.alphaxine.alphavyne.mm.api.VendorPayables> payables) { this.payables = payables; }

    @Autowired(required = false)
    public void setClock(java.time.Clock clock) { this.clock = clock; }

    @Autowired
    public MmW2Service(RecordStores stores, ConfigApi config, StockApi stock, com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory master, @Lazy DocEngine engine) { this(stores, config, stock, master, () -> engine); }

    public MmW2Service(RecordStores stores, ConfigApi config, StockApi stock, com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory master, Supplier<DocEngine> engines) { this.stores = stores; this.config = config; this.stock = stock; this.master = master; this.engines = engines; }

    private RecordStore mm() { return stores.of("mm"); }

    private static Map<String, Object> copy(Map<String, Object> m) { return new LinkedHashMap<>(m); }

    private void requireOn() { if (!config.bool(MmW2.CFG_COUNT, null)) throw new PlatformException.Conflict("Physical inventory counts are switched off (configuration " + MmW2.CFG_COUNT + ")."); }

    /** The quantity that counts for a line: the recount when there is one, else the first count; null when not counted yet. */
    static Long counted(Map<String, Object> l) {
        if (l.get("recountQty") != null) return Qty.milli(l, "recountQty");
        return l.get("countedQty") == null ? null : Qty.milli(l, "countedQty");
    }

    public Doc beforeSave(Doc d, boolean creating) {
        requireOn();
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) throw new PlatformException.Invalid("A count needs at least one material.");
        Set<String> seen = new HashSet<>();
        Map<String, Map<String, Object>> stored = new LinkedHashMap<>();
        if (!creating && d.number() != null) mm().find(MmW2.PHYSCOUNT, d.number()).ifPresent(o -> Data.lines(o.data()).forEach(l -> stored.put(Data.str(l, "material"), l)));
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> out = new ArrayList<>();
        boolean frozen = "COUNTING".equals(d.status());
        for (Map<String, Object> l : lines) {
            String m = Data.str(l, "material");
            if (!seen.add(m)) errors.add("Material " + m + " appears twice in this count.");
            Map<String, Object> c = copy(l);
            for (String k : new String[] {"countedQty", "recountQty"}) if (c.get(k) != null && Qty.milli(c, k) < 0) errors.add("Material " + m + ": a counted quantity cannot be negative.");
            if (frozen) {   // the frozen book quantity is not editable while counting
                Map<String, Object> o = stored.get(m);
                if (o == null) errors.add("Material " + m + " was not on the count when it started; start a new count for it.");
                else if (o.get("bookQty") != null) c.put("bookQty", o.get("bookQty")); else c.remove("bookQty");
            } else if (creating || "DRAFT".equals(d.status())) { c.remove("bookQty"); c.remove("diffQty"); c.remove("diffValue"); }
            out.add(c);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.put("lines", out);
    }

    public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) {
        return switch (action) {
            case "start" -> start(d);
            case "finish" -> finish(d, by);
            case "approve" -> approve(d, by);
            case "post" -> post(d, by);
            default -> d;
        };
    }

    private Doc start(Doc d) {
        requireOn();
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation");
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            Map<String, Object> c = copy(l);
            c.put("bookQty", Qty.of(stock.availableIn(Data.str(l, "material"), plant, sloc)));
            out.add(c);
        }
        return d.put("lines", out);
    }

    private Doc finish(Doc d, Principal by) {
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> out = new ArrayList<>();
        String plant = Data.str(d.data(), "plant");
        for (Map<String, Object> l : Data.lines(d.data())) {
            String m = Data.str(l, "material");
            Long q = counted(l);
            if (q == null) { errors.add("Material " + m + " has not been counted."); continue; }
            long diff = q - Qty.milli(l, "bookQty");
            Map<String, Object> c = copy(l);
            c.put("diffQty", Qty.of(diff));
            c.put("diffValue", diff == 0 ? 0L : Qty.value(diff, stock.unitPrice(m, plant) > 0 ? stock.unitPrice(m, plant) : l.get("unitPrice") == null ? 0 : Data.lng(l, "unitPrice")));
            out.add(c);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.put("lines", out).put("countedBy", by.username());
    }

    /** True when any line differs by more than the tolerance (basis points of the book quantity; a book of 0 counts every difference). */
    boolean aboveTolerance(Doc d) {
        long bp = config.number(MmW2.CFG_COUNT_TOLERANCE_BP, null);
        for (Map<String, Object> l : Data.lines(d.data())) {
            long diff = Math.abs(Qty.milli(l, "diffQty")), book = Qty.milli(l, "bookQty");
            if (diff == 0) continue;
            if (bp <= 0 || book == 0 || diff * 10_000 > book * bp) return true;
        }
        return false;
    }

    private Doc approve(Doc d, Principal by) {
        if (aboveTolerance(d) && !config.bool(MmW2.CFG_COUNT_SELF, null) && by.username().equals(Data.str(d.data(), "countedBy")))
            throw new PlatformException.Forbidden("A difference above the tolerance must be approved by someone other than the person who finished the count.");
        return d.put("approvedBy", by.username());
    }

    private Doc post(Doc d, Principal by) {
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation");
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            String m = Data.str(l, "material");
            if (stock.availableIn(m, plant, sloc) != Qty.milli(l, "bookQty")) throw new PlatformException.Conflict("Material " + m + ": the stock moved since counting started (book " + Qty.text(Qty.milli(l, "bookQty")) + ", now " + Qty.text(stock.availableIn(m, plant, sloc)) + "); ask for a recount.");
            if (Qty.milli(l, "diffQty") == 0) continue;
            Map<String, Object> ml = new LinkedHashMap<>();
            ml.put("material", m); ml.put("qty", Qty.of(counted(l)));
            if (l.get("unitPrice") != null) ml.put("unitPrice", l.get("unitPrice"));
            lines.add(ml);
        }
        if (lines.isEmpty()) return d.put("movement", null);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("movementType", "STOCK_ADJUSTMENT"); h.put("companyCode", d.companyCode()); h.put("plant", plant); h.put("storageLocation", sloc); h.put("docDate", Data.str(d.data(), "docDate")); h.put("currency", d.currency());
        DocEngine e = engines.get();
        Doc mv = e.create("mm", MmDocTypes.MOVE, h, lines, by);
        Doc posted = e.transition("mm", MmDocTypes.MOVE, mv.number(), "post", Map.of(), by);
        return d.put("movement", posted.number());
    }

    // ---- MM-084 MSME payment tracking ------------------------------------------------------------------------------------------------------------

    /** Open invoices of MSME-flagged vendors older than mm.msme.days, oldest first. Fails closed: switched off, no day count, or no Finance open-item source gives an error, never an empty list. */
    public Map<String, Object> msmeOverdue(String company, java.time.LocalDate asOf) {
        if (!config.bool(MmW2.CFG_MSME, null)) throw new PlatformException.Conflict("MSME payment tracking is switched off (configuration " + MmW2.CFG_MSME + ").");
        long days = config.number(MmW2.CFG_MSME_DAYS, null);
        if (days <= 0) throw new PlatformException.Conflict("Set the number of days (configuration " + MmW2.CFG_MSME_DAYS + ") before running the report; the product ships none.");
        var src = payables.stream().filter(com.alphaxine.alphavyne.mm.api.VendorPayables::available).findFirst().orElseThrow(() -> new PlatformException.Conflict("Finance does not supply vendor open items yet; the report cannot run."));
        java.util.Set<String> msme = new HashSet<>();
        for (Doc r : mm().list(RecordStore.Query.of("ref." + com.alphaxine.alphavyne.mm.api.MmW1.VENDOR_TAX).status("ACTIVE").limit(100_000))) if (Boolean.TRUE.equals(r.data().get("msmeRegistered"))) msme.add(r.number());
        List<Map<String, Object>> rows = new ArrayList<>();
        long total = 0;
        for (var it : src.openItems(company)) {
            if (!msme.contains(it.vendor()) || it.open() <= 0 || it.invoiceDate() == null) continue;
            long age = java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(it.invoiceDate()), asOf);
            if (age <= days) continue;
            total += it.open();
            rows.add(Data.mapOf("vendor", it.vendor(), "invoice", it.invoiceRef(), "invoiceDate", it.invoiceDate(), "dueDate", String.valueOf(it.dueDate()), "currency", it.currency(), "open", it.open(), "ageDays", age, "daysOver", age - days));
        }
        rows.sort((a, b) -> Long.compare((Long) b.get("ageDays"), (Long) a.get("ageDays")));
        return Data.mapOf("company", company, "asOf", asOf.toString(), "days", days, "count", rows.size(), "open", total, "rows", rows);
    }

    // ---- MM-004 order units --------------------------------------------------------------------------------------------------------------------------

    /** Adds baseQty and baseUom to every line whose unit differs from the material's base unit; refuses a line with no conversion. Does nothing while mm.uom.convert_orders is off. */
    public Doc convertPoLines(Doc d) {
        if (!config.bool(MmW2.CFG_UOM_CONVERT, null)) return d;
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> out = new ArrayList<>();
        int n = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            n++;
            Map<String, Object> c = copy(l);
            c.remove("baseQty"); c.remove("baseUom");
            String m = Data.str(l, "material"), uom = Data.str(l, "uom");
            String base = m == null ? null : master.materialBaseUom(m).orElse(null);
            if (m != null && uom != null && base != null && !base.equals(uom)) {
                Doc alt = null;
                for (Doc r : mm().list(RecordStore.Query.of("ref." + com.alphaxine.alphavyne.mm.api.MmW1.UOM_ALT).status("ACTIVE").limit(100_000)))
                    if (m.equals(Data.str(r.data(), "material")) && uom.equals(Data.str(r.data(), "altUom"))) { alt = r; break; }
                if (alt == null) { errors.add("Line " + n + ": material " + m + " has no conversion from " + uom + " to its base unit " + base + " (Admin Console, Alternative units)."); continue; }
                long num = Data.lng(alt.data(), "numerator"), den = Data.lng(alt.data(), "denominator");
                if (num <= 0 || den <= 0) { errors.add("Line " + n + ": the conversion of " + m + " is not valid."); continue; }
                long q = new java.math.BigDecimal(Qty.milli(l, "qty")).multiply(java.math.BigDecimal.valueOf(num)).divide(java.math.BigDecimal.valueOf(den), 0, java.math.RoundingMode.HALF_UP).longValueExact();
                c.put("baseQty", Qty.of(q)); c.put("baseUom", base);
            }
            out.add(c);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.put("lines", out);
    }

    // ---- MM-008 plant data checks ---------------------------------------------------------------------------------------------------------------

    /** The plant data of a material: stock limits must be consistent. Always on (the fields are optional). */
    public Doc matplantCheck(Doc d) {
        List<String> e = new ArrayList<>();
        Long min = d.data().get("minStock") == null ? null : Qty.milli(d.data(), "minStock"), max = d.data().get("maxStock") == null ? null : Qty.milli(d.data(), "maxStock"), safety = d.data().get("safetyStock") == null ? null : Qty.milli(d.data(), "safetyStock");
        if (min != null && min < 0 || max != null && max < 0 || safety != null && safety < 0) e.add("Stock quantities cannot be negative.");
        if (min != null && max != null && min > max) e.add("The minimum stock is above the maximum stock.");
        if (safety != null && max != null && safety > max) e.add("The safety stock is above the maximum stock.");
        if (d.data().get("plannedDeliveryDays") != null && Data.lng(d.data(), "plannedDeliveryDays") < 0) e.add("The planned delivery time cannot be negative.");
        if (!e.isEmpty()) throw new PlatformException.Invalid(e);
        return d;
    }

    // ---- MM-005 mass change ----------------------------------------------------------------------------------------------------------------------

    /** The declared fields of the plant data of a material (the stored record also carries system fields that an update must not send back). */
    public static Map<String, Object> plantHeader(Doc d) {
        java.util.Set<String> declared = new java.util.HashSet<>();
        for (var t : new MmDocTypes().docTypes()) if (MmDocTypes.MATPLANT.equals(t.kind())) t.fields().forEach(f -> declared.add(f.name()));
        Map<String, Object> h = new LinkedHashMap<>();
        d.data().forEach((k, v) -> { if (declared.contains(k)) h.put(k, v); });
        return h;
    }

    static final java.util.Set<String> MASS_FIELDS = java.util.Set.of("reorderPoint", "reorderQty", "safetyStock", "minStock", "maxStock", "mrpType", "lotSizeProcedure", "procurementType", "plannedDeliveryDays", "abcIndicator", "mrpController", "binLocation");

    /** Sets one field on the plant data of the listed materials (all of the plant when none are listed). With dryRun nothing is written; the answer lists what would change and what would be refused. */
    public Map<String, Object> massChange(String plant, String field, Object value, List<String> materials, boolean dryRun, Principal by) {
        if (!config.bool(MmW2.CFG_MASS_CHANGE, null)) throw new PlatformException.Conflict("Mass change is switched off (configuration " + MmW2.CFG_MASS_CHANGE + ").");
        if (!MASS_FIELDS.contains(field)) throw new PlatformException.Invalid("The field " + field + " cannot be mass changed; the fields are " + new java.util.TreeSet<>(MASS_FIELDS) + ".");
        List<Map<String, Object>> rows = new ArrayList<>();
        int changed = 0, refused = 0;
        for (Doc d : mm().list(RecordStore.Query.of(MmDocTypes.MATPLANT).data("plant", plant).limit(100_000))) {
            if (materials != null && !materials.isEmpty() && !materials.contains(Data.str(d.data(), "material"))) continue;
            Map<String, Object> h = plantHeader(d);
            Object before = h.get(field);
            h.put(field, value);
            String result = "OK";
            try {
                if (!dryRun) engines.get().update("mm", MmDocTypes.MATPLANT, d.number(), h, null, d.version(), by);
                else matplantCheck(d.withData(h));
                changed++;
            } catch (PlatformException e) { result = e.getMessage(); refused++; }
            rows.add(Data.mapOf("material", Data.str(d.data(), "material"), "before", before == null ? "" : String.valueOf(before), "after", String.valueOf(value), "result", result));
        }
        return Data.mapOf("plant", plant, "field", field, "dryRun", dryRun, "changed", changed, "refused", refused, "rows", rows);
    }

    // ---- MM-058 batch master and determination -----------------------------------------------------------------------------------------------

    public Doc batchSave(Doc d, boolean creating) {
        if (!config.bool(MmW2.CFG_BATCH_MASTER, null)) throw new PlatformException.Conflict("Batch master records are switched off (configuration " + MmW2.CFG_BATCH_MASTER + ").");
        String from = Data.str(d.data(), "manufacturedOn"), to = Data.str(d.data(), "expiryDate");
        if (from != null && to != null && java.time.LocalDate.parse(to).isBefore(java.time.LocalDate.parse(from))) throw new PlatformException.Invalid("The batch expires before it was made.");
        for (Doc o : mm().list(RecordStore.Query.of(MmW2.BATCH_MASTER).data("material", Data.str(d.data(), "material")).limit(10_000)))
            if (!o.number().equals(d.number()) && Data.str(d.data(), "batch").equals(Data.str(o.data(), "batch")) && Data.str(d.data(), "plant").equals(Data.str(o.data(), "plant"))) throw new PlatformException.Invalid("Batch " + Data.str(d.data(), "batch") + " of this material already exists in the plant (" + o.number() + ").");
        return d;
    }

    /** The unrestricted, unexpired batches of a material in a plant in the configured order (FEFO: earliest expiry first, batches without an expiry last; FIFO: oldest manufacture first). */
    public List<Map<String, Object>> determineBatches(String material, String plant, java.time.LocalDate on) {
        if (!config.bool(MmW2.CFG_BATCH_MASTER, null)) throw new PlatformException.Conflict("Batch master records are switched off (configuration " + MmW2.CFG_BATCH_MASTER + ").");
        boolean fifo = "FIFO".equalsIgnoreCase(config.string(MmW2.CFG_BATCH_RULE, null));
        List<Doc> ok = new ArrayList<>();
        for (Doc b : mm().list(RecordStore.Query.of(MmW2.BATCH_MASTER).status("UNRESTRICTED").data("material", material).limit(10_000))) {
            if (!plant.equals(Data.str(b.data(), "plant"))) continue;
            String exp = Data.str(b.data(), "expiryDate");
            if (exp != null && java.time.LocalDate.parse(exp).isBefore(on)) continue;
            ok.add(b);
        }
        String key = fifo ? "manufacturedOn" : "expiryDate";
        ok.sort(java.util.Comparator.comparing((Doc b) -> Data.str(b.data(), key) == null ? "9999-12-31" : Data.str(b.data(), key)).thenComparing(b -> Data.str(b.data(), "batch")));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc b : ok) rows.add(Data.mapOf("batch", Data.str(b.data(), "batch"), "master", b.number(), "expiryDate", String.valueOf(Data.str(b.data(), "expiryDate")), "manufacturedOn", String.valueOf(Data.str(b.data(), "manufacturedOn")), "onHand", stock.availableIn(material, plant, "0001")));
        return rows;
    }

    // ---- order save: one-time vendor limit, default tax code (MM-019, MM-042) then unit conversion (MM-004) ----------------------------------------

    public Doc poSave(Doc d) {
        Doc out = convertPoLines(d);
        String vendor = Data.str(out.data(), "vendor");
        Doc tax = vendor == null ? null : mm().find("ref." + com.alphaxine.alphavyne.mm.api.MmW1.VENDOR_TAX, vendor).filter(r -> "ACTIVE".equals(r.status())).orElse(null);
        long max = config.number(MmW2.CFG_ONETIME_MAX, null);
        if (tax != null && max > 0 && Boolean.TRUE.equals(tax.data().get("oneTime")) && out.amount() > max) throw new PlatformException.Invalid("Vendor " + vendor + " is a one-time vendor; an order to it is limited to " + max + " minor units (configuration " + MmW2.CFG_ONETIME_MAX + ").");
        String dflt = tax == null ? null : Data.str(tax.data(), "defaultTaxCode");
        if (dflt != null && config.bool(MmW2.CFG_PO_TAX_DEFAULT, null)) {
            List<Map<String, Object>> lines = new ArrayList<>();
            for (Map<String, Object> l : Data.lines(out.data())) { Map<String, Object> c = copy(l); if (Data.str(c, "taxCode") == null) c.put("taxCode", dflt); lines.add(c); }
            out = out.put("lines", lines);
        }
        return out;
    }

    // ---- MM-036 order schedule lines ------------------------------------------------------------------------------------------------------------------

    public Doc scheduleSave(Doc d) {
        if (!config.bool(MmW2.CFG_PO_SCHEDULE, null)) throw new PlatformException.Conflict("Order schedule lines are switched off (configuration " + MmW2.CFG_PO_SCHEDULE + ").");
        String po = Data.str(d.data(), "po");
        Doc order = mm().find(MmDocTypes.PO, po).orElseThrow(() -> new PlatformException.Invalid("Purchase order " + po + " does not exist."));
        for (Doc o : mm().list(RecordStore.Query.of(MmW2.PO_SCHEDULE).data("po", po).limit(100))) if (!o.number().equals(d.number()) && !"CANCELLED".equals(o.status())) throw new PlatformException.Conflict("Purchase order " + po + " already has schedule lines (" + o.number() + ").");
        Map<Long, Long> ordered = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(order.data())) ordered.put(Data.lng(l, "lineNo"), l.get("qtyMilli") != null ? Data.lng(l, "qtyMilli") : Qty.milli(l, "qty"));
        Map<Long, Long> sum = new LinkedHashMap<>();
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "poLine");
            if (!ordered.containsKey(no)) { errors.add("Order line " + no + " does not exist on " + po + "."); continue; }
            if (Qty.milli(l, "qty") <= 0) errors.add("Order line " + no + ": a schedule quantity must be more than zero.");
            sum.merge(no, Qty.milli(l, "qty"), Long::sum);
        }
        sum.forEach((no, q) -> { if (q > ordered.get(no)) errors.add("Order line " + no + ": the schedule lines add up to " + Qty.text(q) + ", more than the ordered " + Qty.text(ordered.get(no)) + "."); });
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    /** Schedule lines of confirmed schedules that are due by {@code asOf} and not yet received: the order's received quantity is allocated to its schedule lines oldest date first. */
    public Map<String, Object> scheduleOverdue(String company, java.time.LocalDate asOf) {
        if (!config.bool(MmW2.CFG_PO_SCHEDULE, null)) throw new PlatformException.Conflict("Order schedule lines are switched off (configuration " + MmW2.CFG_PO_SCHEDULE + ").");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc s : mm().list(RecordStore.Query.of(MmW2.PO_SCHEDULE).status("CONFIRMED").company(company).limit(100_000))) {
            Doc po = mm().find(MmDocTypes.PO, Data.str(s.data(), "po")).orElse(null);
            if (po == null) continue;
            Map<Long, Long> received = new LinkedHashMap<>();
            for (Map<String, Object> l : Data.lines(po.data())) received.put(Data.lng(l, "lineNo"), l.get("receivedMilli") == null ? 0L : Data.lng(l, "receivedMilli"));
            List<Map<String, Object>> lines = new ArrayList<>(Data.lines(s.data()));
            lines.sort(java.util.Comparator.comparing((Map<String, Object> l) -> Data.str(l, "dueDate")));
            for (Map<String, Object> l : lines) {
                long no = Data.lng(l, "poLine"), q = Qty.milli(l, "qty"), got = Math.min(q, received.getOrDefault(no, 0L));
                received.merge(no, -got, Long::sum);
                if (got < q && !java.time.LocalDate.parse(Data.str(l, "dueDate")).isAfter(asOf)) rows.add(Data.mapOf("po", Data.str(s.data(), "po"), "poLine", no, "vendor", String.valueOf(po.partnerId()), "dueDate", Data.str(l, "dueDate"), "open", Qty.of(q - got), "daysLate", java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(Data.str(l, "dueDate")), asOf)));
            }
        }
        rows.sort(java.util.Comparator.comparing((Map<String, Object> r) -> Data.str(r, "dueDate")));
        return Data.mapOf("company", company, "asOf", asOf.toString(), "count", rows.size(), "rows", rows);
    }

    // ---- MM-029 requisitions from planned requirements ----------------------------------------------------------------------------------------------

    /** Creates one draft requisition from the open planned requirements of a plant. A material whose lot-size procedure is FIXED or REORDER_QTY is rounded up to a multiple of its reorder quantity. Refuses to run without a planning source. */
    public Map<String, Object> planRequisitions(String company, String plant, String currency, Principal by) {
        if (!config.bool(MmW2.CFG_PLAN_PR, null)) throw new PlatformException.Conflict("Requisitions from planned requirements are switched off (configuration " + MmW2.CFG_PLAN_PR + ").");
        var src = planned.stream().filter(com.alphaxine.alphavyne.mm.api.PlannedRequirements::available).findFirst().orElseThrow(() -> new PlatformException.Conflict("Production planning does not supply planned requirements yet."));
        Map<String, long[]> byMaterial = new LinkedHashMap<>();
        Map<String, String> uoms = new LinkedHashMap<>(), dates = new LinkedHashMap<>();
        for (var p : src.open(plant)) {
            if (p.qtyMilli() <= 0) continue;
            Doc setup = mm().list(RecordStore.Query.of(MmDocTypes.MATPLANT).data("plant", plant).limit(100_000)).stream().filter(x -> p.material().equals(Data.str(x.data(), "material"))).findFirst().orElse(null);
            if (setup != null && "MAKE".equals(Data.str(setup.data(), "procurementType"))) continue;   // made in house: no purchase
            byMaterial.computeIfAbsent(p.material(), k -> new long[1])[0] += p.qtyMilli();
            uoms.putIfAbsent(p.material(), p.uom()); if (p.neededBy() != null) dates.merge(p.material(), p.neededBy(), (a, b) -> a.compareTo(b) <= 0 ? a : b);
        }
        List<Map<String, Object>> lines = new ArrayList<>();
        for (var e : byMaterial.entrySet()) {
            long q = e.getValue()[0];
            Doc setup = mm().list(RecordStore.Query.of(MmDocTypes.MATPLANT).data("plant", plant).limit(100_000)).stream().filter(x -> e.getKey().equals(Data.str(x.data(), "material"))).findFirst().orElse(null);
            String proc = setup == null ? null : Data.str(setup.data(), "lotSizeProcedure");
            long lot = setup == null || setup.data().get("reorderQty") == null ? 0 : Qty.milli(setup.data(), "reorderQty");
            if (lot > 0 && ("FIXED".equals(proc) || "REORDER_QTY".equals(proc))) q = ((q + lot - 1) / lot) * lot;
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("material", e.getKey()); l.put("qty", Qty.of(q)); l.put("uom", uoms.get(e.getKey()));
            if (dates.get(e.getKey()) != null) l.put("requiredDate", dates.get(e.getKey()));
            lines.add(l);
        }
        if (lines.isEmpty()) return Data.mapOf("requisition", null, "lines", 0);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", company); h.put("plant", plant); h.put("currency", currency); h.put("docDate", java.time.LocalDate.now().toString()); h.put("requester", by.username()); h.put("note", "From planned requirements of production planning");
        Doc pr = engines.get().create("mm", MmDocTypes.PR, h, lines, by);
        return Data.mapOf("requisition", pr.number(), "lines", lines.size());
    }
}
