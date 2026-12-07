package com.alphaxine.alphavyne.platform.records.api;

import java.util.List;

/**
 * A kind of configuration (reference) data a module owns, e.g. MM material types or SD pricing procedures. Maintained in the Admin Console;
 * records are keyed by a code, can be switched off but not deleted, and every change is audited. {@code permission} is both the read and
 * update gate for the module's config (read needs {@code *.read}, update {@code *.update} of the same object).
 */
public record RefKind(String module, String kind, String label, List<DocType.Field> fields, String permissionObject) {
    public String readPermission() { return module + "." + permissionObject + ".read"; }

    public String updatePermission() { return module + "." + permissionObject + ".update"; }

    public String storeKind() { return "ref." + kind; }
}
