package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.audit.internal.AuditStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public class InMemoryAuditStore implements AuditStore {
    private final List<Row> rows = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void insert(Row r) { rows.add(new Row(rows.size() + 1L, r.at(), r.actor(), r.module(), r.action(), r.objectType(), r.objectId(), r.before(), r.after(), r.detail())); }

    @Override
    public List<Row> query(Filter f) {
        List<Row> out = new ArrayList<>();
        synchronized (rows) {
            for (int i = rows.size() - 1; i >= 0 && out.size() < f.limit(); i--) {
                Row r = rows.get(i);
                if ((f.module() == null || Objects.equals(f.module(), r.module())) && (f.actor() == null || Objects.equals(f.actor(), r.actor()))
                        && (f.objectType() == null || Objects.equals(f.objectType(), r.objectType()))
                        && (f.objectId() == null || Objects.equals(f.objectId(), r.objectId()))) out.add(r);
            }
        }
        return out;
    }
}
