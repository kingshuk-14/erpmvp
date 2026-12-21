package com.alphaxine.alphavyne.platform.records.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;

/**
 * Business rules of one reference (configuration) kind that field typing cannot express: ranges, cross-record checks, uniqueness, existence of master data. Called by the
 * reference service on every create and change (Admin Console, importers, change requests) inside the same transaction, after the field types were checked.
 * Return every problem found; an empty list accepts the record. A validator never writes.
 */
public interface RefValidator {
    /** Owning module (lower case). */
    String module();

    /** The reference kind this validator serves. */
    String kind();

    /**
     * @param code     the record's code (upper case)
     * @param data     the cleaned fields about to be stored
     * @param previous the stored fields before a change, null on create
     * @param active   whether the record will be active
     * @param source   null for a direct change; "CHANGE_REQUEST:&lt;number&gt;" when an approved change request applies it
     */
    record Ctx(String code, Map<String, Object> data, Map<String, Object> previous, boolean creating, boolean active, Principal by, String source) {}

    List<String> validate(Ctx cx);
}
