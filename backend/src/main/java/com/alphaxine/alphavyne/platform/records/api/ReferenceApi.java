package com.alphaxine.alphavyne.platform.records.api;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Programmatic access to the reference (configuration) records of every module: importers and change requests create and change them through the same checks,
 * audit and permission rules as the Admin Console.
 */
public interface ReferenceApi {
    RefKind kind(String module, String kind);

    Optional<Doc> find(String module, String kind, String code);

    /** Every problem create or update would raise (field types and the kind's validators); writes nothing. Does not check the permission. */
    List<String> check(String module, String kind, String code, Map<String, Object> fields, boolean creating, Principal by, String source);

    Doc create(String module, String kind, String code, Map<String, Object> fields, boolean active, Principal by, String source);

    Doc update(String module, String kind, String code, Map<String, Object> fields, Boolean active, Principal by, String source);
}
