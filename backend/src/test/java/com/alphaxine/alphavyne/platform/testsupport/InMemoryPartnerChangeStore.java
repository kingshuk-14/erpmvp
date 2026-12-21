package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.masterdata.internal.PartnerChangeStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Test double of the partner change-request table. */
@Component
public class InMemoryPartnerChangeStore implements PartnerChangeStore {
    private final Map<Long, Change> rows = new LinkedHashMap<>();
    private long seq;

    @Override public synchronized Change insert(String partnerNumber, String requestedBy, Instant at, String payloadJson) {
        Change c = new Change(++seq, partnerNumber, requestedBy, at, payloadJson, "PENDING", null, null, null);
        rows.put(c.id(), c);
        return c;
    }

    @Override public synchronized Optional<Change> find(long id) { return Optional.ofNullable(rows.get(id)); }

    @Override public synchronized List<Change> list(String status, int limit) {
        List<Change> out = new ArrayList<>(rows.values());
        out.removeIf(c -> status != null && !status.equals(c.status()));
        java.util.Collections.reverse(out);
        return out.size() > limit ? out.subList(0, limit) : out;
    }

    @Override public synchronized boolean decide(long id, String status, String by, Instant at, String comment) {
        Change c = rows.get(id);
        if (c == null || !"PENDING".equals(c.status())) return false;
        rows.put(id, new Change(id, c.partnerNumber(), c.requestedBy(), c.requestedAt(), c.payload(), status, by, at, comment));
        return true;
    }
}
