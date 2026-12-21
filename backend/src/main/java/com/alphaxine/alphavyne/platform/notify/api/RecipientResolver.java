package com.alphaxine.alphavyne.platform.notify.api;

import java.util.List;
import java.util.Map;

/** A module that knows who "the manager of the employee on this document" is offers it as a relation a rule can name (for example hcm.employee_manager). Must not throw for a missing relation: return empty. */
public interface RecipientResolver {
    /** Stable code a rule names, module-prefixed. */
    String relation();

    /** What an admin sees next to the relation code. */
    String description();

    record Context(String module, String kind, String number, Map<String, Object> data, String createdBy) {}

    record Recipient(String username, String email, String language) {}

    List<Recipient> resolve(Context c);
}
