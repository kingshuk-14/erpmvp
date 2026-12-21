package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.api.PlmW4;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Wave W4 rules of Product Lifecycle: validation of the new BOM, routing and document fields while their switches are on (and refusal of them while off), alternatives, phantoms and item validity in the explosion,
 * document links, classification and check-out. No posting; reads and writes only the module's own documents.
 */
@Service
public class PlmW4Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public PlmW4Service(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    RecordStore store() { return stores.of("plm"); }

    boolean on(String key) { return config.bool(key, null); }

    private void need(String key, String what) {
        if (!on(key)) throw new PlatformException.Invalid(what + " is switched off (configuration " + key + ").");
    }

    private static boolean has(Map<String, Object> m, String k) { Object v = m.get(k); return v != null && !(v instanceof String s && s.isBlank()); }

    LocalDate today() { return LocalDate.now(clock); }

    // ---- BOM ------------------------------------------------------------------------------------------------------------------------------

    public static String alternativeOf(Doc d) { String a = Data.str(d.data(), "alternative"); return a == null || a.isBlank() ? "01" : a.trim(); }

    /** Header and item checks of the W4 additions; refuses them while their switch is off. */
    public Doc bomSave(Doc d) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Map<String, Object>> lines = Data.lines(m);
        boolean ext = m.containsKey("usage") && has(m, "usage") || lines.stream().anyMatch(l -> PlmW4.BOM_LINE_FIELDS.stream().anyMatch(k -> has(l, k)));
        boolean alt = has(m, "alternative") || has(m, "lotFromQty") || has(m, "lotToQty");
        if (ext) need(PlmW4.CFG_BOM_EXT, "BOM usage, item categories, phantoms, item validity and operation assignment");
        if (alt) need(PlmW4.CFG_ALTERNATIVES, "Alternative BOMs");
        List<String> errors = new ArrayList<>();
        if (alt) {
            String a = Data.str(m, "alternative");
            if (a != null && !a.matches("[0-9A-Za-z]{1,4}")) errors.add("The alternative number is 1 to 4 letters or digits.");
            long from = has(m, "lotFromQty") ? Qty.milli(m.get("lotFromQty")) : 0, to = has(m, "lotToQty") ? Qty.milli(m.get("lotToQty")) : 0;
            if (from < 0 || to < 0 || (to > 0 && to < from)) errors.add("The lot-size range of the alternative is not valid.");
            if (has(m, "lotFromQty")) m.put("lotFromMilli", from);
            if (has(m, "lotToQty")) m.put("lotToMilli", to);
        }
        if (ext) {
            String usage = Data.str(m, "usage");
            if (usage != null && ("EBOM".equals(Data.str(m, "bomType")) || "MBOM".equals(Data.str(m, "bomType"))) && !"PRODUCTION".equals(usage)) errors.add("The usage " + usage + " cannot be combined with an engineering or manufacturing BOM type.");
            int i = 0;
            java.util.Set<Long> itemNos = new java.util.HashSet<>();
            for (Map<String, Object> l : lines) {
                i++;
                String cat = Data.str(l, "itemCategory");
                if (cat != null && !Set.of("STOCK", "NON_STOCK", "DOCUMENT").contains(cat)) errors.add("Line " + i + ": unknown item category " + cat + ".");
                if ("DOCUMENT".equals(cat) && !has(l, "document")) errors.add("Line " + i + ": a document item names the document.");
                if (has(l, "document") && store().find(PlmDocTypes.DOCUMENT, Data.str(l, "document")).isEmpty()) errors.add("Line " + i + ": document " + Data.str(l, "document") + " does not exist.");
                if (Data.bool(l, "phantom") && ("NON_STOCK".equals(cat) || "DOCUMENT".equals(cat))) errors.add("Line " + i + ": only a stock item can be a phantom assembly.");
                LocalDate f = has(l, "itemValidFrom") ? LocalDate.parse(Data.str(l, "itemValidFrom")) : null, t = has(l, "itemValidTo") ? LocalDate.parse(Data.str(l, "itemValidTo")) : null;
                if (f != null && t != null && t.isBefore(f)) errors.add("Line " + i + ": the item is valid to a date before it is valid from.");
                if (has(l, "operation") && Data.lng(l, "operation") <= 0) errors.add("Line " + i + ": the operation number must be positive.");
                if (has(l, "itemNo") && !itemNos.add(Data.lng(l, "itemNo"))) errors.add("Line " + i + ": item number " + Data.lng(l, "itemNo") + " is used twice.");
            }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        m.put("lines", lines);
        return d.withData(m);
    }

    /** At release: an item assigned to an operation names an operation of the released routing, when the product has one. */
    public void bomRelease(Doc d) {
        if (!on(PlmW4.CFG_BOM_EXT)) return;
        List<Map<String, Object>> assigned = Data.lines(d.data()).stream().filter(l -> has(l, "operation")).toList();
        if (assigned.isEmpty()) return;
        Optional<Doc> rt = store().list(RecordStore.Query.of(PlmDocTypes.ROUTING).status("RELEASED").data("material", Data.str(d.data(), "material")).limit(50)).stream().filter(r -> Data.str(d.data(), "plant").equals(Data.str(r.data(), "plant"))).findFirst();
        if (rt.isEmpty()) return;
        Set<Long> ops = new java.util.HashSet<>();
        for (Map<String, Object> l : Data.lines(rt.get().data())) ops.add(Data.lng(l, "operation"));
        for (Map<String, Object> l : assigned) if (!ops.contains(Data.lng(l, "operation"))) throw new PlatformException.Invalid("Component " + Data.str(l, "component") + " is assigned to operation " + Data.lng(l, "operation") + ", which routing " + rt.get().number() + " does not have.");
    }

    /** Which of the valid released BOMs a lot of this size uses: the alternative whose range holds the lot, else the lowest alternative without a range. */
    public Optional<Doc> selectBom(String material, String plant, LocalDate on, long lotMilli) {
        List<Doc> valid = validBoms(material, plant, on);
        Optional<Doc> ranged = valid.stream().filter(b -> has(b.data(), "lotFromQty") || has(b.data(), "lotToQty")).filter(b -> lotMilli >= Data.lng(b.data(), "lotFromMilli") && (Data.lng(b.data(), "lotToMilli") == 0 || lotMilli <= Data.lng(b.data(), "lotToMilli")))
                .min(Comparator.comparing(PlmW4Service::alternativeOf));
        if (ranged.isPresent()) return ranged;
        return valid.stream().filter(b -> !has(b.data(), "lotFromQty") && !has(b.data(), "lotToQty")).min(Comparator.comparing(PlmW4Service::alternativeOf));
    }

    /** Released (or superseded, still valid on the date) planning BOMs: every alternative, newest valid-from per alternative. */
    List<Doc> validBoms(String material, String plant, LocalDate on) {
        Map<String, Doc> best = new LinkedHashMap<>();
        for (Doc x : store().list(RecordStore.Query.of(PlmDocTypes.BOM).data("material", material).limit(500))) {
            if (!("RELEASED".equals(x.status()) || "OBSOLETE".equals(x.status())) || !plant.equals(Data.str(x.data(), "plant")) || !planning(x)) continue;
            if (LocalDate.parse(Data.str(x.data(), "validFrom")).isAfter(on) || (Data.str(x.data(), "validTo") != null && LocalDate.parse(Data.str(x.data(), "validTo")).isBefore(on))) continue;
            best.merge(alternativeOf(x), x, (a, b) -> Data.str(a.data(), "validFrom").compareTo(Data.str(b.data(), "validFrom")) >= 0 ? a : b);
        }
        return new ArrayList<>(best.values());
    }

    /** True for a BOM that planning, costing and production use. */
    public static boolean planning(Doc d) {
        String u = Data.str(d.data(), "usage");
        return !"EBOM".equals(Data.str(d.data(), "bomType")) && (u == null || "PRODUCTION".equals(u));
    }

    /** With alternatives on, the BOM the existing consumers (planning, costing) read is the lowest alternative that has no lot-size range. */
    public Doc primary(List<Doc> candidates) {
        if (!on(PlmW4.CFG_ALTERNATIVES)) return null;
        return candidates.stream().filter(b -> !has(b.data(), "lotFromQty") && !has(b.data(), "lotToQty")).min(Comparator.comparing(PlmW4Service::alternativeOf)).orElse(null);
    }

    // ---- routing --------------------------------------------------------------------------------------------------------------------------

    public Doc routingSave(Doc d) {
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.stream().noneMatch(l -> PlmW4.ROUTING_LINE_FIELDS.stream().anyMatch(k -> has(l, k)))) return d;
        need(PlmW4.CFG_ROUTING_EXT, "Queue, wait and move times, control keys and inspection plan links");
        List<String> errors = new ArrayList<>();
        int i = 0;
        for (Map<String, Object> l : lines) {
            i++;
            for (String k : List.of("queueMinutes", "waitMinutes", "moveMinutes")) {
                if (!has(l, k)) continue;
                long v = Qty.milli(l.get(k));
                if (v < 0) errors.add("Line " + i + ": " + k + " must not be negative.");
                l.put(k + "Milli", v);
            }
            if ("MILESTONE".equals(Data.str(l, "controlKey")) && (Data.lng(l, "runMinutesMilli") > 0 || Data.lng(l, "setupMinutesMilli") > 0)) errors.add("Line " + i + ": a milestone operation carries no setup or run time.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("lines", lines);
        return d.withData(m);
    }

    // ---- documents ------------------------------------------------------------------------------------------------------------------------

    private static Map<String, String> pairs(String text, char sep) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text != null) for (String l : text.split("\\R")) { int i = l.indexOf(sep); if (i > 0) out.put(l.substring(0, i).trim().toUpperCase(Locale.ROOT), l.substring(i + 1).trim()); }
        return out;
    }

    public Doc documentSave(Doc d) {
        Map<String, Object> m = d.data();
        if (!has(m, "classCode") && !has(m, "characteristics")) return d;
        need(PlmW4.CFG_DOC_CLASSES, "Document classification");
        String cls = Data.str(m, "classCode");
        Map<String, String> values = pairs(Data.str(m, "characteristics"), '=');
        if (cls == null) throw new PlatformException.Invalid("Characteristics need a class.");
        Doc c = store().find("ref." + PlmW4.DOC_CLASS, cls).orElse(null);
        if (c == null || !"ACTIVE".equals(c.status())) throw new PlatformException.Invalid("Document class " + cls + " does not exist or is switched off.");
        Map<String, String> defs = pairs(Data.str(c.data(), "characteristics"), ':');
        List<String> errors = new ArrayList<>();
        for (var e : values.entrySet()) {
            String type = defs.get(e.getKey());
            if (type == null) { errors.add("Class " + cls + " has no characteristic " + e.getKey() + "."); continue; }
            if (type.equalsIgnoreCase("NUMBER")) { try { new BigDecimal(e.getValue()); } catch (NumberFormatException x) { errors.add("Characteristic " + e.getKey() + " must be a number."); } }
            else if (type.toUpperCase(Locale.ROOT).startsWith("LIST(") && type.endsWith(")") && !List.of(type.substring(5, type.length() - 1).split("\\|")).contains(e.getValue())) errors.add("Characteristic " + e.getKey() + " must be one of " + type.substring(5, type.length() - 1).replace("|", ", ") + ".");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private static final Set<String> LOCKED_ACTIONS = Set.of("add_revision", "markup", "resolve_markup", "release");

    /** Check-out and check-in; while a draft is checked out, changes by anybody else are refused. Returns null when the action is not one of this wave's. */
    public Doc documentAct(Doc d, String action, Map<String, Object> p, Principal by) {
        if ("checkout".equals(action)) {
            need(PlmW4.CFG_CHECKOUT, "Check-out");
            String holder = Data.str(d.data(), "checkedOutBy");
            if (holder != null && !holder.equals(by.username())) throw new PlatformException.Conflict("Document " + d.number() + " is checked out by " + holder + ".");
            return d.put("checkedOutBy", by.username()).put("checkedOutAt", java.time.Instant.now(clock).toString());
        }
        if ("checkin".equals(action)) {
            need(PlmW4.CFG_CHECKOUT, "Check-in");
            String holder = Data.str(d.data(), "checkedOutBy");
            if (holder == null) throw new PlatformException.Conflict("Document " + d.number() + " is not checked out.");
            if (!holder.equals(by.username()) && !Data.bool(p, "override")) throw new PlatformException.Conflict("Document " + d.number() + " is checked out by " + holder + "; only they, or an override, can check it in.");
            Map<String, Object> m = new LinkedHashMap<>(d.data()); m.remove("checkedOutBy"); m.remove("checkedOutAt"); m.put("lastCheckIn", Data.mapOf("by", by.username(), "at", java.time.Instant.now(clock).toString(), "overridden", !holder.equals(by.username())));
            return d.withData(m);
        }
        if (LOCKED_ACTIONS.contains(action) && on(PlmW4.CFG_CHECKOUT)) {
            String holder = Data.str(d.data(), "checkedOutBy");
            if (holder != null && !holder.equals(by.username())) throw new PlatformException.Conflict("Document " + d.number() + " is checked out by " + holder + "; it cannot be changed until they check it in.");
        }
        return null;
    }

    public boolean documentVisible(Doc d, Principal by) {
        if (!on(PlmW4.CFG_DOC_SCOPE)) return true;
        String c = Data.str(d.data(), "docClass");
        return c != null && by.canAccess(PlmW4.SCOPE_DOC_CLASS, c);
    }

    // ---- document links -------------------------------------------------------------------------------------------------------------------

    public Doc linkSave(Doc d, boolean creating) {
        need(PlmW4.CFG_DOCLINKS, "Document links");
        String doc = Data.str(d.data(), "document"), type = Data.str(d.data(), "objectType"), key = Data.str(d.data(), "objectKey");
        Doc target = store().find(PlmDocTypes.DOCUMENT, doc).orElseThrow(() -> new PlatformException.Invalid("Document " + doc + " does not exist."));
        if ("OBSOLETE".equals(target.status())) throw new PlatformException.Invalid("Document " + doc + " is obsolete and cannot be linked.");
        String kind = switch (type) { case "BOM" -> PlmDocTypes.BOM; case "ROUTING" -> PlmDocTypes.ROUTING; case "CHANGE" -> PlmDocTypes.CHANGE; default -> null; };
        if (kind != null && store().find(kind, key).isEmpty()) throw new PlatformException.Invalid(type + " " + key + " does not exist.");
        if (creating) for (Doc o : store().list(RecordStore.Query.of(PlmW4.DOCLINK).status("ACTIVE").data("document", doc).limit(1000)))
            if (type.equals(Data.str(o.data(), "objectType")) && key.equals(Data.str(o.data(), "objectKey"))) throw new PlatformException.Conflict("Document " + doc + " is already linked to " + type + " " + key + " (" + o.number() + ").");
        return d;
    }
}
