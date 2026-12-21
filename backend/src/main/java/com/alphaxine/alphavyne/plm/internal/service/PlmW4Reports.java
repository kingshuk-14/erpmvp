package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.TablePdf;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.api.PlmW4;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Read-only reports and printouts of Product Lifecycle added in wave W4: multi-level explosion, comparison, indirect where-used, routing lead time, document search and links, PDF output. */
@Service
public class PlmW4Reports {
    private final RecordStores stores;
    private final PlmW4Service w4;
    private final Clock clock;

    public PlmW4Reports(RecordStores stores, PlmW4Service w4, Clock clock) { this.stores = stores; this.w4 = w4; this.clock = clock; }

    RecordStore store() { return stores.of("plm"); }

    private static String s(Object o) { return o == null ? "" : String.valueOf(o); }

    private static long scale(long qtyMilli, long perMilli, long scrapBp, long baseMilli) {
        return BigDecimal.valueOf(qtyMilli).multiply(BigDecimal.valueOf(perMilli)).multiply(BigDecimal.valueOf(10000 + scrapBp)).divide(BigDecimal.valueOf(baseMilli).multiply(BigDecimal.valueOf(10000)), 0, RoundingMode.HALF_UP).longValueExact();
    }

    // ---- explosion ------------------------------------------------------------------------------------------------------------------------

    /** The structure of a product for a quantity: every level (when multiLevel), phantoms exploded into the parent's level, items outside their validity left out, the alternative chosen by lot size. */
    public Map<String, Object> explode(String material, String plant, LocalDate on, long qtyMilli, boolean multiLevel) {
        if (qtyMilli <= 0) throw new PlatformException.Invalid("The quantity must be positive.");
        LocalDate day = on == null ? LocalDate.now(clock) : on;
        List<Map<String, Object>> rows = new ArrayList<>();
        Doc top = w4.selectBom(material, plant, day, qtyMilli).orElseThrow(() -> new PlatformException.NotFound("Product " + material + " has no released BOM in plant " + plant + " on " + day + " for this lot size."));
        walk(top, material, plant, day, qtyMilli, qtyMilli, 1, multiLevel, new LinkedHashSet<>(List.of(material)), rows);
        Map<String, Long> totals = new LinkedHashMap<>();
        for (Map<String, Object> r : rows) if (!Data.bool(r, "phantom") && (!Data.bool(r, "assembly") || !multiLevel)) totals.merge(s(r.get("component")), Data.lng(r, "qtyMilli"), Long::sum);
        List<Map<String, Object>> sum = new ArrayList<>();
        totals.forEach((k, v) -> sum.add(Data.mapOf("component", k, "qtyMilli", v)));
        return Data.mapOf("material", material, "plant", plant, "on", day.toString(), "qtyMilli", qtyMilli, "bom", top.number(), "alternative", PlmW4Service.alternativeOf(top), "rows", rows, "totals", sum);
    }

    private void walk(Doc bom, String parent, String plant, LocalDate day, long lotMilli, long qtyMilli, int level, boolean multi, Set<String> path, List<Map<String, Object>> out) {
        if (level > 25) throw new PlatformException.Invalid("The structure is more than 25 levels deep; check it for a cycle.");
        long base = Data.lng(bom.data(), "baseQtyMilli") > 0 ? Data.lng(bom.data(), "baseQtyMilli") : Qty.milli(bom.data().get("baseQty"));
        List<Map<String, Object>> lines = new ArrayList<>(Data.lines(bom.data()));
        lines.sort(Comparator.comparingLong(l -> l.get("itemNo") == null ? Long.MAX_VALUE : Data.lng(l, "itemNo")));
        for (Map<String, Object> l : lines) {
            LocalDate f = Data.str(l, "itemValidFrom") == null ? null : LocalDate.parse(Data.str(l, "itemValidFrom")), t = Data.str(l, "itemValidTo") == null ? null : LocalDate.parse(Data.str(l, "itemValidTo"));
            if ((f != null && day.isBefore(f)) || (t != null && day.isAfter(t))) continue;
            String c = Data.str(l, "component");
            long q = scale(qtyMilli, Data.lng(l, "qtyMilli") != 0 ? Data.lng(l, "qtyMilli") : Qty.milli(l.get("qty")), l.get("scrapBp") == null ? 0 : Data.lng(l, "scrapBp"), base);
            boolean phantom = Data.bool(l, "phantom");
            Doc sub = "NON_STOCK".equals(Data.str(l, "itemCategory")) || "DOCUMENT".equals(Data.str(l, "itemCategory")) ? null : w4.selectBom(c, plant, day, q).orElse(null);
            if (phantom && sub == null) throw new PlatformException.Invalid("Phantom assembly " + c + " in " + parent + " has no released BOM, so its components cannot be exploded.");
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("level", (long) level); r.put("parent", parent); r.put("component", c); r.put("qtyMilli", q); r.put("uom", Data.str(l, "uom")); r.put("category", Data.str(l, "itemCategory") == null ? "STOCK" : Data.str(l, "itemCategory"));
            r.put("phantom", phantom); r.put("assembly", sub != null); r.put("operation", l.get("operation")); r.put("backflush", Data.bool(l, "backflush")); r.put("document", Data.str(l, "document"));
            out.add(r);
            if (sub != null && (phantom || multi)) {
                if (!path.add(c)) throw new PlatformException.Invalid("The structure contains a cycle through " + c + ".");
                walk(sub, c, plant, day, q, q, phantom ? level : level + 1, multi, path, out);
                path.remove(c);
            }
        }
    }

    /** Where a component is used, directly and through the assemblies that use those, up to 25 levels (released and draft BOMs, planning BOMs only). */
    public List<Map<String, Object>> whereUsedMulti(String component) {
        List<Map<String, Object>> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>(List.of(component));
        List<String> frontier = List.of(component);
        List<Doc> all = store().list(RecordStore.Query.of(PlmDocTypes.BOM).limit(5000));
        for (int level = 1; level <= 25 && !frontier.isEmpty(); level++) {
            List<String> next = new ArrayList<>();
            for (String c : frontier) for (Doc b : all) {
                if (!PlmW4Service.planning(b) || Data.lines(b.data()).stream().noneMatch(l -> c.equals(Data.str(l, "component")))) continue;
                String p = Data.str(b.data(), "material");
                out.add(Data.mapOf("level", (long) level, "uses", c, "product", p, "plant", Data.str(b.data(), "plant"), "bom", b.number(), "version", Data.str(b.data(), "version"), "alternative", PlmW4Service.alternativeOf(b), "status", b.status()));
                if (seen.add(p)) next.add(p);
            }
            frontier = next;
        }
        return out;
    }

    /** Two BOMs side by side: components only in one of them, and components whose quantity or flags differ. */
    public Map<String, Object> compare(String a, String b) {
        Doc x = store().find(PlmDocTypes.BOM, a).orElseThrow(() -> new PlatformException.NotFound("BOM " + a + " not found.")), y = store().find(PlmDocTypes.BOM, b).orElseThrow(() -> new PlatformException.NotFound("BOM " + b + " not found."));
        Map<String, Map<String, Object>> lx = byComponent(x), ly = byComponent(y);
        List<Map<String, Object>> rows = new ArrayList<>();
        Set<String> keys = new LinkedHashSet<>(lx.keySet()); keys.addAll(ly.keySet());
        long added = 0, removed = 0, changed = 0;
        for (String k : keys) {
            Map<String, Object> l1 = lx.get(k), l2 = ly.get(k);
            String st = l1 == null ? "ADDED" : l2 == null ? "REMOVED" : same(l1, l2) ? "SAME" : "CHANGED";
            if ("ADDED".equals(st)) added++; else if ("REMOVED".equals(st)) removed++; else if ("CHANGED".equals(st)) changed++;
            rows.add(Data.mapOf("component", k, "status", st, "qtyA", l1 == null ? null : Data.lng(l1, "qtyMilli"), "qtyB", l2 == null ? null : Data.lng(l2, "qtyMilli"), "scrapBpA", l1 == null ? null : Data.lng(l1, "scrapBp"), "scrapBpB", l2 == null ? null : Data.lng(l2, "scrapBp")));
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("a", a); r.put("b", b); r.put("baseA", Data.lng(x.data(), "baseQtyMilli")); r.put("baseB", Data.lng(y.data(), "baseQtyMilli")); r.put("added", added); r.put("removed", removed); r.put("changed", changed); r.put("rows", rows);
        return r;
    }

    private static Map<String, Map<String, Object>> byComponent(Doc d) {
        Map<String, Map<String, Object>> m = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(d.data())) m.put(Data.str(l, "component"), l);
        return m;
    }

    private static boolean same(Map<String, Object> a, Map<String, Object> b) {
        return Data.lng(a, "qtyMilli") == Data.lng(b, "qtyMilli") && Data.lng(a, "scrapBp") == Data.lng(b, "scrapBp") && s(a.get("itemCategory")).equals(s(b.get("itemCategory"))) && Data.bool(a, "phantom") == Data.bool(b, "phantom") && s(a.get("operation")).equals(s(b.get("operation")));
    }

    // ---- routing --------------------------------------------------------------------------------------------------------------------------

    /** Lead time of a routing for a lot size: setup once, run per unit, plus queue, wait and move times of each operation (minutes in thousandths). */
    public Map<String, Object> leadTime(String routing, long qtyMilli) {
        Doc r = store().find(PlmDocTypes.ROUTING, routing).orElseThrow(() -> new PlatformException.NotFound("Routing " + routing + " not found."));
        if (qtyMilli <= 0) throw new PlatformException.Invalid("The quantity must be positive.");
        List<Map<String, Object>> rows = new ArrayList<>();
        long total = 0, work = 0, between = 0;
        List<Map<String, Object>> ops = new ArrayList<>(Data.lines(r.data()));
        ops.sort(Comparator.comparingLong(o -> Data.lng(o, "operation")));
        for (Map<String, Object> o : ops) {
            long setup = Data.lng(o, "setupMinutesMilli"), run = BigDecimal.valueOf(Data.lng(o, "runMinutesMilli")).multiply(BigDecimal.valueOf(qtyMilli)).divide(BigDecimal.valueOf(1000), 0, RoundingMode.HALF_UP).longValueExact();
            long q = Data.lng(o, "queueMinutesMilli"), w = Data.lng(o, "waitMinutesMilli"), mv = Data.lng(o, "moveMinutesMilli");
            work += setup + run; between += q + w + mv; total += setup + run + q + w + mv;
            rows.add(Data.mapOf("operation", Data.lng(o, "operation"), "workCentre", Data.str(o, "workCentre"), "controlKey", Data.str(o, "controlKey"), "setupMilli", setup, "runMilli", run, "queueMilli", q, "waitMilli", w, "moveMilli", mv, "inspectionPlan", Data.str(o, "inspectionPlan")));
        }
        return Data.mapOf("routing", routing, "material", Data.str(r.data(), "material"), "qtyMilli", qtyMilli, "workMilli", work, "betweenMilli", between, "totalMilli", total, "rows", rows);
    }

    // ---- documents ------------------------------------------------------------------------------------------------------------------------

    /** Documents of a class whose characteristic (optionally with a value) matches. */
    public List<Map<String, Object>> searchDocuments(String classCode, String characteristic, String value, java.util.function.Predicate<Doc> visible) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(PlmDocTypes.DOCUMENT).limit(5000))) {
            if (!visible.test(d)) continue;
            if (classCode != null && !classCode.equals(Data.str(d.data(), "classCode"))) continue;
            Map<String, String> ch = new LinkedHashMap<>();
            String txt = Data.str(d.data(), "characteristics");
            if (txt != null) for (String l : txt.split("\\R")) { int i = l.indexOf('='); if (i > 0) ch.put(l.substring(0, i).trim().toUpperCase(Locale.ROOT), l.substring(i + 1).trim()); }
            if (characteristic != null) {
                String v = ch.get(characteristic.trim().toUpperCase(Locale.ROOT));
                if (v == null || (value != null && !value.equalsIgnoreCase(v))) continue;
            }
            out.add(Data.mapOf("document", d.number(), "title", Data.str(d.data(), "title"), "docClass", Data.str(d.data(), "docClass"), "classCode", Data.str(d.data(), "classCode"), "status", d.status(), "characteristics", new LinkedHashMap<>(ch)));
        }
        return out;
    }

    /** Documents linked to an object, or the objects a document is linked to. */
    public List<Map<String, Object>> links(String objectType, String objectKey, String document) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc l : store().list(RecordStore.Query.of(PlmW4.DOCLINK).status("ACTIVE").limit(5000))) {
            if (document != null && !document.equals(Data.str(l.data(), "document"))) continue;
            if (objectType != null && !objectType.equals(Data.str(l.data(), "objectType"))) continue;
            if (objectKey != null && !objectKey.equals(Data.str(l.data(), "objectKey"))) continue;
            Doc d = store().find(PlmDocTypes.DOCUMENT, Data.str(l.data(), "document")).orElse(null);
            out.add(Data.mapOf("link", l.number(), "document", Data.str(l.data(), "document"), "title", d == null ? "" : Data.str(d.data(), "title"), "documentStatus", d == null ? "" : d.status(), "objectType", Data.str(l.data(), "objectType"), "objectKey", Data.str(l.data(), "objectKey"), "note", Data.str(l.data(), "note")));
        }
        return out;
    }

    // ---- print ----------------------------------------------------------------------------------------------------------------------------

    /** BOM, routing, engineering change or controlled document as a PDF. A document carries its latest revision and the digest, so a printed copy can be traced to the file. */
    public byte[] print(String kind, String number) {
        String k = kind == null ? "" : kind.toUpperCase(Locale.ROOT);
        Doc d = switch (k) {
            case "BOM" -> store().find(PlmDocTypes.BOM, number).orElse(null);
            case "ROUTING" -> store().find(PlmDocTypes.ROUTING, number).orElse(null);
            case "CHANGE" -> store().find(PlmDocTypes.CHANGE, number).orElse(null);
            case "DOCUMENT" -> store().find(PlmDocTypes.DOCUMENT, number).orElse(null);
            default -> throw new PlatformException.Invalid("Print BOM, ROUTING, CHANGE or DOCUMENT.");
        };
        if (d == null) throw new PlatformException.NotFound(k + " " + number + " not found.");
        Map<String, Object> m = d.data();
        String sub = "DOCUMENT".equals(k) ? s(Data.str(m, "title")) + "  |  class " + s(Data.str(m, "docClass")) : "product " + s(Data.str(m, "material")) + "  |  plant " + s(Data.str(m, "plant")) + "  |  version " + s(Data.str(m, "version")) + "  |  status " + d.status();
        TablePdf pdf = new TablePdf(null, k.charAt(0) + k.substring(1).toLowerCase(Locale.ROOT) + " " + number, sub, "Printed " + LocalDate.now(clock) + " | status " + d.status());
        List<List<String>> rows = new ArrayList<>();
        switch (k) {
            case "BOM" -> {
                pdf.note("Base quantity " + Qty.text(Qty.milli(m.get("baseQty"))) + " " + s(Data.str(m, "uom")) + (Data.str(m, "alternative") == null ? "" : "  |  alternative " + Data.str(m, "alternative")) + "  |  valid from " + s(Data.str(m, "validFrom")) + (Data.str(m, "validTo") == null ? "" : " to " + Data.str(m, "validTo")));
                for (Map<String, Object> l : Data.lines(m)) rows.add(List.of(s(l.get("itemNo")), s(Data.str(l, "component")), Qty.text(Data.lng(l, "qtyMilli") != 0 ? Data.lng(l, "qtyMilli") : Qty.milli(l.get("qty"))), s(Data.str(l, "uom")), l.get("scrapBp") == null ? "" : String.valueOf(Data.lng(l, "scrapBp")), (Data.str(l, "itemCategory") == null ? "STOCK" : Data.str(l, "itemCategory")) + (Data.bool(l, "phantom") ? " phantom" : ""), s(l.get("operation"))));
                pdf.heading("Components").table(List.of("Item", "Component", "Quantity", "Unit", "Scrap bp", "Category", "Op"), new double[] {1, 3, 1.5, 1, 1, 2, 1}, new boolean[] {true, false, true, false, true, false, true}, rows);
            }
            case "ROUTING" -> {
                for (Map<String, Object> l : Data.lines(m)) rows.add(List.of(String.valueOf(Data.lng(l, "operation")), s(Data.str(l, "workCentre")), s(Data.str(l, "description")), Qty.text(Data.lng(l, "setupMinutesMilli")), Qty.text(Data.lng(l, "runMinutesMilli")), Qty.text(Data.lng(l, "queueMinutesMilli") + Data.lng(l, "waitMinutesMilli") + Data.lng(l, "moveMinutesMilli"))));
                pdf.heading("Operations").table(List.of("Op", "Work centre", "Description", "Setup min", "Run min/unit", "Queue+wait+move"), new double[] {1, 2, 4, 1.5, 1.5, 2}, new boolean[] {true, false, false, true, true, true}, rows);
            }
            case "CHANGE" -> {
                pdf.note(s(Data.str(m, "title")) + " - " + s(Data.str(m, "reason")));
                rows.add(List.of("New BOM", s(Data.str(m, "targetBom")))); rows.add(List.of("New routing", s(Data.str(m, "targetRouting")))); rows.add(List.of("Request", s(Data.str(m, "request"))));
                rows.add(List.of("Effectivity", s(Data.str(m, "effectivityType")) + " " + s(Data.str(m, "effectiveFrom")) + " " + s(Data.str(m, "effectiveTo")) + " " + s(Data.str(m, "effectiveLots"))));
                pdf.heading("Change record").table(List.of("Item", "Value"), new double[] {2, 6}, new boolean[] {false, false}, rows);
            }
            default -> {
                List<Map<String, Object>> revs = new ArrayList<>();
                if (m.get("revisions") instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> mm) { @SuppressWarnings("unchecked") Map<String, Object> mx = (Map<String, Object>) mm; revs.add(mx); }
                for (Map<String, Object> r : revs) rows.add(List.of(s(Data.str(r, "rev")), s(Data.str(r, "fileName")), s(Data.str(r, "sha256")).substring(0, Math.min(16, s(Data.str(r, "sha256")).length())), s(Data.str(r, "status"))));
                pdf.heading("Revisions").table(List.of("Rev", "File", "Digest", "Status"), new double[] {1, 4, 3, 2}, new boolean[] {false, false, false, false}, rows);
                pdf.note("Latest revision " + (revs.isEmpty() ? "none" : s(Data.str(revs.get(revs.size() - 1), "rev"))) + "; printed copies are uncontrolled unless the document is RELEASED.");
            }
        }
        return pdf.build();
    }
}
