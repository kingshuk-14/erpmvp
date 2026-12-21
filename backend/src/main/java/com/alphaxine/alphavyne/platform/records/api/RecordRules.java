package com.alphaxine.alphavyne.platform.records.api;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cross-cutting rules the {@link DocEngine} applies to EVERY document kind, driven by configuration rather than by code in each module (field masking PLATFORM-006, own/team rows 007,
 * country field rules 093, scope-limited fields 003, external numbers 038, module activation per company 036, duplicate detection 137). Every default is "no rule".
 */
public interface RecordRules {
    /** Fields of the kind the caller may not see; their values are replaced by {@link #MASK} on every read, list and result. */
    default Set<String> maskedFields(String module, String kind, Principal by) { return Set.of(); }

    /** The fields masked on THIS document (state-dependent masking, for example prices of a sealed bid before the commercial opening). Defaults to the kind-wide set. A field named "amount" blanks the document's amount. */
    default Set<String> maskedFields(String module, String kind, Doc d, Principal by) { return maskedFields(module, kind, by); }

    String MASK = "***";

    /** False hides the document from the caller (own/team rows). Applied together with org scope and the kind's own hooks. */
    default boolean rowVisible(String module, String kind, Doc d, Principal by) { return true; }

    /** Problems with the data about to be saved: country-specific patterns, values outside the caller's scope, duplicates. Empty = fine. */
    default List<String> validate(String module, String kind, Map<String, Object> data, Doc existing, Principal by) { return List.of(); }

    /** The number the caller supplied for a legacy/external range, or null to let numbering assign one. */
    default String externalNumber(String module, String kind, Map<String, Object> data) { return null; }

    /** False when the module is switched off for the company (the refusal names it). */
    default boolean moduleActive(String module, String companyCode) { return true; }
}
