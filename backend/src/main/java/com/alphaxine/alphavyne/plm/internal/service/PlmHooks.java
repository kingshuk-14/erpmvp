package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import java.util.Map;
import org.springframework.stereotype.Component;

public final class PlmHooks {
    private PlmHooks() {}

    @Component
    public static class BomHook implements DocHook {
        private final PlmService s;
        public BomHook(PlmService s) { this.s = s; }
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.BOM; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.bomBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "release".equals(a) ? s.release(d, PlmDocTypes.BOM, p) : d; }
    }

    @Component
    public static class RoutingHook implements DocHook {
        private final PlmService s;
        public RoutingHook(PlmService s) { this.s = s; }
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.ROUTING; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.routingBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "release".equals(a) ? s.release(d, PlmDocTypes.ROUTING, p) : d; }
    }

    @Component
    public static class ChangeHook implements DocHook {
        private final PlmDesignRules s;
        public ChangeHook(PlmDesignRules s) { this.s = s; }
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.CHANGE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.changeBeforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.changeOnTransition(d, a, p); }
    }

    @Component
    public static class ChangeRequestHook implements DocHook {
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.CHANGEREQ; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return creating && Data.str(d.data(), "requestedBy") == null ? d.put("requestedBy", by.username()) : d; }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if ("reject".equals(a)) return d.put("rejectedReason", Data.str(p, "reason"));
            if ("convert".equals(a)) return d.put("change", Data.str(p, "change"));
            return d;
        }
    }

    @Component
    public static class BaselineHook implements DocHook {
        private final PlmDesignRules s;
        public BaselineHook(PlmDesignRules s) { this.s = s; }
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.BASELINE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.baselineBeforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.baselineOnTransition(d, a, p, by); }
    }

    @Component
    public static class VariantFamilyHook implements DocHook {
        private final PlmDesignRules s;
        public VariantFamilyHook(PlmDesignRules s) { this.s = s; }
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.VARFAMILY; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.familyBeforeSave(d); }
    }

    @Component
    public static class DocumentHook implements DocHook {
        private final DocumentControlService s;
        public DocumentHook(DocumentControlService s) { this.s = s; }
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.DOCUMENT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.act(d, a, p, by); }
    }

    @Component
    public static class MbomHook implements DocHook {
        private final MbomService s;
        public MbomHook(MbomService s) { this.s = s; }
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.MBOMXFORM; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, by, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.act(d, a, p, by); }
    }

    @Component
    public static class StdPartHook implements DocHook {
        private final StandardPartService s;
        public StdPartHook(StandardPartService s) { this.s = s; }
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.STDPART; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.act(d, a, p, by); }
    }

    @Component
    public static class RequirementHook implements DocHook {
        private final TraceabilityService s;
        public RequirementHook(TraceabilityService s) { this.s = s; }
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.REQUIREMENT; }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.requirementAct(d, a, p, by); }
    }

    @Component
    public static class TraceLinkHook implements DocHook {
        private final TraceabilityService s;
        public TraceLinkHook(TraceabilityService s) { this.s = s; }
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.TRACELINK; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.linkBeforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.linkAct(d, a, p, by); }
    }

    @Component
    public static class AsBuiltHook implements DocHook {
        private final AsBuiltService s;
        public AsBuiltHook(AsBuiltService s) { this.s = s; }
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.ASBUILT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, by, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.act(d, a, p, by); }
    }

    @Component
    public static class GenDesignHook implements DocHook {
        private final BomExtractionService s;
        public GenDesignHook(BomExtractionService s) { this.s = s; }
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.GENDESIGN; }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            return switch (a) { case "generate" -> s.generate(d, by); case "decide" -> s.decide(d, p, by); case "close" -> s.close(d); default -> d; };
        }
    }

    @Component
    public static class BomExtractHook implements DocHook {
        @Override public String module() { return "plm"; }
        @Override public String kind() { return PlmDocTypes.BOMXTRACT; }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "confirm".equals(a) ? d.put("bom", Data.str(p, "bom")).put("confirmedBy", by.username()) : d; }
    }
}
