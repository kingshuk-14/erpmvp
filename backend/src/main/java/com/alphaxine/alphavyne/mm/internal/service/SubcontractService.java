package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmMaterialsDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmMaterialsConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Subcontracting (MM-007). A subcontracting order names the finished sub-assembly, the service charge per unit and the components the job-worker is given per unit. Releasing it
 * creates an ordinary purchase order for the service charge (so receipt matching and invoice verification work as for any order). Components issued to the job-worker leave plant
 * stock and become stock at the vendor (work in process at the job-worker: GI_PRODUCTION with partner group SUBCON, so a customer can map it to its own account). Receiving the
 * sub-assembly consumes the components (standard requirement, or the actual figure given) and books the finished goods at consumed component value plus service charge
 * (GR_PRODUCTION for the components, GR_FOR_PO for the service charge against GR/IR); the vendor's service-charge invoice is the normal invoice on the purchase order.
 * Unused components are returned or written off at closing (PRODUCTION_VARIANCE). All postings go through the PostingApi in the caller's transaction.
 * Limits: the sub-assembly must not be standard-priced; receipts cannot be reversed; no scrap by-product.
 */
@Service
public class SubcontractService {
    private static final String SRC = "MM_SUBCON";
    private final RecordStores stores;
    private final StockService stock;
    private final PostingApi posting;
    private final PurchaseRules purchases;
    private final DocEngine engine;
    private final ConfigApi config;
    private final Clock clock;

    public SubcontractService(RecordStores stores, StockService stock, PostingApi posting, PurchaseRules purchases, DocEngine engine, ConfigApi config, Clock clock) {
        this.stores = stores; this.stock = stock; this.posting = posting; this.purchases = purchases; this.engine = engine; this.config = config; this.clock = clock;
    }

    private RecordStore store() { return stores.of("mm"); }

    private static long mul(long milli, long perUnitMilli) { return BigDecimal.valueOf(milli).multiply(BigDecimal.valueOf(perUnitMilli)).divide(BigDecimal.valueOf(1000), 0, RoundingMode.HALF_UP).longValueExact(); }

    private static long atVendor(Map<String, Object> l) { return Data.lng(l, "issuedMilli") - Data.lng(l, "consumedMilli") - Data.lng(l, "returnedMilli") - Data.lng(l, "writtenOffMilli"); }

    private static long vendorValue(Map<String, Object> l) { return Data.lng(l, "valueIssued") - Data.lng(l, "valueConsumed") - Data.lng(l, "valueReturned") - Data.lng(l, "valueWrittenOff"); }

    /** Value of {@code qty} of what is at the vendor: pro rata, the last unit takes the remainder. */
    private static long share(Map<String, Object> l, long qty) {
        long at = atVendor(l);
        return qty == at ? vendorValue(l) : BigDecimal.valueOf(vendorValue(l)).multiply(BigDecimal.valueOf(qty)).divide(BigDecimal.valueOf(at), 0, RoundingMode.HALF_UP).longValueExact();
    }

    // ---- release ---------------------------------------------------------------------------------------------------------------------------

    @Transactional
    public Doc release(String number, Principal by) {
        Doc s = engine.get("mm", MmMaterialsDocTypes.SUBCON, number, by);
        if (!"DRAFT".equals(s.status())) throw new PlatformException.Conflict("Subcontracting order " + number + " is " + s.status() + ".");
        String plant = Data.str(s.data(), "plant"), fg = Data.str(s.data(), "material");
        List<String> errors = new ArrayList<>();
        var fgv = stock.valuations(fg, plant);
        if (fgv.isEmpty()) errors.add("Sub-assembly " + fg + " has no valuation setup in plant " + plant + ".");
        else if ("STANDARD".equals(fgv.get(0).control())) errors.add("Sub-assembly " + fg + " is standard-priced; subcontracting books it at component value plus service charge, so use moving average or FIFO.");
        for (Map<String, Object> l : Data.lines(s.data())) if (stock.valuations(Data.str(l, "material"), plant).isEmpty()) errors.add("Component " + Data.str(l, "material") + " has no valuation setup in plant " + plant + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("material", fg); line.put("qty", s.data().get("qty")); line.put("uom", Data.str(s.data(), "uom")); line.put("unitPrice", Data.lng(s.data(), "servicePrice"));
        if (Data.str(s.data(), "deliveryDate") != null) line.put("deliveryDate", Data.str(s.data(), "deliveryDate"));
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", s.companyCode()); h.put("plant", plant); h.put("vendor", Data.str(s.data(), "vendor")); h.put("docDate", LocalDate.now(clock).toString()); h.put("currency", s.currency()); h.put("note", "Subcontracting " + number);
        Doc po = engine.create("mm", MmDocTypes.PO, h, List.of(line), by);
        store().update(store().find(MmDocTypes.PO, po.number()).orElseThrow().put("subcontract", number));
        engine.transition("mm", MmDocTypes.PO, po.number(), "release", Map.of(), by);
        Doc out = engine.transition("mm", MmMaterialsDocTypes.SUBCON, number, "release", Map.of("po", po.number()), by);
        engine.follow(out, "MM_PO", po.number(), s.companyCode(), by.username());
        return out;
    }

    // ---- components to the job-worker -----------------------------------------------------------------------------------------------------

    private Doc open(String number) {
        Doc s = store().findForUpdate(MmMaterialsDocTypes.SUBCON, number).orElseThrow(() -> new PlatformException.NotFound("Subcontracting order " + number + " not found."));
        if (!List.of("RELEASED", "PARTIALLY_RECEIVED", "RECEIVED").contains(s.status())) throw new PlatformException.Conflict("Subcontracting order " + number + " is " + s.status() + "; it must be released and not closed.");
        return s;
    }

    private static Map<String, Object> comp(List<Map<String, Object>> lines, String material) {
        return lines.stream().filter(l -> material.equals(Data.str(l, "material"))).findFirst().orElseThrow(() -> new PlatformException.Invalid("Material " + material + " is not a component of this order."));
    }

    private Doc save(Doc s, Map<String, Object> data, String status) {
        Doc n = new Doc(s.id(), s.kind(), s.number(), s.companyCode(), status == null ? s.status() : status, s.partnerId(), s.docDate(), s.currency(), s.amount(), data, s.createdBy(), s.createdAt(), s.updatedBy(), s.updatedAt(), s.version());
        if (!store().update(n)) throw new PlatformException.Conflict("Changed by someone else; reload and retry.");
        return store().find(s.kind(), s.number()).orElseThrow();
    }

    private void post(Doc s, String event, String key, long amount, String cls, String memo, String sourceSuffix, Map<String, Object> m, Principal by, String dimMaterial) {
        if (amount == 0) return;
        PostingRequest.Item item = new PostingRequest.Item(key, Math.abs(amount), Map.of("materialGroup", cls == null ? "*" : cls, "partnerGroup", "SUBCON"), memo);
        posting.post(new PostingRequest(event, s.companyCode(), LocalDate.now(clock), s.currency(), "mm", SRC, s.number() + "/" + sourceSuffix, null, memo, s.number(), Map.of("plant", Data.str(s.data(), "plant")), List.of(item),
                List.of(new DocumentRef("MM_SUBCON", s.number())), by.username()));
    }

    private int seq(Map<String, Object> m, String key) { long n = Data.lng(m, key) + 1; m.put(key, n); return (int) n; }

    /** Issues components to the job-worker. Lines: material, qty, storageLocation (optional batch / serials). */
    @Transactional
    public Doc issue(String number, List<Map<String, Object>> in, Principal by) {
        Doc s = open(number);
        if (in == null || in.isEmpty()) throw new PlatformException.Invalid("Name the components to issue.");
        String plant = Data.str(s.data(), "plant");
        Map<String, Object> m = new LinkedHashMap<>(s.data());
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(s.data())) lines.add(new LinkedHashMap<>(l));
        long tol = config.number(MmMaterialsConfigKeys.SUBCON_OVERISSUE, s.companyCode());
        long ordered = Qty.milli(s.data(), "qty");
        Map<String, Long> byClass = new LinkedHashMap<>();
        for (Map<String, Object> x : in) {
            String mat = Data.str(x, "material"), sloc = Data.str(x, "storageLocation");
            Map<String, Object> c = comp(lines, mat);
            long qty = Qty.milli(x, "qty");
            if (qty <= 0) throw new PlatformException.Invalid("Component " + mat + ": quantity must be greater than zero.");
            if (sloc == null) throw new PlatformException.Invalid("Component " + mat + ": name the storage location it is taken from.");
            long need = mul(ordered, Data.lng(c, "qtyPerUnitMilli")), allowed = need + need * tol / 10_000;
            if (Data.lng(c, "issuedMilli") + qty > allowed) throw new PlatformException.Invalid("Component " + mat + ": the order needs " + Qty.text(need) + ", " + Qty.text(Data.lng(c, "issuedMilli")) + " is already at the job-worker; issuing " + Qty.text(qty) + " more exceeds it (config " + MmMaterialsConfigKeys.SUBCON_OVERISSUE + ").");
            StockService.Moved mv = stock.issueInternal(mat, plant, sloc, qty, number, by.username(), Tracking.Track.of(x), null);
            c.put("issuedMilli", Data.lng(c, "issuedMilli") + qty); c.put("valueIssued", Data.lng(c, "valueIssued") + mv.inventoryValue());
            byClass.merge(mv.valuationClass(), mv.inventoryValue(), Long::sum);
        }
        int n = seq(m, "issueSeq");
        int i = 0;
        for (var e : byClass.entrySet()) post(s, BusinessEvents.GI_PRODUCTION, "VALUE", e.getValue(), e.getKey(), "Components to job-worker " + number, "GI" + n + "-" + (++i), m, by, null);
        m.put("lines", lines);
        return save(s, m, null);
    }

    /** Takes unused components back from the job-worker into stock. */
    @Transactional
    public Doc returnComponents(String number, String material, Object qtyIn, String sloc, Principal by) {
        Doc s = open(number);
        Map<String, Object> m = new LinkedHashMap<>(s.data());
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(s.data())) lines.add(new LinkedHashMap<>(l));
        Map<String, Object> c = comp(lines, material);
        long qty = Qty.milli(qtyIn);
        if (qty <= 0 || qty > atVendor(c)) throw new PlatformException.Invalid("Only " + Qty.text(atVendor(c)) + " of " + material + " is at the job-worker.");
        if (sloc == null || sloc.isBlank()) throw new PlatformException.Invalid("Name the storage location the goods return to.");
        long value = share(c, qty);
        StockService.Moved mv = stock.receive(material, Data.str(s.data(), "plant"), sloc, qty, value, number + "/RET", by.username());
        int n = seq(m, "returnSeq");
        post(s, BusinessEvents.GR_PRODUCTION, "VALUE", mv.inventoryValue(), mv.valuationClass(), "Components returned from job-worker " + number, "RET" + n, m, by, null);
        long diff = value - mv.inventoryValue();
        if (diff != 0) post(s, BusinessEvents.PRODUCTION_VARIANCE, diff > 0 ? "VAR_DR" : "VAR_CR", diff, null, "Return price difference " + number, "RETV" + n, m, by, null);
        c.put("returnedMilli", Data.lng(c, "returnedMilli") + qty); c.put("valueReturned", Data.lng(c, "valueReturned") + value);
        m.put("lines", lines);
        return save(s, m, null);
    }

    // ---- receipt of the sub-assembly ---------------------------------------------------------------------------------------------------------

    /** Receives finished sub-assemblies; {@code consumed} (material to quantity) overrides the standard consumption of a component when the job-worker used more or less. */
    @Transactional
    public Doc receive(String number, Object qtyIn, String sloc, Map<String, Object> consumed, Principal by) {
        Doc s = open(number);
        String poNo = Data.str(s.data(), "po"), plant = Data.str(s.data(), "plant"), fg = Data.str(s.data(), "material");
        Doc po = store().find(MmDocTypes.PO, poNo).orElseThrow();
        if (!List.of("RELEASED", "PARTIALLY_RECEIVED").contains(po.status())) throw new PlatformException.Conflict("Purchase order " + poNo + " is " + po.status() + "; it must be released (check its approval) before the sub-assembly can be received.");
        long qty = Qty.milli(qtyIn), ordered = Qty.milli(s.data(), "qty"), got = Data.lng(s.data(), "receivedMilli");
        if (qty <= 0) throw new PlatformException.Invalid("The quantity must be greater than zero.");
        if (got + qty > ordered) throw new PlatformException.Invalid("Ordered " + Qty.text(ordered) + ", already received " + Qty.text(got) + "; " + Qty.text(qty) + " more exceeds the order.");
        if (sloc == null || sloc.isBlank()) throw new PlatformException.Invalid("Name the storage location the sub-assembly goes to.");
        Map<String, Object> m = new LinkedHashMap<>(s.data());
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(s.data())) lines.add(new LinkedHashMap<>(l));
        List<String> errors = new ArrayList<>();
        long compValue = 0;
        List<Map<String, Object>> used = new ArrayList<>();
        for (Map<String, Object> c : lines) {
            String mat = Data.str(c, "material");
            long use = consumed != null && consumed.get(mat) != null ? Qty.milli(consumed.get(mat)) : mul(qty, Data.lng(c, "qtyPerUnitMilli"));
            if (use < 0) { errors.add("Component " + mat + ": consumption cannot be negative."); continue; }
            if (use > atVendor(c)) { errors.add("Component " + mat + ": " + Qty.text(use) + " needed for this receipt but only " + Qty.text(atVendor(c)) + " is at the job-worker; issue more components first."); continue; }
            long v = use == 0 ? 0 : share(c, use);
            c.put("consumedMilli", Data.lng(c, "consumedMilli") + use); c.put("valueConsumed", Data.lng(c, "valueConsumed") + v);
            compValue += v;
            used.add(Data.mapOf("material", mat, "qtyMilli", use, "value", v, "standardMilli", mul(qty, Data.lng(c, "qtyPerUnitMilli"))));
        }
        if (consumed != null) for (String k : consumed.keySet()) if (lines.stream().noneMatch(c -> k.equals(Data.str(c, "material")))) errors.add("Material " + k + " is not a component of this order.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        long service = Qty.value(qty, Data.lng(s.data(), "servicePrice"));
        StockService.Moved mv = stock.receive(fg, plant, sloc, qty, compValue + service, number + "/GR", by.username());
        int n = seq(m, "receiptSeq");
        post(s, BusinessEvents.GR_PRODUCTION, "VALUE", compValue, mv.valuationClass(), "Components consumed " + number, "GRC" + n, m, by, null);
        post(s, BusinessEvents.GR_FOR_PO, "VALUE", service, mv.valuationClass(), "Service charge " + number + " for " + poNo, "GRS" + n, m, by, null);
        purchases.updateOrder(poNo, by.username(), pls -> { for (Map<String, Object> pl : pls) pl.put("receivedMilli", Data.lng(pl, "receivedMilli") + qty); return pls; });
        List<Object> receipts = new ArrayList<>(m.get("receipts") instanceof List<?> x ? x : List.of());
        receipts.add(Data.mapOf("no", (long) n, "date", LocalDate.now(clock).toString(), "qtyMilli", qty, "componentValue", compValue, "serviceValue", service, "inventoryValue", mv.inventoryValue(), "consumed", used, "by", by.username()));
        m.put("receipts", receipts); m.put("lines", lines); m.put("receivedMilli", got + qty);
        return save(s, m, got + qty >= ordered ? "RECEIVED" : "PARTIALLY_RECEIVED");
    }

    // ---- close ----------------------------------------------------------------------------------------------------------------------------------

    /** Closes the order. Components still at the job-worker must be returned first, or written off with {@code writeOff} (charged to production variance). */
    @Transactional
    public Doc close(String number, boolean writeOff, Principal by) {
        Doc s = open(number);
        Map<String, Object> m = new LinkedHashMap<>(s.data());
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(s.data())) lines.add(new LinkedHashMap<>(l));
        long total = 0;
        List<String> left = new ArrayList<>();
        for (Map<String, Object> c : lines) if (atVendor(c) > 0 || vendorValue(c) != 0) left.add(Data.str(c, "material") + " " + Qty.text(atVendor(c)));
        if (!left.isEmpty() && !writeOff) throw new PlatformException.Invalid("Components are still at the job-worker (" + String.join(", ", left) + "): return them, or close with write-off.");
        for (Map<String, Object> c : lines) {
            long q = atVendor(c), v = vendorValue(c);
            if (q == 0 && v == 0) continue;
            c.put("writtenOffMilli", Data.lng(c, "writtenOffMilli") + q); c.put("valueWrittenOff", Data.lng(c, "valueWrittenOff") + v);
            total += v;
        }
        post(s, BusinessEvents.PRODUCTION_VARIANCE, total >= 0 ? "VAR_DR" : "VAR_CR", total, null, "Components written off at close of " + number, "CLOSE", m, by, null);
        m.put("lines", lines); m.put("closedBy", by.username()); m.put("writtenOffValue", total);
        return save(s, m, "CLOSED");
    }

    // ---- reports ----------------------------------------------------------------------------------------------------------------------------------

    /** Stock at the vendor: components issued and not yet consumed, returned or written off. */
    public List<Map<String, Object>> stockAtVendor(String vendor, Principal by) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc s : engine.list("mm", MmMaterialsDocTypes.SUBCON, RecordStore.Query.of(MmMaterialsDocTypes.SUBCON).limit(5000), by)) {
            if (vendor != null && !vendor.isBlank() && !vendor.equals(Data.str(s.data(), "vendor"))) continue;
            if (!List.of("RELEASED", "PARTIALLY_RECEIVED", "RECEIVED").contains(s.status())) continue;
            for (Map<String, Object> l : Data.lines(s.data())) if (atVendor(l) > 0)
                out.add(Data.mapOf("subcontract", s.number(), "vendor", Data.str(s.data(), "vendor"), "plant", Data.str(s.data(), "plant"), "material", Data.str(l, "material"), "atVendorMilli", atVendor(l), "value", vendorValue(l)));
        }
        return out;
    }

    /** Consumption reconciliation per component: issued, consumed against the standard requirement for what was received, returned, written off and still at the vendor. */
    public List<Map<String, Object>> reconciliation(String number, Principal by) {
        Doc s = engine.get("mm", MmMaterialsDocTypes.SUBCON, number, by);
        long got = Data.lng(s.data(), "receivedMilli");
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(s.data())) {
            long std = mul(got, Data.lng(l, "qtyPerUnitMilli")), cons = Data.lng(l, "consumedMilli");
            out.add(Data.mapOf("material", Data.str(l, "material"), "issuedMilli", Data.lng(l, "issuedMilli"), "consumedMilli", cons, "standardMilli", std, "varianceMilli", cons - std, "returnedMilli", Data.lng(l, "returnedMilli"),
                    "writtenOffMilli", Data.lng(l, "writtenOffMilli"), "atVendorMilli", atVendor(l), "valueAtVendor", vendorValue(l)));
        }
        return out;
    }
}
