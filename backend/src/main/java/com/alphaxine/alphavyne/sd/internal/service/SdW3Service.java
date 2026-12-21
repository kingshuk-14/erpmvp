package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.mm.api.SupplyForecast;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdW1;
import com.alphaxine.alphavyne.sd.api.SdW3;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * Wave W3 Sales rules: copy control (SD-023), availability checking groups (SD-041), the stock-shortage list (SD-042), packing (SD-049), batch and serial numbers on deliveries (SD-050), scheduling agreements (SD-027) and
 * variant configuration (SD-029). Each runs only while its switch is on; none posts to the ledger.
 */
@Service
public class SdW3Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Supplier<DocEngine> engines;
    private final Clock clock;
    private final StockApi stock;
    private final List<SupplyForecast> supply;
    private final AuditLog audit;

    @Autowired
    public SdW3Service(RecordStores stores, ConfigApi config, @Lazy DocEngine engine, Clock clock, StockApi stock, List<SupplyForecast> supply, AuditLog audit) { this(stores, config, () -> engine, clock, stock, supply, audit); }

    public SdW3Service(RecordStores stores, ConfigApi config, Supplier<DocEngine> engines, Clock clock, StockApi stock, List<SupplyForecast> supply, AuditLog audit) {
        this.stores = stores; this.config = config; this.engines = engines; this.clock = clock; this.stock = stock; this.supply = supply; this.audit = audit;
    }

    private RecordStore sd() { return stores.of("sd"); }

    private LocalDate today() { return LocalDate.now(clock); }

    private void requireOn(String key, String what) { if (!config.bool(key, null)) throw new PlatformException.Conflict(what + " is switched off (configuration " + key + ")."); }

    private Doc ref(String kind, String code) { return code == null ? null : sd().find("ref." + kind, code).filter(r -> "ACTIVE".equals(r.status())).orElse(null); }

    private static List<String> csv(String s) {
        List<String> out = new ArrayList<>();
        if (s != null) for (String p : s.split(",")) if (!p.isBlank()) out.add(p.trim());
        return out;
    }

    // ---- SD-023 copy control -----------------------------------------------------------------------------------------------------------------------

    private static final List<String> DEFAULT_HEADER = List.of("companyCode", "customer", "plant", "storageLocation", "currency", "paymentTerms", "note", "salesArea", "orderType"), DEFAULT_LINE = List.of("material", "uom", "text", "customerMaterial");

    private static String docKind(String k) { return switch (k) { case "QUOTATION" -> SdDocTypes.QUOTATION; case "ORDER" -> SdDocTypes.ORDER; case "SCHED_AGREEMENT" -> SdW3.SCHED_AGR; default -> throw new PlatformException.Invalid("Unknown document kind " + k + "."); }; }

    /** Makes the target document (a draft) from the source according to the copy control rule SOURCE-TARGET; {@code overrides} replaces or adds header fields (for example the storage location a quotation does not have). */
    public Map<String, Object> copy(String sourceKind, String number, String targetKind, Map<String, Object> overrides, Principal by) {
        requireOn(SdW3.CFG_COPY, "Copy control");
        Doc rule = ref(SdW3.COPY_CONTROL, sourceKind + "-" + targetKind);
        if (rule == null) throw new PlatformException.Invalid("No active copy control rule " + sourceKind + "-" + targetKind + "; load it in Reference data (Copy control) before copying.");
        Doc src = sd().find(docKind(sourceKind), number).orElseThrow(() -> new PlatformException.NotFound(sourceKind + " " + number + " does not exist."));
        List<String> allowed = csv(Data.str(rule.data(), "allowedStatus"));
        if (allowed.isEmpty() ? "CANCELLED".equals(src.status()) : !allowed.contains(src.status())) throw new PlatformException.Invalid(sourceKind + " " + number + " is " + src.status() + "; copy control " + rule.number() + " does not copy a document in that status.");
        long maxAge = rule.data().get("maxAgeDays") == null ? 0 : Data.lng(rule.data(), "maxAgeDays");
        if (maxAge > 0 && src.docDate() != null && ChronoUnit.DAYS.between(src.docDate(), today()) > maxAge) throw new PlatformException.Invalid(sourceKind + " " + number + " is older than " + maxAge + " days.");
        String ref = sourceKind + ":" + number;
        if (Data.bool(rule.data(), "onceOnly"))
            for (Doc t : sd().list(RecordStore.Query.of(docKind(targetKind)).limit(100_000)))
                if (ref.equals(Data.str(t.data(), "copiedFrom")) && !"CANCELLED".equals(t.status())) throw new PlatformException.Conflict(sourceKind + " " + number + " was already copied into " + t.number() + " (copy control " + rule.number() + " allows it once).");
        List<String> hf = csv(Data.str(rule.data(), "headerFields")), lf = csv(Data.str(rule.data(), "lineFields"));
        if (hf.isEmpty()) hf = DEFAULT_HEADER;
        if (lf.isEmpty()) lf = DEFAULT_LINE;
        Map<String, Object> header = new LinkedHashMap<>();
        for (String f : hf) if (src.data().get(f) != null) header.put(f, src.data().get(f));
        if (header.get("currency") == null && src.currency() != null) header.put("currency", src.currency());
        if (header.get("companyCode") == null && src.companyCode() != null) header.put("companyCode", src.companyCode());
        if (header.get("customer") == null && src.partnerId() != null) header.put("customer", src.partnerId());
        header.put("docDate", today().toString());
        header.put("copiedFrom", ref);
        if ("ORDER".equals(targetKind) && "QUOTATION".equals(sourceKind)) header.put("quotation", number);
        if ("ORDER".equals(targetKind) && "SCHED_AGREEMENT".equals(sourceKind) && Data.str(src.data(), "customerRef") != null) header.put("customerPO", Data.str(src.data(), "customerRef"));
        if (overrides != null) header.putAll(overrides);
        List<Map<String, Object>> lines = new ArrayList<>();
        boolean copyLines = rule.data().get("copyLines") == null || Data.bool(rule.data(), "copyLines"), reprice = "REPRICE".equals(Data.str(rule.data(), "priceMode")), open = "OPEN".equals(Data.str(rule.data(), "quantityMode"));
        if (copyLines) for (Map<String, Object> sl : Data.lines(src.data())) {
            if (Data.str(sl, "rejectionReason") != null || (sl.get("releasedOrder") != null && "SCHED_AGREEMENT".equals(sourceKind))) continue;
            long q = Qty.milli(sl, "qty");
            if (open && "ORDER".equals(sourceKind)) q = Data.lng(sl, "qtyMilli") - Data.lng(sl, "deliveredMilli");
            if (q <= 0) continue;
            Map<String, Object> nl = new LinkedHashMap<>();
            for (String f : lf) if (sl.get(f) != null) nl.put(f, sl.get(f));
            nl.put("qty", Qty.of(q));
            if (!reprice && sl.get("unitPrice") != null) nl.put("unitPrice", sl.get("unitPrice"));
            lines.add(nl);
        }
        if (copyLines && lines.isEmpty()) throw new PlatformException.Invalid(sourceKind + " " + number + " has no line to copy (rejected, fully delivered or already released lines are left out).");
        Doc made = engines.get().create(SdDocTypes.MODULE, docKind(targetKind), header, lines, by);
        audit.record(AuditEvent.of(by.username(), "sd", "COPY_CONTROL", docKind(targetKind), made.number()).withDetail("from " + ref + " by rule " + rule.number()));
        return Data.mapOf("source", ref, "target", made.number(), "targetKind", targetKind, "rule", rule.number(), "lines", lines.size());
    }

    // ---- SD-041 availability checking groups ---------------------------------------------------------------------------------------------------------

    /** The checking group of a material: its scope, whether other open orders count, the blocking override and the added days. */
    public record Group(String code, String scope, boolean others, String block, int leadDays) {}

    public Group group(String material, String company) {
        if (!config.bool(SdW3.CFG_ATP_GROUPS, company) || material == null) return null;
        Doc ms = ref(SdW1.MATSALES, material);
        Doc g = ms == null ? null : ref(SdW3.CHECK_GROUP, Data.str(ms.data(), "checkingGroup"));
        if (g == null) return null;
        return new Group(g.number(), Data.str(g.data(), "scope"), Data.bool(g.data(), "includeOtherOrders"), Data.str(g.data(), "blockOnShortage") == null ? "INHERIT" : Data.str(g.data(), "blockOnShortage"), g.data().get("leadDays") == null ? 0 : (int) Data.lng(g.data(), "leadDays"));
    }

    // ---- SD-042 stock-shortage list --------------------------------------------------------------------------------------------------------------------

    /** Open order lines against the free stock, earliest requested date first: what stock covers, what it does not, and the date open supply would cover the rest. */
    public Map<String, Object> shortage(String company, String plant) {
        record Need(Doc order, Map<String, Object> line, long open, LocalDate wanted) {}
        Map<String, List<Need>> byMat = new TreeMap<>();
        for (Doc o : sd().list(RecordStore.Query.of(SdDocTypes.ORDER).company(company).limit(100_000))) {
            if (!List.of("OPEN", "PARTIALLY_DELIVERED").contains(o.status()) || (plant != null && !plant.equals(Data.str(o.data(), "plant")))) continue;
            LocalDate wanted = Data.str(o.data(), "requestedDate") != null ? LocalDate.parse(Data.str(o.data(), "requestedDate")) : o.docDate();
            for (Map<String, Object> l : Data.lines(o.data())) {
                if (Data.str(l, "rejectionReason") != null) continue;
                long open = Data.lng(l, "qtyMilli") - Data.lng(l, "deliveredMilli");
                if (open > 0) byMat.computeIfAbsent(Data.str(o.data(), "plant") + "|" + Data.str(l, "material"), k -> new ArrayList<>()).add(new Need(o, l, open, wanted));
            }
        }
        List<Object> rows = new ArrayList<>();
        long shortLines = 0;
        for (var e : byMat.entrySet()) {
            String[] k = e.getKey().split("\\|", 2);
            List<Need> needs = e.getValue();
            needs.sort(Comparator.<Need, LocalDate>comparing(n -> n.wanted() == null ? LocalDate.MAX : n.wanted()).thenComparing(n -> n.order().number()).thenComparingLong(n -> Data.lng(n.line(), "lineNo")));
            long free = Math.max(0, stock.availableToPromise(k[1], k[0]));
            List<SupplyForecast.Receipt> receipts = new ArrayList<>();
            for (var f : supply) receipts.addAll(f.receipts(k[1], k[0]));
            receipts.sort(Comparator.comparing(SupplyForecast.Receipt::date));
            long shortSoFar = 0;
            for (Need n : needs) {
                long covered = Math.min(free, n.open());
                free -= covered;
                long miss = n.open() - covered;
                LocalDate cover = null;
                String status = "COVERED";
                if (miss > 0) {
                    shortSoFar += miss; shortLines++;
                    long run = 0;
                    for (var r : receipts) { run += r.qtyMilli(); if (run >= shortSoFar) { cover = r.date().isBefore(today()) ? today() : r.date(); break; } }
                    status = cover != null ? "COVERED_BY_SUPPLY" : "SHORT";
                    if (cover != null && n.wanted() != null && cover.isAfter(n.wanted())) status = "LATE";
                }
                rows.add(Data.mapOf("order", n.order().number(), "line", Data.lng(n.line(), "lineNo"), "customer", n.order().partnerId(), "plant", k[0], "material", k[1], "openMilli", n.open(), "coveredMilli", covered, "shortMilli", miss,
                        "wanted", n.wanted() == null ? null : n.wanted().toString(), "supplyDate", cover == null ? null : cover.toString(), "status", status));
            }
        }
        return Data.mapOf("rows", rows, "shortLines", shortLines, "note", "Stock is allocated to open lines by requested date; a proposal only: no confirmed quantity or date on an order is changed.");
    }

    // ---- SD-049 packing -------------------------------------------------------------------------------------------------------------------------------

    public Doc packingSave(Doc d) {
        requireOn(SdW3.CFG_PACKING, "Packing");
        Doc dl = sd().find(SdDocTypes.DELIVERY, Data.str(d.data(), "delivery")).orElseThrow(() -> new PlatformException.Invalid("Delivery " + Data.str(d.data(), "delivery") + " does not exist."));
        List<String> errors = new ArrayList<>();
        if ("CANCELLED".equals(dl.status()) || "REVERSED".equals(dl.status())) errors.add("Delivery " + dl.number() + " is " + dl.status() + "; nothing can be packed for it.");
        if (!dl.companyCode().equals(d.companyCode())) errors.add("The company code must match the delivery (" + dl.companyCode() + ").");
        Map<Long, Map<String, Object>> dll = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(dl.data())) dll.put(Data.lng(l, "soLine"), l);
        Map<Long, Long> packed = new LinkedHashMap<>();
        for (Doc other : sd().list(RecordStore.Query.of(SdW3.PACKING).limit(100_000)))
            if (!other.number().equals(d.number()) && dl.number().equals(Data.str(other.data(), "delivery")) && !"CANCELLED".equals(other.status()))
                for (Map<String, Object> l : Data.lines(other.data())) packed.merge(Data.lng(l, "dlLine"), Qty.milli(l, "qty"), Long::sum);
        Map<String, Long> hu = new LinkedHashMap<>();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "dlLine"), q = Qty.milli(l, "qty");
            Map<String, Object> x = dll.get(no);
            if (x == null) { errors.add("Delivery " + dl.number() + " has no line " + no + "."); continue; }
            if (q <= 0) errors.add("Handling unit " + Data.str(l, "huId") + ": the quantity must be greater than zero.");
            packed.merge(no, q, Long::sum);
            l.put("material", x.get("material")); l.put("qtyMilli", q);
            String pk = Data.str(l, "packaging");
            long gross = l.get("grossWeightG") == null ? 0 : Data.lng(l, "grossWeightG");
            if (pk != null) {
                Doc pm = ref(SdW3.PACKAGING, pk);
                if (pm == null) errors.add("Packaging material " + pk + " is not an active packaging material.");
                else {
                    long max = pm.data().get("maxGrossG") == null ? 0 : Data.lng(pm.data(), "maxGrossG");
                    if (max > 0 && gross > max) errors.add("Handling unit " + Data.str(l, "huId") + ": " + gross + " g is above the " + max + " g that " + pk + " takes.");
                    if (gross > 0 && gross < Data.lng(pm.data(), "tareG")) errors.add("Handling unit " + Data.str(l, "huId") + ": the gross weight is below the weight of the empty " + pk + ".");
                }
            }
            hu.merge(Data.str(l, "huId"), gross, Math::max);
            out.add(l);
        }
        for (var e : packed.entrySet()) { Map<String, Object> x = dll.get(e.getKey()); if (x != null && e.getValue() > Qty.milli(x, "qty")) errors.add("Delivery line " + e.getKey() + ": " + Qty.text(e.getValue()) + " packed exceeds the delivered " + Qty.text(Qty.milli(x, "qty")) + "."); }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        long total = 0;
        for (long g : hu.values()) total += g;
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", out); m.put("huCount", hu.size()); m.put("totalGrossG", total);
        return d.withData(m);
    }

    /** The checks that run before goods are issued: complete packing (while sd.packing.require_complete is on) and batch and serial numbers (while sd.tracking.enabled is on). */
    public void beforePostGi(Doc dl) {
        List<String> errors = new ArrayList<>();
        if (config.bool(SdW3.CFG_PACKING, dl.companyCode()) && config.bool(SdW3.CFG_PACKING_REQUIRED, dl.companyCode())) {
            Map<Long, Long> packed = new LinkedHashMap<>();
            for (Doc p : sd().list(RecordStore.Query.of(SdW3.PACKING).status("CLOSED").limit(100_000)))
                if (dl.number().equals(Data.str(p.data(), "delivery"))) for (Map<String, Object> l : Data.lines(p.data())) packed.merge(Data.lng(l, "dlLine"), Qty.milli(l, "qty"), Long::sum);
            for (Map<String, Object> l : Data.lines(dl.data())) if (packed.getOrDefault(Data.lng(l, "soLine"), 0L) < Qty.milli(l, "qty")) errors.add("Order line " + Data.lng(l, "soLine") + ": not fully packed (closed packing documents cover " + Qty.text(packed.getOrDefault(Data.lng(l, "soLine"), 0L)) + " of " + Qty.text(Qty.milli(l, "qty")) + ").");
        }
        errors.addAll(trackingProblems(dl));
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
    }

    /** The packing list of a delivery: its handling units and what is in them. */
    public Map<String, Object> packingList(String delivery) {
        List<Object> rows = new ArrayList<>();
        long gross = 0, units = 0;
        for (Doc p : sd().list(RecordStore.Query.of(SdW3.PACKING).limit(100_000))) {
            if (!delivery.equals(Data.str(p.data(), "delivery")) || "CANCELLED".equals(p.status())) continue;
            Set<String> seen = new LinkedHashSet<>();
            for (Map<String, Object> l : Data.lines(p.data())) {
                rows.add(Data.mapOf("packing", p.number(), "status", p.status(), "huId", Data.str(l, "huId"), "packaging", Data.str(l, "packaging"), "line", Data.lng(l, "dlLine"), "material", Data.str(l, "material"), "qtyMilli", Qty.milli(l, "qty"), "grossWeightG", l.get("grossWeightG")));
                if (seen.add(Data.str(l, "huId"))) { units++; gross += l.get("grossWeightG") == null ? 0 : Data.lng(l, "grossWeightG"); }
            }
        }
        return Data.mapOf("delivery", delivery, "rows", rows, "handlingUnits", units, "totalGrossG", gross);
    }

    // ---- SD-050 batch and serial numbers on deliveries ------------------------------------------------------------------------------------------

    static List<String> serialList(Map<String, Object> line) {
        List<String> out = new ArrayList<>();
        String s = Data.str(line, "serials");
        if (s != null) for (String p : s.split("[,;\\s]+")) if (!p.isBlank()) out.add(p.trim());
        return out;
    }

    /** Problems with the batch and serial numbers of a delivery; a serial number on another live delivery is also a problem. Empty while the switch is off. */
    public List<String> trackingProblems(Doc dl) {
        if (!config.bool(SdW3.CFG_TRACKING, dl.companyCode())) return List.of();
        List<String> errors = new ArrayList<>();
        Set<String> used = new LinkedHashSet<>();
        Map<String, Set<String>> elsewhere = null;
        for (Map<String, Object> l : Data.lines(dl.data())) {
            String mat = Data.str(l, "material");
            Doc t = ref(SdW3.TRACKING, mat);
            List<String> sn = serialList(l);
            String where = "Order line " + Data.lng(l, "soLine") + " (" + mat + "): ";
            long q = Qty.milli(l, "qty");
            if (t == null) { if (!sn.isEmpty()) errors.add(where + "serial numbers are named but " + mat + " is not serial-managed."); continue; }
            if (Data.bool(t.data(), "batchManaged") && Data.str(l, "batch") == null) errors.add(where + "a batch is required.");
            if (!Data.bool(t.data(), "batchManaged") && Data.str(l, "batch") != null) errors.add(where + "a batch is named but " + mat + " is not batch-managed.");
            if (Data.bool(t.data(), "serialManaged")) {
                if (q % 1000 != 0) errors.add(where + "a serial-managed material is delivered in whole units.");
                else if (sn.size() != q / 1000) errors.add(where + sn.size() + " serial numbers named for " + (q / 1000) + " units.");
                if (new LinkedHashSet<>(sn).size() != sn.size()) errors.add(where + "a serial number is named twice.");
                for (String s : sn) if (!used.add(mat + "/" + s)) errors.add(where + "serial number " + s + " is on another line of this delivery.");
                if (elsewhere == null) elsewhere = serialsOnOtherDeliveries(dl);
                for (String s : sn) if (elsewhere.getOrDefault(mat, Set.of()).contains(s)) errors.add(where + "serial number " + s + " is already on another delivery.");
            } else if (!sn.isEmpty()) errors.add(where + "serial numbers are named but " + mat + " is not serial-managed.");
        }
        return errors;
    }

    private Map<String, Set<String>> serialsOnOtherDeliveries(Doc dl) {
        Map<String, Set<String>> m = new LinkedHashMap<>();
        for (Doc o : sd().list(RecordStore.Query.of(SdDocTypes.DELIVERY).limit(100_000))) {
            if (o.number().equals(dl.number()) || !List.of("DRAFT", "PICKING", "POSTED").contains(o.status())) continue;
            for (Map<String, Object> l : Data.lines(o.data())) for (String s : serialList(l)) m.computeIfAbsent(Data.str(l, "material"), k -> new LinkedHashSet<>()).add(s);
        }
        return m;
    }

    /** Where a serial number went: the delivery lines that carry it. */
    public List<Object> serialTrace(String serial) {
        List<Object> out = new ArrayList<>();
        for (Doc o : sd().list(RecordStore.Query.of(SdDocTypes.DELIVERY).limit(100_000)))
            for (Map<String, Object> l : Data.lines(o.data())) if (serialList(l).contains(serial)) out.add(Data.mapOf("delivery", o.number(), "status", o.status(), "customer", o.partnerId(), "material", Data.str(l, "material"), "batch", Data.str(l, "batch"), "date", String.valueOf(o.docDate())));
        return out;
    }

    // ---- SD-027 scheduling agreements -------------------------------------------------------------------------------------------------------------

    public Doc schedAgrSave(Doc d) {
        requireOn(SdW3.CFG_SCHED_AGR, "Scheduling agreements");
        List<String> errors = new ArrayList<>();
        LocalDate from = LocalDate.parse(Data.str(d.data(), "validFrom")), to = LocalDate.parse(Data.str(d.data(), "validTo"));
        if (to.isBefore(from)) errors.add("Valid to is before valid from.");
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            LocalDate dt = LocalDate.parse(Data.str(l, "date"));
            if (dt.isBefore(from) || dt.isAfter(to)) errors.add("Line " + i + ": the date " + dt + " is outside the validity of the agreement.");
            if (Qty.milli(l, "qty") <= 0) errors.add("Line " + i + ": the quantity must be greater than zero.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    /** Makes one draft sales order for each delivery date among the schedule lines that are due and not yet released, and marks the lines. */
    public Doc schedAgrRelease(Doc sa, Map<String, Object> params, Principal by) {
        LocalDate asOf = Data.str(params, "asOf") == null ? today() : LocalDate.parse(Data.str(params, "asOf"));
        List<Map<String, Object>> lines = Data.lines(sa.data());
        TreeMap<LocalDate, List<Map<String, Object>>> due = new TreeMap<>();
        for (Map<String, Object> l : lines) {
            if (l.get("releasedOrder") != null) continue;
            LocalDate dt = LocalDate.parse(Data.str(l, "date"));
            if (!dt.isAfter(asOf)) due.computeIfAbsent(dt, k -> new ArrayList<>()).add(l);
        }
        if (due.isEmpty()) throw new PlatformException.Invalid("No schedule line of " + sa.number() + " is due on or before " + asOf + " and unreleased.");
        List<Object> made = new ArrayList<>();
        for (var e : due.entrySet()) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", sa.companyCode()); h.put("customer", sa.partnerId()); h.put("plant", Data.str(sa.data(), "plant")); h.put("storageLocation", Data.str(sa.data(), "storageLocation")); h.put("docDate", today().toString());
            h.put("currency", sa.currency()); h.put("requestedDate", e.getKey().toString()); h.put("copiedFrom", SdW3.SCHED_AGR + ":" + sa.number());
            if (Data.str(sa.data(), "customerRef") != null) h.put("customerPO", Data.str(sa.data(), "customerRef"));
            List<Map<String, Object>> ol = new ArrayList<>();
            for (Map<String, Object> l : e.getValue()) {
                Map<String, Object> n = new LinkedHashMap<>();
                n.put("material", l.get("material")); n.put("uom", l.get("uom")); n.put("qty", l.get("qty"));
                if (l.get("unitPrice") != null) n.put("unitPrice", l.get("unitPrice"));
                ol.add(n);
            }
            Doc order = engines.get().create(SdDocTypes.MODULE, SdDocTypes.ORDER, h, ol, by);
            for (Map<String, Object> l : e.getValue()) l.put("releasedOrder", order.number());
            made.add(order.number());
        }
        audit.record(AuditEvent.of(by.username(), "sd", "SCHED_AGREEMENT_RELEASED", SdW3.SCHED_AGR, sa.number()).withDetail("orders " + made));
        return sa.put("lines", lines).put("lastRelease", today().toString());
    }

    // ---- SD-029 variant configuration ------------------------------------------------------------------------------------------------------------

    static Map<String, String> parseSelection(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        if (s != null) for (String p : s.split(";")) { int i = p.indexOf('='); if (i > 0) m.put(p.substring(0, i).trim().toUpperCase(Locale.ROOT), p.substring(i + 1).trim().toUpperCase(Locale.ROOT)); }
        return m;
    }

    /** Checks a selection against the characteristics and rules of the material and returns its surcharge per unit; problems are added to {@code errors}. */
    public long checkConfiguration(String material, String selection, List<String> errors, String where) {
        List<Doc> chars = new ArrayList<>();
        for (Doc c : sd().list(RecordStore.Query.of("ref." + SdW3.VARIANT_CHAR).status("ACTIVE").limit(10_000))) if (material.equals(Data.str(c.data(), "material"))) chars.add(c);
        Map<String, String> sel = parseSelection(selection);
        if (chars.isEmpty()) { if (!sel.isEmpty()) errors.add(where + "material " + material + " has no configurable characteristics."); return 0; }
        long sur = 0;
        Set<String> known = new LinkedHashSet<>();
        for (Doc c : chars) {
            String name = Data.str(c.data(), "characteristic").toUpperCase(Locale.ROOT);
            known.add(name);
            Map<String, Long> values = new LinkedHashMap<>();
            for (String p : Data.str(c.data(), "values").split(",")) { int i = p.indexOf('='); String v = (i < 0 ? p : p.substring(0, i)).trim().toUpperCase(Locale.ROOT); if (!v.isEmpty()) values.put(v, i < 0 || p.substring(i + 1).isBlank() ? 0L : Long.parseLong(p.substring(i + 1).trim())); }
            String chosen = sel.get(name);
            if (chosen == null) { if (Data.bool(c.data(), "required")) errors.add(where + "choose a value for " + name + "."); continue; }
            if (!values.containsKey(chosen)) errors.add(where + chosen + " is not an allowed value of " + name + " (" + String.join(", ", values.keySet()) + ").");
            else sur += values.get(chosen);
        }
        for (String k : sel.keySet()) if (!known.contains(k)) errors.add(where + k + " is not a characteristic of " + material + ".");
        for (Doc r : sd().list(RecordStore.Query.of("ref." + SdW3.VARIANT_RULE).status("ACTIVE").limit(10_000))) {
            if (!material.equals(Data.str(r.data(), "material"))) continue;
            String ic = Data.str(r.data(), "ifCharacteristic").toUpperCase(Locale.ROOT), iv = Data.str(r.data(), "ifValue").toUpperCase(Locale.ROOT), tc = Data.str(r.data(), "thenCharacteristic").toUpperCase(Locale.ROOT), tv = Data.str(r.data(), "thenValue").toUpperCase(Locale.ROOT);
            if (!iv.equals(sel.get(ic))) continue;
            boolean excl = "EXCLUDES".equals(Data.str(r.data(), "effect"));
            if (excl && tv.equals(sel.get(tc))) errors.add(where + ic + "=" + iv + " cannot be combined with " + tc + "=" + tv + " (rule " + r.number() + ").");
            if (!excl && !tv.equals(sel.get(tc))) errors.add(where + ic + "=" + iv + " needs " + tc + "=" + tv + " (rule " + r.number() + ").");
        }
        return sur;
    }

    /** Checks the configuration of every line of a quotation or order; with sd.config.add_surcharge the surcharge is added to the unit price. Returns the change of the document total. */
    public long applyVariants(List<Map<String, Object>> lines, String company, List<String> errors) {
        if (!config.bool(SdW3.CFG_VARIANTS, company)) { for (Map<String, Object> l : lines) { l.remove("configSurcharge"); } return 0; }
        boolean add = config.bool(SdW3.CFG_VARIANT_PRICE, company);
        long delta = 0;
        for (Map<String, Object> l : lines) {
            String mat = Data.str(l, "material");
            if (mat == null) continue;
            long sur = checkConfiguration(mat, Data.str(l, "configuration"), errors, "Line " + Data.lng(l, "lineNo") + ": ");
            l.remove("configSurcharge");
            if (sur <= 0) continue;
            l.put("configSurcharge", sur);
            if (add) {
                long q = Qty.milli(l, "qty");
                l.put("unitPrice", Data.lng(l, "unitPrice") + sur);
                long extra = Qty.value(q, sur);
                if (l.get("lineValueExact") != null) l.put("lineValueExact", Data.lng(l, "lineValueExact") + extra);
                l.put("netAmount", Data.lng(l, "netAmount") + extra);
                delta += extra;
            }
        }
        return delta;
    }
}
