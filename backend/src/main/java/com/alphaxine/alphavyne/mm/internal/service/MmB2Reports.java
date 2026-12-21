package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmB2;
import com.alphaxine.alphavyne.mm.api.MmB2Types;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.audit.api.AuditReader;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.stereotype.Service;

/** Wave B2 purchasing reports (MM-098), stock on a key date (MM-061), duplicate vendors (MM-019) and change history (MM-011). Read only; nothing is posted. */
@Service
public class MmB2Reports {
    private final RecordStores stores;
    private final ConfigApi config;
    private final MasterDataDirectory master;
    private final AuditReader audit;

    public MmB2Reports(RecordStores stores, ConfigApi config, MasterDataDirectory master, AuditReader audit) { this.stores = stores; this.config = config; this.master = master; this.audit = audit; }

    private RecordStore s() { return stores.of("mm"); }

    private static void access(Principal by, String company) {
        if (company == null || company.isBlank()) throw new PlatformException.Invalid("Give the company code.");
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
    }

    private static boolean open(Doc po) { return po.status().equals("RELEASED") || po.status().equals("PARTIALLY_RECEIVED") || po.status().equals("RECEIVED"); }

    /** Order lines with a quantity still to receive; with {@code overdueOnly} only those past their delivery date plus the grace days. */
    public Map<String, Object> openLines(String company, String vendor, LocalDate asOf, boolean overdueOnly, Principal by) {
        access(by, company);
        long grace = config.number(MmB2.CFG_OVERDUE_DAYS, company);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc po : s().list(RecordStore.Query.of(MmDocTypes.PO).company(company).limit(100_000))) {
            if (!(po.status().equals("RELEASED") || po.status().equals("PARTIALLY_RECEIVED")) || (vendor != null && !vendor.isBlank() && !vendor.equals(Data.str(po.data(), "vendor")))) continue;
            for (Map<String, Object> l : Data.lines(po.data())) {
                long openQty = Data.lng(l, "qtyMilli") - Data.lng(l, "receivedMilli");
                if (openQty <= 0 || Data.bool(l, "deliveryCompleted")) continue;
                String dd = Data.str(l, "deliveryDate");
                long late = dd == null ? 0 : ChronoUnit.DAYS.between(LocalDate.parse(dd), asOf);
                boolean overdue = dd != null && late > grace;
                if (overdueOnly && !overdue) continue;
                rows.add(Data.mapOf("po", po.number(), "line", Data.lng(l, "lineNo"), "vendor", Data.str(po.data(), "vendor"), "material", Data.str(l, "material"), "deliveryDate", dd, "openQtyMilli", openQty, "openValue", Qty.value(openQty, Data.lng(l, "unitPrice")),
                        "daysLate", overdue ? late : 0L, "overdue", overdue, "confirmedDate", Data.str(l, "confirmedDate")));
            }
        }
        rows.sort((a, b) -> Long.compare((Long) b.get("daysLate"), (Long) a.get("daysLate")));
        long value = rows.stream().mapToLong(r -> (Long) r.get("openValue")).sum();
        return Data.mapOf("asOf", asOf.toString(), "graceDays", grace, "count", rows.size(), "openValue", value, "lines", rows);
    }

    /** History of one order: per line ordered, received and invoiced, with the receipts and invoices behind them. */
    public Map<String, Object> history(String po, Principal by) {
        Doc d = s().find(MmDocTypes.PO, po).orElseThrow(() -> new PlatformException.NotFound("Purchase order " + po + " not found."));
        access(by, d.companyCode());
        List<Object> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "lineNo"), price = Data.lng(l, "unitPrice");
            lines.add(Data.mapOf("line", no, "material", Data.str(l, "material"), "orderedMilli", Data.lng(l, "qtyMilli"), "receivedMilli", Data.lng(l, "receivedMilli"), "invoicedMilli", Data.lng(l, "invoicedMilli"), "orderValue", Data.lng(l, "netAmount"),
                    "receivedValue", Qty.value(Data.lng(l, "receivedMilli"), price), "invoicedValue", Qty.value(Data.lng(l, "invoicedMilli"), price), "grIrMilli", Data.lng(l, "receivedMilli") - Data.lng(l, "invoicedMilli")));
        }
        List<Object> grs = new ArrayList<>(), ivs = new ArrayList<>();
        for (Doc g : s().list(RecordStore.Query.of(MmDocTypes.GR).data("po", po).limit(1000))) grs.add(Data.mapOf("number", g.number(), "status", g.status(), "date", Data.str(g.data(), "docDate")));
        for (Doc i : s().list(RecordStore.Query.of(MmDocTypes.IV).data("po", po).limit(1000))) ivs.add(Data.mapOf("number", i.number(), "status", i.status(), "invoiceNumber", Data.str(i.data(), "invoiceNumber"), "gross", i.amount()));
        return Data.mapOf("po", po, "vendor", Data.str(d.data(), "vendor"), "status", d.status(), "version", Data.lng(d.data(), "poVersion"), "lines", lines, "receipts", grs, "invoices", ivs);
    }

    /** Ordered value (released and later, not cancelled) by VENDOR, MATERIAL_GROUP, PURCHASING_GROUP or MONTH. */
    public Map<String, Object> spend(String company, String by, LocalDate from, LocalDate to, Principal who) {
        access(who, company);
        Map<String, long[]> groups = new TreeMap<>();
        long total = 0;
        for (Doc po : s().list(RecordStore.Query.of(MmDocTypes.PO).company(company).limit(100_000))) {
            if (po.status().equals("DRAFT") || po.status().equals("CANCELLED") || po.docDate() == null || (from != null && po.docDate().isBefore(from)) || (to != null && po.docDate().isAfter(to))) continue;
            for (Map<String, Object> l : Data.lines(po.data())) {
                String key = switch (by == null ? "VENDOR" : by) {
                    case "VENDOR" -> Data.str(po.data(), "vendor");
                    case "MATERIAL_GROUP" -> s().find("ref." + MmB2Types.MATPURCH, String.valueOf(Data.str(l, "material"))).map(x -> Data.str(x.data(), "materialGroup")).orElse(null) == null ? "(none)" : s().find("ref." + MmB2Types.MATPURCH, Data.str(l, "material")).map(x -> Data.str(x.data(), "materialGroup")).get();
                    case "PURCHASING_GROUP" -> Data.str(po.data(), "purchasingGroup") == null ? "(none)" : Data.str(po.data(), "purchasingGroup");
                    case "MONTH" -> po.docDate().toString().substring(0, 7);
                    default -> throw new PlatformException.Invalid("Group by VENDOR, MATERIAL_GROUP, PURCHASING_GROUP or MONTH.");
                };
                long[] a = groups.computeIfAbsent(key, k -> new long[3]);
                a[0] += Data.lng(l, "netAmount"); a[1] += Qty.value(Data.lng(l, "receivedMilli"), Data.lng(l, "unitPrice")); a[2] += Qty.value(Data.lng(l, "invoicedMilli"), Data.lng(l, "unitPrice"));
                total += Data.lng(l, "netAmount");
            }
        }
        List<Object> rows = new ArrayList<>();
        groups.forEach((k, a) -> rows.add(Data.mapOf("key", k, "ordered", a[0], "received", a[1], "invoiced", a[2])));
        return Data.mapOf("by", by == null ? "VENDOR" : by, "total", total, "groups", rows);
    }

    /** Quantity and value per material and plant on a key date, rebuilt from the material documents, and the value per valuation class. */
    public Map<String, Object> stockOn(String plant, LocalDate asOf, Principal by) {
        if (asOf == null) throw new PlatformException.Invalid("Give the key date, for example 2026-11-30.");
        Map<String, long[]> byMat = new TreeMap<>();
        for (Doc m : s().list(RecordStore.Query.of("MATDOC").limit(1_000_000))) {
            if (m.docDate() != null && m.docDate().isAfter(asOf)) continue;
            String p = Data.str(m.data(), "plant");
            if ((plant != null && !plant.isBlank() && !plant.equals(p)) || !by.canAccess(Principal.SCOPE_PLANT, p)) continue;
            long[] a = byMat.computeIfAbsent(Data.str(m.data(), "material") + "|" + p, k -> new long[2]);
            a[0] += Data.lng(m.data(), "qtyMilli"); a[1] += Data.lng(m.data(), "value");
        }
        Map<String, Long> classes = new TreeMap<>();
        List<Object> rows = new ArrayList<>();
        long total = 0;
        for (var e : byMat.entrySet()) {
            if (e.getValue()[0] == 0 && e.getValue()[1] == 0) continue;
            String[] k = e.getKey().split("\\|");
            String cls = s().list(RecordStore.Query.of(MmDocTypes.MATPLANT).limit(10_000)).stream().filter(x -> k[0].equals(Data.str(x.data(), "material")) && k[1].equals(Data.str(x.data(), "plant"))).map(x -> Data.str(x.data(), "valuationClass")).findFirst().orElse("(none)");
            rows.add(Data.mapOf("material", k[0], "plant", k[1], "valuationClass", cls, "qtyMilli", e.getValue()[0], "value", e.getValue()[1]));
            classes.merge(cls, e.getValue()[1], Long::sum);
            total += e.getValue()[1];
        }
        List<Object> cl = new ArrayList<>();
        classes.forEach((c, v) -> cl.add(Data.mapOf("valuationClass", c, "value", v)));
        return Data.mapOf("asOf", asOf.toString(), "total", total, "byValuationClass", cl, "stock", rows);
    }

    /** Vendors used in purchasing that share a tax number or a normalised name (MM-019). A match is a hint to review, not a verdict. */
    public Map<String, Object> duplicateVendors(Principal by) {
        TreeSet<String> vendors = new TreeSet<>();
        for (String kind : new String[] {MmDocTypes.PO, "VENDORPURCH", "PRICECOND", "ref." + MmB2Types.SOURCE_LIST, "ref." + MmB2Types.VENDOR_CONTACT})
            for (Doc d : s().list(RecordStore.Query.of(kind).limit(100_000))) { String v = d.partnerId() != null ? d.partnerId() : Data.str(d.data(), "vendor"); if (v != null) vendors.add(v); }
        Map<String, List<String>> byTax = new TreeMap<>(), byName = new TreeMap<>();
        for (String v : vendors) {
            var card = master.partnerCard(v);
            if (card.isEmpty()) continue;
            String tax = card.get().taxId() == null ? "" : card.get().taxId().replaceAll("[^A-Za-z0-9]", "").toUpperCase(java.util.Locale.ROOT);
            String name = card.get().name() == null ? "" : card.get().name().toLowerCase(java.util.Locale.ROOT).replaceAll("\\b(pvt|private|ltd|limited|llp|inc|llc|co|company)\\b", "").replaceAll("[^a-z0-9]", "");
            if (!tax.isEmpty()) byTax.computeIfAbsent(tax, k -> new ArrayList<>()).add(v);
            if (!name.isEmpty()) byName.computeIfAbsent(name, k -> new ArrayList<>()).add(v);
        }
        List<Object> out = new ArrayList<>();
        byTax.forEach((k, v) -> { if (v.size() > 1) out.add(Data.mapOf("reason", "SAME_TAX_ID", "match", k, "vendors", v)); });
        byName.forEach((k, v) -> { if (v.size() > 1) out.add(Data.mapOf("reason", "SAME_NAME", "match", k, "vendors", v)); });
        return Data.mapOf("vendorsChecked", vendors.size(), "groups", out);
    }

    /** Old and new values of every audited change of a material, vendor or any object (MM-011). */
    public Map<String, Object> changeHistory(String module, String objectType, String objectId, Principal by) {
        if (objectId == null || objectId.isBlank()) throw new PlatformException.Invalid("Name the object, for example the material or vendor number.");
        List<Object> rows = new ArrayList<>();
        for (AuditReader.Entry e : audit.read(module, objectType, objectId, 500)) rows.add(Data.mapOf("at", String.valueOf(e.at()), "by", e.actor(), "action", e.action(), "object", e.objectType() + " " + e.objectId(), "before", e.before() == null ? "" : e.before().toString(), "after", e.after() == null ? "" : e.after().toString(), "detail", e.detail()));
        return Data.mapOf("count", rows.size(), "changes", rows);
    }

    /**
     * A goods-receipt draft body prefilled from a supplier's advance shipping notice (SRC-045): the order, the delivery note reference and one line per notice line, with the
     * quantity cut to what is still open on the order line (a warning says so). Nothing is created; the receiver checks the goods and creates the receipt.
     */
    public Map<String, Object> receiptFromAsn(String asn, Principal by) {
        Doc a = stores.of("src").find(com.alphaxine.alphavyne.src.api.SrcDocTypes.ASN, asn).orElseThrow(() -> new PlatformException.NotFound("Shipping notice " + asn + " not found."));
        if ("CANCELLED".equals(a.status())) throw new PlatformException.Conflict("Shipping notice " + asn + " is cancelled.");
        Doc po = stores.of("mm").find(MmDocTypes.PO, Data.str(a.data(), "po")).orElseThrow(() -> new PlatformException.NotFound("Order " + Data.str(a.data(), "po") + " not found."));
        if ("DRAFT".equals(po.status()) || "CANCELLED".equals(po.status())) throw new PlatformException.Conflict("Order " + po.number() + " is " + po.status() + "; nothing can be received against it.");
        Map<Long, Map<String, Object>> plines = new TreeMap<>();
        for (Map<String, Object> l : Data.lines(po.data())) plines.put(Data.lng(l, "lineNo"), l);
        List<Map<String, Object>> lines = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(a.data())) {
            Map<String, Object> pl = plines.get(Data.lng(l, "poLine"));
            if (pl == null) { warnings.add("The notice names order line " + Data.lng(l, "poLine") + ", which the order does not have; skipped."); continue; }
            long ship = Qty.milli(l, "qty"), open = Data.lng(pl, "qtyMilli") - Data.lng(pl, "receivedMilli");
            if (open <= 0) { warnings.add("Order line " + Data.lng(l, "poLine") + " is already fully received; skipped."); continue; }
            long take = Math.min(ship, open);
            if (take < ship) warnings.add("Order line " + Data.lng(l, "poLine") + ": the notice says " + Qty.text(ship) + " but only " + Qty.text(open) + " is open; cut to the open quantity.");
            lines.add(Data.mapOf("poLine", Data.lng(l, "poLine"), "qty", Qty.text(take)));
        }
        Map<String, Object> header = Data.mapOf("po", po.number(), "companyCode", po.companyCode(), "plant", Data.str(po.data(), "plant"), "deliveryNote", Data.str(a.data(), "trackingRef") == null ? a.number() : Data.str(a.data(), "trackingRef"),
                "docDate", Data.str(a.data(), "expectedArrival"));
        return Data.mapOf("asn", a.number(), "header", header, "lines", lines, "warnings", warnings);
    }
}
