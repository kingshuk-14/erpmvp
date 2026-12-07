package com.alphaxine.alphavyne.platform.common.records;

import java.util.List;
import java.util.Optional;

/**
 * Persistence of {@link Doc}s in ONE module schema. All methods run in the caller's transaction. Obtain it from {@link RecordStores}.
 */
public interface RecordStore {
    /** Filter for {@link #list}; every null/blank field is ignored. {@code dataKey/dataValue} match a top-level field of {@code data} exactly. */
    record Query(String kind, String companyCode, String status, String partnerId, String text, String dataKey, String dataValue, int limit) {
        public static Query of(String kind) { return new Query(kind, null, null, null, null, null, null, 200); }
        public Query company(String c) { return new Query(kind, c, status, partnerId, text, dataKey, dataValue, limit); }
        public Query status(String s) { return new Query(kind, companyCode, s, partnerId, text, dataKey, dataValue, limit); }
        public Query partner(String p) { return new Query(kind, companyCode, status, p, text, dataKey, dataValue, limit); }
        public Query text(String t) { return new Query(kind, companyCode, status, partnerId, t, dataKey, dataValue, limit); }
        public Query data(String k, String v) { return new Query(kind, companyCode, status, partnerId, text, k, v, limit); }
        public Query limit(int l) { return new Query(kind, companyCode, status, partnerId, text, dataKey, dataValue, l); }
    }

    /** Inserts; throws a 409 {@code PlatformException} if (kind, number) exists. Returns the stored document with id and version 0. */
    Doc insert(Doc d);

    /** Optimistic update on (id, version): returns false if the version is stale. The stored version is incremented. */
    boolean update(Doc d);

    Optional<Doc> find(String kind, String number);

    /** Finds and row-locks the document until the transaction ends. */
    Optional<Doc> findForUpdate(String kind, String number);

    /** Inserts {@code initial} if (kind, number) does not exist yet, then returns the row-locked stored document. */
    Doc getOrCreateForUpdate(Doc initial);

    List<Doc> list(Query q);
}
