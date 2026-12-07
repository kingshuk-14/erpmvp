package com.alphaxine.alphavyne.platform.audit.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Read access to the audit trail for modules that export it (for example quality audit packs). Rows are returned oldest first. */
public interface AuditReader {
    record Entry(long id, Instant at, String actor, String module, String action, String objectType, String objectId, Map<String, Object> before, Map<String, Object> after, String detail) {}

    /** Null filter fields mean "any"; {@code limit} is capped at 100000. */
    List<Entry> read(String module, String objectType, String objectId, int limit);
}
