package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.plm.api.PlmApi;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.internal.config.PlmConfigKeys;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/** BOM and routing versions: validity, release (superseding the previous version), cycle check and the read API for planning and costing. */
@Service
public class PlmService implements PlmApi {
    private final RecordStores stores;
    private final ConfigApi config;

    public PlmService(RecordStores stores, ConfigApi config) {
        this.stores = stores;
        this.config = config;
    }

    Optional<Doc> frozenBaseline(String material, String plant) {
        return store().list(RecordStore.Query.of(PlmDocTypes.BASELINE).status("FROZEN").data("material", material).limit(50)).stream().filter(x -> plant.equals(Data.str(x.data(), "plant"))).findFirst();
    }

    /** A new BOM or routing version was released for a frozen product with the approved change: the baseline is superseded by that change. */
    private void supersedeBaseline(Doc baseline, String change) {
        Map<String, Object> m = new LinkedHashMap<>(baseline.data()); m.put("supersededBy", change);
        store().update(new Doc(baseline.id(), baseline.kind(), baseline.number(), baseline.companyCode(), "SUPERSEDED", baseline.partnerId(), baseline.docDate(), baseline.currency(), baseline.amount(), m, baseline.createdBy(), baseline.createdAt(), "system", baseline.updatedAt(), baseline.version()));
    }

    RecordStore store() { return stores.of("plm"); }

    private PlmW4Service w4;

    /** Wave W4 rules (optional so that the module works without them; every behaviour is behind a switch that defaults to off). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setW4(PlmW4Service w4) { this.w4 = w4; }

    // ---- BOM -------------------------------------------------------------------------------------------------------------------------------

    public Doc bomBeforeSave(Doc in) {
        Doc d = w4 == null ? in : w4.bomSave(in);
        List<String> errors = new ArrayList<>();
        String product = Data.str(d.data(), "material");
        if (Qty.milli(d.data().get("baseQty")) <= 0) errors.add("The base quantity must be positive.");
        Set<String> seen = new HashSet<>();
        int i = 0;
        List<Map<String, Object>> lines = Data.lines(d.data());
        for (Map<String, Object> l : lines) {
            i++;
            String c = Data.str(l, "component");
            if (c.equals(product)) errors.add("Line " + i + ": a product cannot be a component of itself.");
            if (!seen.add(c)) errors.add("Line " + i + ": component " + c + " appears twice; combine the quantities.");
            long q = Qty.milli(l.get("qty"));
            if (q <= 0) errors.add("Line " + i + ": the quantity must be positive.");
            l.put("qtyMilli", q);
            if (l.get("scrapBp") != null && (Data.lng(l, "scrapBp") < 0 || Data.lng(l, "scrapBp") > 10000)) errors.add("Line " + i + ": scrap must be between 0 and 10000 basis points.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("baseQtyMilli", Qty.milli(d.data().get("baseQty"))); m.put("lines", lines);
        return d.withData(m);
    }

    public Doc routingBeforeSave(Doc in) {
        Doc out = routingBase(in);
        return w4 == null ? out : w4.routingSave(out);
    }

    private Doc routingBase(Doc d) {
        List<String> errors = new ArrayList<>();
        Set<Long> nos = new HashSet<>();
        int i = 0;
        List<Map<String, Object>> lines = Data.lines(d.data());
        for (Map<String, Object> l : lines) {
            i++;
            if (!nos.add(Data.lng(l, "operation"))) errors.add("Line " + i + ": operation number " + Data.lng(l, "operation") + " is used twice.");
            Optional<Doc> wc = store().find("ref." + PlmDocTypes.WORK_CENTRE, Data.str(l, "workCentre"));
            if (wc.isEmpty() || !"ACTIVE".equals(wc.get().status())) errors.add("Line " + i + ": work centre " + Data.str(l, "workCentre") + " is not an active work centre.");
            long run = Qty.milli(l.get("runMinutes")), setup = l.get("setupMinutes") == null ? 0 : Qty.milli(l.get("setupMinutes"));
            if (run < 0 || setup < 0) errors.add("Line " + i + ": minutes must not be negative.");
            l.put("runMinutesMilli", run); l.put("setupMinutesMilli", setup);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("lines", lines);
        return d.withData(m);
    }

    /** Release: the previous released version of the same product and plant becomes obsolete (valid until the day before); a cycle through released BOMs is refused. */
    public Doc release(Doc d, String kind, Map<String, Object> params) {
        String material = Data.str(d.data(), "material"), plant = Data.str(d.data(), "plant");
        LocalDate from = LocalDate.parse(Data.str(d.data(), "validFrom"));
        List<Doc> released = store().list(RecordStore.Query.of(kind).status("RELEASED").data("material", material).limit(500)).stream().filter(x -> plant.equals(Data.str(x.data(), "plant")) && bomClass(x).equals(bomClass(d)) && sameAlternative(x, d)).toList();
        if (PlmDocTypes.BOM.equals(kind)) { if (w4 != null) w4.bomRelease(d); checkMbomGates(d); StandardPartRules.checkBom(store(), config, d); }
        Doc frozen = released.isEmpty() || !config.bool(PlmConfigKeys.FREEZE_REQUIRES_CHANGE, null) ? null : frozenBaseline(material, plant).orElse(null);
        if (!released.isEmpty()) {
            if (config.bool(PlmConfigKeys.REQUIRE_CHANGE, null) || frozen != null) {
                String ch = Data.str(params, "change");
                if (frozen != null) {
                    Doc fc = ch == null ? null : store().find(PlmDocTypes.CHANGE, ch).orElse(null);
                    String target = Data.str(fc == null ? Map.of() : fc.data(), kind.equals(PlmDocTypes.ROUTING) ? "targetRouting" : "targetBom");
                    if (fc == null || !"APPROVED".equals(fc.status()) || !d.number().equals(target))
                        throw new PlatformException.Invalid("Product " + material + " is frozen by baseline " + frozen.number() + "; releasing a new " + kind.toLowerCase() + " version needs an approved engineering change that names it (design freeze, configuration " + PlmConfigKeys.FREEZE_REQUIRES_CHANGE + ").");
                }
                Doc change = ch == null ? null : store().find(PlmDocTypes.CHANGE, ch).orElse(null);
                if (config.bool(PlmConfigKeys.REQUIRE_CHANGE, null)) if (kind.equals(PlmDocTypes.ROUTING)) {
                    if (change == null || !"APPROVED".equals(change.status()) || !d.number().equals(Data.str(change.data(), "targetRouting")))
                        throw new PlatformException.Invalid("Product " + material + " already has a released " + kind.toLowerCase() + "; releasing a new version needs an approved engineering change that names this routing (configuration " + PlmConfigKeys.REQUIRE_CHANGE + ").");
                } else if (change == null || !"APPROVED".equals(change.status()) || !d.number().equals(Data.str(change.data(), "targetBom")))
                    throw new PlatformException.Invalid("Product " + material + " already has a released " + kind.toLowerCase() + "; releasing a new version needs an approved engineering change that names this BOM (configuration " + PlmConfigKeys.REQUIRE_CHANGE + ").");
            }
            for (Doc old : released) {
                LocalDate oldFrom = LocalDate.parse(Data.str(old.data(), "validFrom"));
                if (!from.isAfter(oldFrom)) throw new PlatformException.Invalid("Version " + Data.str(old.data(), "version") + " is valid from " + oldFrom + "; the new version must be valid from a later date.");
            }
            for (Doc old : released) {
                Map<String, Object> m = new LinkedHashMap<>(old.data()); m.put("validTo", from.minusDays(1).toString()); m.put("supersededBy", d.number());
                if (!store().update(new Doc(old.id(), old.kind(), old.number(), old.companyCode(), "OBSOLETE", old.partnerId(), old.docDate(), old.currency(), old.amount(), m, old.createdBy(), old.createdAt(), "system", old.updatedAt(), old.version())))
                    throw new PlatformException.Conflict("Version " + old.number() + " was changed meanwhile; try again.");
            }
        }
        if (PlmDocTypes.BOM.equals(kind)) checkCycle(material, d, new HashSet<>(), 0);
        if (frozen != null) supersedeBaseline(frozen, Data.str(params, "change"));
        return d.put("releasedAt", java.time.Instant.now().toString());
    }

    /** An engineering BOM is kept apart from the manufacturing BOMs that planning, costing and production use; a BOM without a type counts as a manufacturing BOM. */
    static String bomClass(Doc d) {
        if ("EBOM".equals(Data.str(d.data(), "bomType"))) return "EBOM";
        String u = Data.str(d.data(), "usage");
        return u == null || "PRODUCTION".equals(u) ? "MFG" : u;
    }

    /** Alternative BOMs (W4) supersede one another only within the same alternative; without the switch every BOM has the one alternative. */
    private boolean sameAlternative(Doc a, Doc b) { return w4 == null || !w4.on(com.alphaxine.alphavyne.plm.api.PlmW4.CFG_ALTERNATIVES) || PlmW4Service.alternativeOf(a).equals(PlmW4Service.alternativeOf(b)); }

    /** A manufacturing BOM that was derived from an engineering BOM can only be released once its transformation has passed every review gate and been published (PLM-002). */
    private void checkMbomGates(Doc bom) {
        if (!"MBOM".equals(Data.str(bom.data(), "bomType")) || !config.bool(PlmConfigKeys.MBOM_REQUIRE_PUBLISHED, null)) return;
        String x = Data.str(bom.data(), "transformation");
        Doc xf = x == null ? null : store().find(PlmDocTypes.MBOMXFORM, x).orElse(null);
        if (xf == null || !"PUBLISHED".equals(xf.status()))
            throw new PlatformException.Invalid("A manufacturing BOM needs a published EBOM-to-MBOM transformation that has passed every review gate before it can be released (configuration " + PlmConfigKeys.MBOM_REQUIRE_PUBLISHED + ")."
                    + (xf == null ? "" : " Transformation " + xf.number() + " is " + xf.status() + "."));
    }

    private void checkCycle(String product, Doc bom, Set<String> path, int depth) {
        if (depth > 25) throw new PlatformException.Invalid("The structure is more than 25 levels deep; check it for a cycle.");
        path.add(Data.str(bom.data(), "material"));
        for (Map<String, Object> l : Data.lines(bom.data())) {
            String c = Data.str(l, "component");
            if (path.contains(c)) throw new PlatformException.Invalid("Releasing this BOM would create a cycle: " + c + " would contain itself through its own components.");
            Optional<BomView> sub = releasedBom(c, Data.str(bom.data(), "plant"), LocalDate.now());
            if (sub.isPresent()) checkCycle(product, store().find(PlmDocTypes.BOM, sub.get().number()).orElseThrow(), new HashSet<>(path), depth + 1);
        }
    }

    private Optional<Doc> valid(String kind, String material, String plant, LocalDate on) {
        if (PlmDocTypes.BOM.equals(kind) && w4 != null && w4.on(com.alphaxine.alphavyne.plm.api.PlmW4.CFG_ALTERNATIVES)) {
            Doc p = w4.primary(w4.validBoms(material, plant, on));
            if (p != null) return Optional.of(p);
        }
        return store().list(RecordStore.Query.of(kind).data("material", material).limit(500)).stream()
                .filter(x -> ("RELEASED".equals(x.status()) || "OBSOLETE".equals(x.status())) && plant.equals(Data.str(x.data(), "plant")) && !"EBOM".equals(Data.str(x.data(), "bomType")) && PlmW4Service.planning(x))
                .filter(x -> !LocalDate.parse(Data.str(x.data(), "validFrom")).isAfter(on) && (Data.str(x.data(), "validTo") == null || !LocalDate.parse(Data.str(x.data(), "validTo")).isBefore(on)))
                .max(java.util.Comparator.comparing(x -> Data.str(x.data(), "validFrom")));
    }

    @Override
    public List<String> productsWithReleasedBom(String plant, LocalDate on) {
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        for (Doc d : store().list(RecordStore.Query.of(PlmDocTypes.BOM).limit(20000))) {
            String m = Data.str(d.data(), "material");
            if (m != null && valid(PlmDocTypes.BOM, m, plant, on).isPresent()) out.add(m);
        }
        return new ArrayList<>(out);
    }

    private Optional<Doc> releasedByNumber(String kind, String number) {
        return store().find(kind, number).filter(x -> "RELEASED".equals(x.status()) || "OBSOLETE".equals(x.status())).filter(x -> !"EBOM".equals(Data.str(x.data(), "bomType")));
    }

    @Override
    public Optional<BomView> bomByNumber(String number) {
        return releasedByNumber(PlmDocTypes.BOM, number).flatMap(d -> bomView(d, Data.str(d.data(), "material"), Data.str(d.data(), "plant")));
    }

    @Override
    public Optional<RoutingView> routingByNumber(String number) {
        return releasedByNumber(PlmDocTypes.ROUTING, number).flatMap(d -> routingView(d, Data.str(d.data(), "material"), Data.str(d.data(), "plant")));
    }

    @Override
    public Optional<BomView> releasedBom(String material, String plant, LocalDate on) {
        return valid(PlmDocTypes.BOM, material, plant, on).flatMap(d -> bomView(d, material, plant));
    }

    private Optional<BomView> bomView(Doc d, String material, String plant) {
        return Optional.of(d).map(x -> {
            List<Component> cs = new ArrayList<>();
            for (Map<String, Object> l : Data.lines(d.data())) cs.add(new Component(Data.str(l, "component"), Qty.milli(l, "qtyMilli") != 0 ? Data.lng(l, "qtyMilli") : Qty.milli(l.get("qty")), Data.str(l, "uom"), l.get("scrapBp") == null ? 0 : Data.lng(l, "scrapBp")));
            return new BomView(d.number(), Data.str(d.data(), "version"), material, plant, Data.lng(d.data(), "baseQtyMilli"), Data.str(d.data(), "uom"), cs);
        });
    }

    @Override
    public Optional<RoutingView> releasedRouting(String material, String plant, LocalDate on) {
        return valid(PlmDocTypes.ROUTING, material, plant, on).flatMap(d -> routingView(d, material, plant));
    }

    private Optional<RoutingView> routingView(Doc d0, String material, String plant) {
        return Optional.of(d0).map(d -> {
            List<Operation> ops = new ArrayList<>();
            for (Map<String, Object> l : Data.lines(d.data())) {
                Doc wc = store().find("ref." + PlmDocTypes.WORK_CENTRE, Data.str(l, "workCentre")).orElse(null);
                ops.add(new Operation(Data.lng(l, "operation"), Data.str(l, "workCentre"), wc == null ? null : Data.str(wc.data(), "costCentre"), Data.str(l, "description"), Data.lng(l, "setupMinutesMilli"), Data.lng(l, "runMinutesMilli")));
            }
            ops.sort(java.util.Comparator.comparingLong(Operation::no));
            return new RoutingView(d.number(), Data.str(d.data(), "version"), material, plant, ops);
        });
    }

    @Override
    public List<WorkCentre> workCentres(String plant) {
        List<WorkCentre> out = new ArrayList<>();
        for (Doc w : store().list(RecordStore.Query.of("ref." + PlmDocTypes.WORK_CENTRE).limit(2000))) {
            if (!"ACTIVE".equals(w.status())) continue;
            if (plant != null && !plant.equals(Data.str(w.data(), "plant"))) continue;
            out.add(new WorkCentre(w.number(), Data.str(w.data(), "name"), Data.str(w.data(), "plant"), Data.lng(w.data(), "capacityHoursPerDay")));
        }
        out.sort(java.util.Comparator.comparing(WorkCentre::code));
        return out;
    }

    /** Released and draft BOMs that use the component, newest valid first (where-used). */
    public List<Map<String, Object>> whereUsed(String component) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc b : store().list(RecordStore.Query.of(PlmDocTypes.BOM).limit(2000))) {
            if (Data.lines(b.data()).stream().anyMatch(l -> component.equals(Data.str(l, "component"))))
                out.add(Data.mapOf("bom", b.number(), "product", Data.str(b.data(), "material"), "plant", Data.str(b.data(), "plant"), "version", Data.str(b.data(), "version"), "status", b.status(), "validFrom", Data.str(b.data(), "validFrom")));
        }
        return out;
    }
}
