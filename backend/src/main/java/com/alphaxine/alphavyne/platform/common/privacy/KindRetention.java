package com.alphaxine.alphavyne.platform.common.privacy;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.Instant;

/** A {@link RetentionTarget} for one log-type kind of a module's record table (optionally only rows in one status, such as READ notifications). */
public abstract class KindRetention implements RetentionTarget {
    private static final int CAP = 5000;
    private final RecordStores stores;
    private final String module, kind, onlyStatus;

    protected KindRetention(RecordStores stores, String module, String kind, String onlyStatus) { this.stores = stores; this.module = module; this.kind = kind; this.onlyStatus = onlyStatus; }

    @Override public long eligible(Instant cutoff) {
        long n = 0;
        RecordStore.Query q = RecordStore.Query.of(kind).limit(CAP);
        if (onlyStatus != null) q = q.status(onlyStatus);
        for (Doc d : stores.of(module).list(q)) if (d.createdAt().isBefore(cutoff)) n++;
        return n;
    }

    @Override public long purge(Instant cutoff) { return stores.of(module).deleteOlderThan(kind, cutoff, onlyStatus); }
}
