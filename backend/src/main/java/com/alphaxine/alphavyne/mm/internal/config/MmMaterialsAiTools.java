package com.alphaxine.alphavyne.mm.internal.config;

import com.alphaxine.alphavyne.mm.api.MmMaterialsDocTypes;
import com.alphaxine.alphavyne.mm.internal.service.CatalogueFlows;
import com.alphaxine.alphavyne.mm.internal.service.ClassificationService;
import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Copilot tools for classification and e-catalogue search (read-only, run as the asking user). */
public final class MmMaterialsAiTools {
    private MmMaterialsAiTools() {}

    private static String s(Map<String, Object> a, String k) { return a.get(k) instanceof String v && !v.isBlank() ? v.trim() : null; }

    @Component
    public static class SearchByCharacteristic implements AiTool {
        private final ClassificationService c;
        public SearchByCharacteristic(ClassificationService c) { this.c = c; }
        @Override public String name() { return "mm.search_materials_by_characteristic"; }
        @Override public String description() { return "Find classified materials by class (including subclasses) and one characteristic, e.g. thread size = M8 or length >= 50."; }
        @Override public String requiredPermission() { return MmMaterialsDocTypes.P_CLASS_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("class", "string", "Class code", false), new Param("characteristic", "string", "Characteristic code", false), new Param("op", "string", "EQ, NE, GT, GE, LT, LE, CONTAINS or IN", false), new Param("value", "string", "Value to compare with", false)); }
        @Override public Object execute(Map<String, Object> args, Principal caller) {
            List<Map<String, Object>> rows = c.search(new ClassificationService.Search(null, s(args, "class"), s(args, "characteristic"), s(args, "op"), s(args, "value"), null));
            return Data.mapOf("count", (long) rows.size(), "rows", rows);
        }
    }

    @Component
    public static class SearchCatalogue implements AiTool {
        private final CatalogueFlows f;
        public SearchCatalogue(CatalogueFlows f) { this.f = f; }
        @Override public String name() { return "mm.search_catalogue"; }
        @Override public String description() { return "Search active e-catalogue items (indirect/MRO) by article number or description; shows price, unit, vendor and whether the item can be ordered."; }
        @Override public String requiredPermission() { return "mm.catalog.read"; }
        @Override public List<Param> parameters() { return List.of(new Param("text", "string", "Article number or words of the description", false), new Param("vendor", "string", "Vendor number", false)); }
        @Override public Object execute(Map<String, Object> args, Principal caller) {
            List<Map<String, Object>> rows = f.search(s(args, "text"), s(args, "vendor"), caller);
            return Data.mapOf("count", (long) rows.size(), "rows", rows);
        }
    }
}
