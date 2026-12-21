package com.alphaxine.alphavyne.platform.audit.internal;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public interface AuditStore {
    record Row(long id, Instant at, String actor, String module, String action, String objectType,
               String objectId, Map<String, Object> before, Map<String, Object> after, String detail) {}

    /** Null filter fields mean "any". Newest first. */
    record Filter(String module, String actor, String objectType, String objectId, int limit, String actionPrefix, Instant from, Instant to) {
        public Filter(String module, String actor, String objectType, String objectId, int limit) { this(module, actor, objectType, objectId, limit, null, null, null); }
    }

    void insert(Row row);

    List<Row> query(Filter filter);

    /** Deletes events older than the cutoff through the controlled purge function (migration audit V2); returns how many. Refuses a cutoff inside the hard floor of the database function. */
    long purgeBefore(Instant cutoff);

    /** Number of events at or after the cutoff and how many are older (for the retention preview). */
    long countBefore(Instant cutoff);
}
