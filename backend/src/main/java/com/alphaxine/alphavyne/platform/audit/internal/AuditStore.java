package com.alphaxine.alphavyne.platform.audit.internal;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public interface AuditStore {
    record Row(long id, Instant at, String actor, String module, String action, String objectType,
               String objectId, Map<String, Object> before, Map<String, Object> after, String detail) {}

    /** Null filter fields mean "any". Newest first. */
    record Filter(String module, String actor, String objectType, String objectId, int limit) {}

    void insert(Row row);

    List<Row> query(Filter filter);
}
