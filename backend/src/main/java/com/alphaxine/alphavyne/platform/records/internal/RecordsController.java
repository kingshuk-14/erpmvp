package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequireAuthenticated;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Document-type descriptors the UI renders forms, lists and action buttons from. Descriptors hold no business data. */
@RestController
@RequestMapping("/api/records")
public class RecordsController {
    public record TypeView(String kind, String label, String documentFlowType, List<DocType.Field> fields, List<DocType.Field> lineFields,
                           List<String> statuses, List<String> editableStatuses, List<DocType.Transition> transitions, String readPermission,
                           String createPermission) {}

    public record Meta(String module, List<TypeView> types, List<RefKind> refKinds) {}

    private final DocEngine engine;
    private final ReferenceService refs;
    private final RecordExportService exports;

    public RecordsController(DocEngine engine, ReferenceService refs, RecordExportService exports) {
        this.engine = engine;
        this.refs = refs;
        this.exports = exports;
    }

    @GetMapping("/export-status")
    @RequireAuthenticated
    public Map<String, Object> exportStatus() { return Map.of("enabled", exports.enabled()); }

    /** CSV of a document list as the caller sees it (needs the kind's read permission, checked by the engine; off until records.export.enabled). */
    @GetMapping("/export/{module}/{kind}")
    @RequireAuthenticated
    public Map<String, Object> export(@PathVariable("module") String module, @PathVariable("kind") String kind, @org.springframework.web.bind.annotation.RequestParam(name = "company", required = false) String company,
                                      @org.springframework.web.bind.annotation.RequestParam(name = "status", required = false) String status, @org.springframework.web.bind.annotation.RequestParam(name = "q", required = false) String q,
                                      @org.springframework.web.bind.annotation.RequestParam(name = "format", required = false) String format) {
        return exports.export(module, kind.toUpperCase(java.util.Locale.ROOT), company, status, q, format, CurrentUser.require());
    }

    /**
     * OData-style list of one document kind (PLATFORM-110): {@code $filter}, {@code $orderby}, {@code $top}, {@code $skip}, {@code $count}, {@code $expand} (linked documents of the page, read as the caller). The kind's read permission, organisation scope, row rules and field masking
     * apply exactly as for the list screens (the engine does that); the filter only narrows what the caller already sees.
     */
    @GetMapping("/query/{module}/{kind}")
    @RequireAuthenticated
    public Map<String, Object> query(@PathVariable("module") String module, @PathVariable("kind") String kind,
                                     @org.springframework.web.bind.annotation.RequestParam(name = "$filter", required = false) String filter,
                                     @org.springframework.web.bind.annotation.RequestParam(name = "$orderby", required = false) String orderby,
                                     @org.springframework.web.bind.annotation.RequestParam(name = "$top", required = false) Integer top,
                                     @org.springframework.web.bind.annotation.RequestParam(name = "$skip", required = false) Integer skip,
                                     @org.springframework.web.bind.annotation.RequestParam(name = "$expand", required = false) String expand) {
        List<com.alphaxine.alphavyne.platform.common.records.Doc> all = engine.list(module, kind.toUpperCase(java.util.Locale.ROOT), com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(kind.toUpperCase(java.util.Locale.ROOT)).limit(5000), CurrentUser.require());
        List<com.alphaxine.alphavyne.platform.common.records.Doc> matched = com.alphaxine.alphavyne.platform.common.records.DocQuery.apply(all, filter, orderby, top, skip);
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("@count", matched.size());
        List<com.alphaxine.alphavyne.platform.common.records.Doc> page = com.alphaxine.alphavyne.platform.common.records.DocQuery.page(matched, top, skip);
        out.put("value", page);
        if (expand != null && !expand.isBlank()) out.put("expanded", QueryExpand.expand(engine, module, kind.toUpperCase(java.util.Locale.ROOT), page, expand, CurrentUser.require()));
        out.put("truncated", all.size() >= 5000);
        return out;
    }

    @GetMapping("/meta/{module}")
    @RequireAuthenticated
    public Meta meta(@PathVariable("module") String module) {
        List<TypeView> types = engine.types(module).stream().map(t -> {
            java.util.List<String> st = new java.util.ArrayList<>(t.statuses());
            if (!st.contains(DocEngineImpl.IN_APPROVAL) && t.transitions().stream().anyMatch(DocType.Transition::approval)) st.add(DocEngineImpl.IN_APPROVAL);
            return new TypeView(t.kind(), t.label(), t.numberKey(), t.fields(), t.lineFields(), st, t.editableStatuses(), t.transitions(), t.readPermission(), t.createPermission());
        }).toList();
        return new Meta(module, types, refs.kinds().stream().filter(k -> k.module().equals(module)).toList());
    }

    /** Pick-list values (code and name) of a configuration kind, for the document forms. */
    @GetMapping("/lookup/{module}/{kind}")
    @RequireAuthenticated
    public List<Map<String, Object>> lookup(@PathVariable("module") String module, @PathVariable("kind") String kind) {
        // An external login (supplier portal: every permission is a *.portal.* one) must not read the company's configuration lists (clauses, country risk, categories...).
        var p = CurrentUser.require();
        if (!p.permissions().isEmpty() && p.permissions().stream().allMatch(c -> c.contains(".portal."))) throw new PlatformException.Forbidden("Pick-lists are not available to external logins.");
        return refs.lookup(module, kind);
    }
}
