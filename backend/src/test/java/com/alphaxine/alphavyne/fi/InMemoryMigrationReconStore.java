package com.alphaxine.alphavyne.fi;

import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconStore;
import com.alphaxine.alphavyne.platform.common.Json;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class InMemoryMigrationReconStore implements MigrationReconStore {
    private final Map<Long, Run> runs = new LinkedHashMap<>();
    private long seq = 0;
    private final Map<Long, Second> seconds = new LinkedHashMap<>();

    @SuppressWarnings("unchecked")
    private static Run copy(Run r) {   // like the database: the report comes back as parsed JSON
        return new Run(r.id(), r.companyCode(), r.cutOverDate(), r.status(), r.differences(), (Map<String, Object>) Json.parse(Json.write(r.report())), r.reportHash(), r.createdBy(), r.createdAt(), r.signedBy(), r.signedAt(), r.signNote());
    }

    @Override public synchronized long insert(Run r) {
        long id = ++seq;
        runs.put(id, copy(new Run(id, r.companyCode(), r.cutOverDate(), r.status(), r.differences(), r.report(), r.reportHash(), r.createdBy(), r.createdAt(), null, null, null)));
        return id;
    }

    @Override public synchronized Optional<Run> find(long id) { return Optional.ofNullable(runs.get(id)).map(InMemoryMigrationReconStore::copy); }

    @Override public synchronized List<Run> list(String company, int limit) {
        return runs.values().stream().filter(r -> company == null || r.companyCode().equals(company)).sorted(Comparator.comparingLong(Run::id).reversed()).limit(limit).map(InMemoryMigrationReconStore::copy).toList();
    }

    @Override public synchronized Optional<Run> currentSignOff(String company) { return runs.values().stream().filter(r -> r.companyCode().equals(company) && SIGNED_OFF.equals(r.status())).findFirst().map(InMemoryMigrationReconStore::copy); }

    @Override public synchronized boolean sign(long id, String by, Instant at, String note) {
        Run r = runs.get(id);
        if (r == null || !OPEN.equals(r.status())) return false;
        for (Run o : new ArrayList<>(runs.values())) if (o.companyCode().equals(r.companyCode()) && SIGNED_OFF.equals(o.status()))
            runs.put(o.id(), new Run(o.id(), o.companyCode(), o.cutOverDate(), SUPERSEDED, o.differences(), o.report(), o.reportHash(), o.createdBy(), o.createdAt(), o.signedBy(), o.signedAt(), o.signNote()));
        runs.put(id, new Run(r.id(), r.companyCode(), r.cutOverDate(), SIGNED_OFF, r.differences(), r.report(), r.reportHash(), r.createdBy(), r.createdAt(), by, at, note));
        return true;
    }

    @Override public synchronized Optional<Second> second(long id) { return Optional.ofNullable(seconds.get(id)); }

    @Override public synchronized boolean secondSign(long id, String by, Instant at, String note) {
        Run r = runs.get(id);
        if (r == null || !SIGNED_OFF.equals(r.status()) || seconds.containsKey(id)) return false;
        seconds.put(id, new Second(by, at, note));
        return true;
    }
}
