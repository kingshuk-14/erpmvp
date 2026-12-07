package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmApi;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.internal.config.PlmConfigKeys;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/** Validation and snapshot rules of the change-management documents (change requests, changes, baselines, variant families). They run inside the document hooks, so they must not depend on the document engine. */
@Service
public class PlmDesignRules {
    private final RecordStores stores;
    private final PlmService plm;
    private final ConfigApi config;

    public PlmDesignRules(RecordStores stores, PlmService plm, ConfigApi config) { this.stores = stores; this.plm = plm; this.config = config; }

    RecordStore store() { return stores.of("plm"); }

    static boolean blank(String s) { return s == null || s.isBlank(); }

    /** A change created from a request may name its new BOM or routing later; it cannot be submitted without one. */
    public Doc changeBeforeSave(Doc d, boolean creating) {
        String req = Data.str(d.data(), "request");
        boolean targets = Data.str(d.data(), "targetBom") != null || Data.str(d.data(), "targetRouting") != null;
        if (creating && config.bool(PlmConfigKeys.REQUIRE_REQUEST, null)) {
            Doc cr = req == null ? null : store().find(PlmDocTypes.CHANGEREQ, req).orElse(null);
            if (cr == null || !("ACCEPTED".equals(cr.status()) || "CONVERTED".equals(cr.status())))
                throw new PlatformException.Invalid("A change can only be created from an accepted engineering change request (configuration " + PlmConfigKeys.REQUIRE_REQUEST + ").");
        }
        if (!targets && req == null) throw new PlatformException.Invalid("Name the new BOM version or the new routing version this change introduces.");
        String type = Data.str(d.data(), "effectivityType");
        if ("SERIAL".equals(type) && blank(Data.str(d.data(), "effectiveFrom"))) throw new PlatformException.Invalid("Serial effectivity needs the serial number from which the change is effective.");
        if ("LOT".equals(type) && blank(Data.str(d.data(), "effectiveLots"))) throw new PlatformException.Invalid("Lot effectivity needs at least one lot or batch.");
        return d;
    }

    public Doc changeOnTransition(Doc d, String action, Map<String, Object> p) {
        if ("submit".equals(action) && Data.str(d.data(), "targetBom") == null && Data.str(d.data(), "targetRouting") == null) throw new PlatformException.Invalid("Name the new BOM version or the new routing version this change introduces before submitting it.");
        if ("reject".equals(action)) return d.put("rejectedReason", Data.str(p, "reason"));
        return d;
    }


    Map<String, Object> structureOf(String material, String plant, LocalDate on) {
        Map<String, Object> s = new LinkedHashMap<>();
        plm.releasedBom(material, plant, on).ifPresent(b -> {
            List<Map<String, Object>> cs = new ArrayList<>();
            for (PlmApi.Component c : b.components()) cs.add(Data.mapOf("component", c.material(), "qtyMilli", c.qtyMilli(), "uom", c.uom(), "scrapBp", c.scrapBp()));
            s.put("bom", Data.mapOf("number", b.number(), "version", b.version(), "baseQtyMilli", b.baseQtyMilli(), "uom", b.uom(), "components", cs));
        });
        plm.releasedRouting(material, plant, on).ifPresent(r -> {
            List<Map<String, Object>> ops = new ArrayList<>();
            for (PlmApi.Operation o : r.operations()) ops.add(Data.mapOf("no", o.no(), "workCentre", o.workCentre(), "description", o.description(), "setupMinutesMilli", o.setupMinutesMilli(), "runMinutesMilli", o.runMinutesMilli()));
            s.put("routing", Data.mapOf("number", r.number(), "version", r.version(), "operations", ops));
        });
        return s;
    }

    /** Freezing snapshots the released BOM and routing valid today; one frozen baseline per product and plant. */
    public Doc baselineBeforeSave(Doc d, boolean creating) {
        if (!creating) return d;
        String material = Data.str(d.data(), "material"), plant = Data.str(d.data(), "plant");
        LocalDate today = LocalDate.now();
        Map<String, Object> snap = structureOf(material, plant, today);
        if (!snap.containsKey("bom")) throw new PlatformException.Invalid("Product " + material + " has no released BOM valid today in plant " + plant + ": there is nothing to freeze.");
        Optional<Doc> open = plm.frozenBaseline(material, plant);
        if (open.isPresent()) throw new PlatformException.Conflict("Product " + material + " is already frozen by baseline " + open.get().number() + ". Lift that freeze, or implement an approved change, before freezing again.");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("snapshot", snap); m.put("frozenOn", today.toString());
        return d.withData(m);
    }

    public Doc baselineOnTransition(Doc d, String action, Map<String, Object> p, Principal by) {
        if ("thaw".equals(action)) return d.put("thawedReason", Data.str(p, "reason")).put("thawedBy", by.username());
        return d;
    }

    public Doc familyBeforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        int i = 0;
        Map<String, Set<String>> values = new TreeMap<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            String action = Data.str(l, "action"), ch = Data.str(l, "characteristic"), v = Data.str(l, "value");
            if (List.of("ADD", "REPLACE").contains(action) && blank(Data.str(l, "component"))) errors.add("Line " + i + ": " + action + " needs the component.");
            if (List.of("REPLACE", "REMOVE").contains(action) && blank(Data.str(l, "replaces"))) errors.add("Line " + i + ": " + action + " needs the base component it replaces or removes.");
            if ("ADD".equals(action) && l.get("qty") == null) errors.add("Line " + i + ": ADD needs a quantity.");
            if ("EXCLUDE".equals(action) && (blank(Data.str(l, "otherCharacteristic")) || blank(Data.str(l, "otherValue")))) errors.add("Line " + i + ": EXCLUDE needs the characteristic and option it cannot be combined with.");
            if (l.get("qty") != null && Qty.milli(l.get("qty")) <= 0) errors.add("Line " + i + ": the quantity must be positive.");
            if (ch != null && v != null) values.computeIfAbsent(ch, k -> new java.util.TreeSet<>()).add(v);
        }
        if (Data.lines(d.data()).isEmpty()) errors.add("Add at least one option line.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

}
