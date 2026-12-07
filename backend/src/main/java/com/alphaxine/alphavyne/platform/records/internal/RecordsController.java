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

    public RecordsController(DocEngine engine, ReferenceService refs) {
        this.engine = engine;
        this.refs = refs;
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
