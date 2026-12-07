package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmApi;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.internal.config.PlmConfigKeys;
import java.math.BigInteger;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Change management depth (PLM-003, PLM-004): engineering change requests that turn into engineering changes, effectivity of a change by date, serial number or lot,
 * design-freeze baselines of the released BOM and routing with comparison, and variant configuration of a product family into a draft BOM.
 */
@Service
public class PlmDesignService {
    private final DocEngine engine;
    private final RecordStores stores;
    private final PlmService plm;
    private final ConfigApi config;

    private final PlmDesignRules rules;

    public PlmDesignService(DocEngine engine, RecordStores stores, PlmService plm, ConfigApi config, PlmDesignRules rules) { this.engine = engine; this.stores = stores; this.plm = plm; this.config = config; this.rules = rules; }

    RecordStore store() { return stores.of("plm"); }

    // ---- engineering change request -> change ------------------------------------------------------------------------------------------------

    /** Creates the engineering change for an accepted request and marks the request converted. Targets (new BOM or routing) are named on the change before it is submitted. */
    @Transactional
    public Doc convertRequest(String request, Principal by) {
        Doc cr = engine.get("plm", PlmDocTypes.CHANGEREQ, request, by);
        if (!"ACCEPTED".equals(cr.status())) throw new PlatformException.Conflict("Request " + cr.number() + " is " + cr.status() + "; only an accepted request can become an engineering change.");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("title", Data.str(cr.data(), "title")); h.put("material", Data.str(cr.data(), "material")); h.put("plant", Data.str(cr.data(), "plant")); h.put("reason", Data.str(cr.data(), "reason")); h.put("request", cr.number());
        Doc ch = engine.create("plm", PlmDocTypes.CHANGE, h, List.of(), by);
        engine.follow(cr, PlmDocTypes.CHANGE, ch.number(), cr.companyCode(), by.username());
        engine.transition("plm", PlmDocTypes.CHANGEREQ, cr.number(), "convert", Map.of("change", ch.number()), by);
        return ch;
    }

    // ---- effectivity -----------------------------------------------------------------------------------------------------------------------

    static int compareSerial(String a, String b) {
        String x = a.trim(), y = b.trim();
        if (x.matches("\\d+") && y.matches("\\d+")) return new BigInteger(x).compareTo(new BigInteger(y));
        return x.length() != y.length() ? Integer.compare(x.length(), y.length()) : x.compareToIgnoreCase(y);
    }

    private LocalDate validFromOf(Doc change) {
        String bom = Data.str(change.data(), "targetBom"), rt = Data.str(change.data(), "targetRouting");
        Doc t = bom != null ? store().find(PlmDocTypes.BOM, bom).orElse(null) : rt == null ? null : store().find(PlmDocTypes.ROUTING, rt).orElse(null);
        return t == null ? LocalDate.of(1900, 1, 1) : LocalDate.parse(Data.str(t.data(), "validFrom"));
    }

    private boolean covers(Doc change, String serial, String lot, LocalDate on) {
        String type = Data.str(change.data(), "effectivityType");
        if (type == null || "DATE".equals(type)) return !on.isBefore(validFromOf(change));
        if ("SERIAL".equals(type)) {
            if (PlmDesignRules.blank(serial)) return false;
            String from = Data.str(change.data(), "effectiveFrom"), to = Data.str(change.data(), "effectiveTo");
            return compareSerial(serial, from) >= 0 && (PlmDesignRules.blank(to) || compareSerial(serial, to) <= 0);
        }
        if (PlmDesignRules.blank(lot)) return false;
        for (String l : Data.str(change.data(), "effectiveLots").split(",")) if (l.trim().equalsIgnoreCase(lot.trim())) return true;
        return false;
    }

    /**
     * Which BOM version applies to one unit: the target BOM of the latest implemented change whose effectivity (date, serial range or lot list) covers the unit; a unit
     * no change covers keeps the version the first change replaced. Planning keeps using the version valid by date.
     */
    public Map<String, Object> bomFor(String material, String plant, String serial, String lot, LocalDate on) {
        List<Doc> changes = new ArrayList<>();
        for (Doc c : store().list(RecordStore.Query.of(PlmDocTypes.CHANGE).status("IMPLEMENTED").data("material", material).limit(1000)))
            if (plant.equals(Data.str(c.data(), "plant")) && Data.str(c.data(), "targetBom") != null) changes.add(c);
        changes.sort(Comparator.comparing(this::validFromOf).thenComparing(Doc::number));
        String bom = null, via = null, why;
        for (Doc c : changes) if (covers(c, serial, lot, on)) { bom = Data.str(c.data(), "targetBom"); via = c.number(); }
        if (bom != null) why = "Change " + via + " is effective for this unit (" + describe(store().find(PlmDocTypes.CHANGE, via).orElseThrow()) + ").";
        else if (changes.isEmpty()) {
            Optional<PlmApi.BomView> v = plm.releasedBom(material, plant, on);
            if (v.isEmpty()) throw new PlatformException.NotFound("Product " + material + " has no BOM valid on " + on + " in plant " + plant + ".");
            bom = v.get().number(); why = "No implemented change: the BOM valid on " + on + ".";
        } else {
            String first = Data.str(changes.get(0).data(), "targetBom");
            for (Doc b : store().list(RecordStore.Query.of(PlmDocTypes.BOM).data("material", material).limit(1000))) if (first.equals(Data.str(b.data(), "supersededBy")) && plant.equals(Data.str(b.data(), "plant"))) bom = b.number();
            if (bom == null) bom = plm.releasedBom(material, plant, on).map(PlmApi.BomView::number).orElseThrow(() -> new PlatformException.NotFound("Product " + material + " has no BOM valid on " + on + "."));
            why = "No implemented change covers this unit (serial " + (serial == null ? "-" : serial) + ", lot " + (lot == null ? "-" : lot) + "): it keeps the version before change " + changes.get(0).number() + ".";
        }
        Doc b = store().find(PlmDocTypes.BOM, bom).orElseThrow();
        return Data.mapOf("material", material, "plant", plant, "serial", serial, "lot", lot, "date", on.toString(), "bom", bom, "version", Data.str(b.data(), "version"), "change", via, "reason", why);
    }

    private static String describe(Doc change) {
        String t = Data.str(change.data(), "effectivityType");
        if ("SERIAL".equals(t)) return "serial " + Data.str(change.data(), "effectiveFrom") + " to " + (PlmDesignRules.blank(Data.str(change.data(), "effectiveTo")) ? "open end" : Data.str(change.data(), "effectiveTo"));
        if ("LOT".equals(t)) return "lots " + Data.str(change.data(), "effectiveLots");
        return "by date";
    }

    // ---- design-freeze baselines -----------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private Map<String, Object> snapshotOf(Doc baseline) { return (Map<String, Object>) baseline.data().get("snapshot"); }

    /** Differences between two baselines, or between a baseline and the structure released today ({@code other} = CURRENT). */
    @SuppressWarnings("unchecked")
    public Map<String, Object> compare(String baseline, String other, Principal by) {
        Doc a = engine.get("plm", PlmDocTypes.BASELINE, baseline, by);
        Map<String, Object> sa = snapshotOf(a), sb;
        String label;
        if (other == null || other.isBlank() || "CURRENT".equalsIgnoreCase(other)) { sb = rules.structureOf(Data.str(a.data(), "material"), Data.str(a.data(), "plant"), LocalDate.now()); label = "CURRENT"; }
        else {
            Doc b = engine.get("plm", PlmDocTypes.BASELINE, other, by);
            if (!Data.str(b.data(), "material").equals(Data.str(a.data(), "material")) || !Data.str(b.data(), "plant").equals(Data.str(a.data(), "plant"))) throw new PlatformException.Invalid("Baselines of different products or plants cannot be compared.");
            sb = snapshotOf(b); label = b.number();
        }
        Map<String, Map<String, Object>> ca = components(sa), cb = components(sb);
        List<Object> added = new ArrayList<>(), removed = new ArrayList<>(), changed = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> e : cb.entrySet()) {
            Map<String, Object> old = ca.get(e.getKey());
            if (old == null) added.add(Data.mapOf("component", e.getKey(), "qtyMilli", e.getValue().get("qtyMilli")));
            else if (Data.lng(old, "qtyMilli") != Data.lng(e.getValue(), "qtyMilli") || Data.lng(old, "scrapBp") != Data.lng(e.getValue(), "scrapBp"))
                changed.add(Data.mapOf("component", e.getKey(), "fromQtyMilli", old.get("qtyMilli"), "toQtyMilli", e.getValue().get("qtyMilli"), "fromScrapBp", old.get("scrapBp"), "toScrapBp", e.getValue().get("scrapBp")));
        }
        for (String k : ca.keySet()) if (!cb.containsKey(k)) removed.add(Data.mapOf("component", k, "qtyMilli", ca.get(k).get("qtyMilli")));
        Map<Long, Map<String, Object>> oa = ops(sa), ob = ops(sb);
        List<Object> opsAdded = new ArrayList<>(), opsRemoved = new ArrayList<>(), opsChanged = new ArrayList<>();
        for (Map.Entry<Long, Map<String, Object>> e : ob.entrySet()) {
            Map<String, Object> old = oa.get(e.getKey());
            if (old == null) opsAdded.add(Data.mapOf("no", e.getKey(), "workCentre", e.getValue().get("workCentre")));
            else if (!java.util.Objects.equals(old.get("workCentre"), e.getValue().get("workCentre")) || Data.lng(old, "setupMinutesMilli") != Data.lng(e.getValue(), "setupMinutesMilli") || Data.lng(old, "runMinutesMilli") != Data.lng(e.getValue(), "runMinutesMilli"))
                opsChanged.add(Data.mapOf("no", e.getKey(), "fromWorkCentre", old.get("workCentre"), "toWorkCentre", e.getValue().get("workCentre"), "fromRunMinutesMilli", old.get("runMinutesMilli"), "toRunMinutesMilli", e.getValue().get("runMinutesMilli")));
        }
        for (Long k : oa.keySet()) if (!ob.containsKey(k)) opsRemoved.add(Data.mapOf("no", k));
        boolean same = added.isEmpty() && removed.isEmpty() && changed.isEmpty() && opsAdded.isEmpty() && opsRemoved.isEmpty() && opsChanged.isEmpty();
        return Data.mapOf("baseline", a.number(), "against", label, "identical", same, "componentsAdded", added, "componentsRemoved", removed, "componentsChanged", changed, "operationsAdded", opsAdded, "operationsRemoved", opsRemoved, "operationsChanged", opsChanged);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, Object>> components(Map<String, Object> snap) {
        Map<String, Map<String, Object>> out = new TreeMap<>();
        if (snap.get("bom") instanceof Map<?, ?> b && b.get("components") instanceof List<?> cs) for (Object o : cs) { Map<String, Object> c = (Map<String, Object>) o; out.put(Data.str(c, "component"), c); }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<Long, Map<String, Object>> ops(Map<String, Object> snap) {
        Map<Long, Map<String, Object>> out = new TreeMap<>();
        if (snap.get("routing") instanceof Map<?, ?> r && r.get("operations") instanceof List<?> os) for (Object o : os) { Map<String, Object> c = (Map<String, Object>) o; out.put(Data.lng(c, "no"), c); }
        return out;
    }

    // ---- variant configuration -------------------------------------------------------------------------------------------------------------

    /** The options of a family by characteristic. */
    public Map<String, Object> options(String family, Principal by) {
        Doc f = engine.get("plm", PlmDocTypes.VARFAMILY, family, by);
        Map<String, List<String>> opts = new TreeMap<>();
        for (Map<String, Object> l : Data.lines(f.data())) {
            if ("EXCLUDE".equals(Data.str(l, "action"))) continue;
            opts.computeIfAbsent(Data.str(l, "characteristic"), k -> new ArrayList<>());
            if (!opts.get(Data.str(l, "characteristic")).contains(Data.str(l, "value"))) opts.get(Data.str(l, "characteristic")).add(Data.str(l, "value"));
        }
        return Data.mapOf("family", f.number(), "title", Data.str(f.data(), "title"), "status", f.status(), "baseMaterial", Data.str(f.data(), "baseMaterial"), "plant", Data.str(f.data(), "plant"), "options", opts);
    }

    /** Applies the chosen options to the released BOM of the base product. Every characteristic needs exactly one valid option, excluded combinations are refused. */
    public Map<String, Object> resolve(String family, Map<String, String> selections, LocalDate on, Principal by) {
        Doc f = engine.get("plm", PlmDocTypes.VARFAMILY, family, by);
        if (!"ACTIVE".equals(f.status())) throw new PlatformException.Conflict("Family " + f.number() + " is " + f.status() + "; only an active family can be configured.");
        String base = Data.str(f.data(), "baseMaterial"), plant = Data.str(f.data(), "plant");
        PlmApi.BomView bom = plm.releasedBom(base, plant, on).orElseThrow(() -> new PlatformException.Invalid("The base product " + base + " has no released BOM valid on " + on + " in plant " + plant + "."));
        Map<String, Set<String>> valid = new TreeMap<>();
        for (Map<String, Object> l : Data.lines(f.data())) if (!"EXCLUDE".equals(Data.str(l, "action"))) valid.computeIfAbsent(Data.str(l, "characteristic"), k -> new java.util.TreeSet<>()).add(Data.str(l, "value"));
        List<String> errors = new ArrayList<>();
        Map<String, String> sel = selections == null ? Map.of() : selections;
        for (Map.Entry<String, Set<String>> e : valid.entrySet()) {
            String v = sel.get(e.getKey());
            if (v == null || v.isBlank()) errors.add("Choose an option for " + e.getKey() + " (" + e.getValue() + ").");
            else if (!e.getValue().contains(v)) errors.add(e.getKey() + ": " + v + " is not an option (" + e.getValue() + ").");
        }
        for (String k : sel.keySet()) if (!valid.containsKey(k)) errors.add("Unknown characteristic " + k + ".");
        for (Map<String, Object> l : Data.lines(f.data())) if ("EXCLUDE".equals(Data.str(l, "action")) && Data.str(l, "value").equals(sel.get(Data.str(l, "characteristic"))) && Data.str(l, "otherValue").equals(sel.get(Data.str(l, "otherCharacteristic"))))
            errors.add(Data.str(l, "characteristic") + " = " + Data.str(l, "value") + " cannot be combined with " + Data.str(l, "otherCharacteristic") + " = " + Data.str(l, "otherValue") + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Map<String, Object>> comps = new LinkedHashMap<>();
        for (PlmApi.Component c : bom.components()) comps.put(c.material(), Data.mapOf("component", c.material(), "qty", Qty.of(c.qtyMilli()), "uom", c.uom(), "scrapBp", c.scrapBp()));
        List<String> applied = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(f.data())) {
            String action = Data.str(l, "action"), ch = Data.str(l, "characteristic");
            if ("EXCLUDE".equals(action) || "NONE".equals(action) || !Data.str(l, "value").equals(sel.get(ch))) continue;
            String comp = Data.str(l, "component"), repl = Data.str(l, "replaces");
            switch (action) {
                case "ADD" -> {
                    if (comps.containsKey(comp)) errors.add(ch + " = " + Data.str(l, "value") + ": component " + comp + " is already in the BOM.");
                    else comps.put(comp, Data.mapOf("component", comp, "qty", l.get("qty"), "uom", l.get("uom") == null ? bom.uom() : l.get("uom"), "scrapBp", 0L));
                }
                case "REPLACE" -> {
                    Map<String, Object> old = comps.remove(repl);
                    if (old == null) errors.add(ch + " = " + Data.str(l, "value") + ": the base component " + repl + " is not in the BOM (or an earlier option already replaced it).");
                    else comps.put(comp, Data.mapOf("component", comp, "qty", l.get("qty") == null ? old.get("qty") : l.get("qty"), "uom", l.get("uom") == null ? old.get("uom") : l.get("uom"), "scrapBp", old.get("scrapBp")));
                }
                case "REMOVE" -> { if (comps.remove(repl) == null) errors.add(ch + " = " + Data.str(l, "value") + ": the base component " + repl + " is not in the BOM."); }
                default -> { }
            }
            applied.add(ch + " = " + Data.str(l, "value") + " (" + action + ")");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return Data.mapOf("family", f.number(), "baseBom", bom.number(), "baseVersion", bom.version(), "baseMaterial", base, "plant", plant, "baseQty", Qty.of(bom.baseQtyMilli()), "uom", bom.uom(), "selections", new TreeMap<>(sel), "applied", applied, "components", new ArrayList<>(comps.values()));
    }

    /** Creates the draft BOM of one configured variant for the material that represents it (one BOM version per configuration). */
    @Transactional
    public Doc createVariantBom(String family, Map<String, String> selections, String variantMaterial, String version, String validFrom, Principal by) {
        if (PlmDesignRules.blank(variantMaterial) || PlmDesignRules.blank(version) || PlmDesignRules.blank(validFrom)) throw new PlatformException.Invalid("Give the variant material, the version and the date it is valid from.");
        Map<String, Object> r = resolve(family, selections, LocalDate.parse(validFrom), by);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("material", variantMaterial); h.put("plant", r.get("plant")); h.put("version", version); h.put("validFrom", validFrom); h.put("baseQty", r.get("baseQty")); h.put("uom", r.get("uom")); h.put("family", family);
        h.put("note", "Variant of " + r.get("baseMaterial") + " from base BOM " + r.get("baseBom") + ": " + r.get("selections"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> lines = (List<Map<String, Object>>) r.get("components");
        Doc bom = engine.create("plm", PlmDocTypes.BOM, h, lines, by);
        Doc fam = engine.get("plm", PlmDocTypes.VARFAMILY, family, by);
        engine.follow(fam, PlmDocTypes.BOM, bom.number(), fam.companyCode(), by.username());
        return bom;
    }

    /** BOMs created from a family, with the options they were configured with. */
    public List<Map<String, Object>> variants(String family) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc b : store().list(RecordStore.Query.of(PlmDocTypes.BOM).data("family", family).limit(1000)))
            out.add(Data.mapOf("bom", b.number(), "material", Data.str(b.data(), "material"), "version", Data.str(b.data(), "version"), "status", b.status(), "note", Data.str(b.data(), "note")));
        return out;
    }
}
