package com.alphaxine.alphavyne.platform.records.api;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;

/**
 * Generic document service driven by {@link DocType}s: numbering, validation, org scope, permissions, status model, approvals, audit, events and
 * document-flow links. Modules add their rules through {@link DocHook}s and call the engine from their controllers and other services.
 */
public interface DocEngine {
    Doc create(String module, String kind, Map<String, Object> header, List<Map<String, Object>> lines, Principal by);

    /** Edit a document in an editable status (optimistic version check when {@code version} is given). */
    /**
     * Validates a header and lines exactly like {@link #create} up to the point where a number would be taken (permission, field types, required fields, enum values,
     * master-data and reference existence, org scope) and writes nothing. Business-rule hooks of the module are NOT run: they run when the document is really created.
     * Returns every problem found (empty = would pass this check). Used by data-migration dry runs.
     */
    default List<String> check(String module, String kind, Map<String, Object> header, List<Map<String, Object>> lines, Principal by) { return List.of(); }

    Doc update(String module, String kind, String number, Map<String, Object> header, List<Map<String, Object>> lines, Long version, Principal by);

    Doc transition(String module, String kind, String number, String action, Map<String, Object> params, Principal by);

    Doc get(String module, String kind, String number, Principal by);

    List<Doc> list(String module, String kind, RecordStore.Query q, Principal by);

    List<DocType> types(String module);

    DocType type(String module, String kind);

    /** Records that {@code from} is followed by {@code to} in the document flow (both are this module's documents or any DocumentRef type:id). */
    void follow(Doc from, String toType, String toId, String companyCode, String actor);
}
