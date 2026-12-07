package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmMaterialsDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** DocEngine hooks of classification, e-catalogue and punch-out documents. */
public final class MmMaterialsHooks {
    private MmMaterialsHooks() {}

    @Component
    public static class ClassifyHook implements DocHook {
        private final ClassificationService s;
        public ClassifyHook(ClassificationService s) { this.s = s; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmMaterialsDocTypes.MATCLASSIFY; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
    }

    @Component
    public static class CatalogHook implements DocHook {
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmMaterialsDocTypes.CATALOG; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            String from = Data.str(d.data(), "validFrom"), to = Data.str(d.data(), "validTo");
            if (to != null && LocalDate.parse(to).isBefore(LocalDate.parse(from))) throw new PlatformException.Invalid("The catalogue ends before it starts.");
            java.util.HashSet<String> skus = new java.util.HashSet<>();
            for (Map<String, Object> l : Data.lines(d.data())) if (!skus.add(Data.str(l, "sku"))) throw new PlatformException.Invalid("Article number " + Data.str(l, "sku") + " appears twice in the catalogue.");
            if (Data.lines(d.data()).isEmpty()) throw new PlatformException.Invalid("A catalogue needs at least one item.");
            if (creating && Data.str(d.data(), "source") == null) { Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("source", "MANUAL"); return d.withData(m); }
            return d;
        }
    }

    @Component
    public static class PunchOutHook implements DocHook {
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmMaterialsDocTypes.PUNCHOUT; }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if (!"return".equals(a)) return d;
            if (Data.str(p, "requisition") == null) throw new PlatformException.Invalid("Use the punch-out return screen: the returned cart must become a requisition.");
            Map<String, Object> m = new LinkedHashMap<>(d.data());
            m.put("requisition", Data.str(p, "requisition")); m.put("returnedBy", by.username());
            return d.withData(m);
        }
    }

    @Component
    public static class SubconHook implements DocHook {
        private final SubconRules s;
        public SubconHook(SubconRules s) { this.s = s; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmMaterialsDocTypes.SUBCON; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if (!"release".equals(a)) return d;
            Map<String, Object> m = new LinkedHashMap<>(d.data());
            m.put("po", Data.str(p, "po"));
            return d.withData(m);
        }
    }

    @Component
    public static class ShipmentHook implements DocHook {
        private final TradeService s;
        public ShipmentHook(TradeService s) { this.s = s; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmMaterialsDocTypes.IMPSHIP; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.shipmentBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.shipmentTransition(d, a, p, by.username()); }
    }

    @Component
    public static class LandedHook implements DocHook {
        private final TradeService s;
        public LandedHook(TradeService s) { this.s = s; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmMaterialsDocTypes.LANDEDCOST; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.landedBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.landedTransition(d, a); }
    }
}
