package com.alphaxine.alphavyne.platform.records.api;

import java.util.List;
import java.util.Map;

/**
 * Administrator-defined fields on a document type without a code change (CRM-009). The engine passes the {@code custom} map of a document to every policy that serves the type; the policy validates it
 * against the field definitions kept in configuration and returns the cleaned map (unknown or invalid entries become errors). Fields live under the document's {@code custom} key.
 */
public interface CustomFieldPolicy {
    /** True if administrators may define custom fields on this document type. */
    boolean serves(String module, String kind);

    /** Validates and normalises the custom values; adds a message to {@code errors} for each problem. */
    Map<String, Object> clean(String module, String kind, Map<String, Object> raw, List<String> errors);
}
