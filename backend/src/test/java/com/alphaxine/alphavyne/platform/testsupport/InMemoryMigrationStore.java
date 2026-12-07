package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.migration.internal.MigrationStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Test double of the migration store: the same compare-and-set status and primary-key idempotency guard as the SQL. */
public class InMemoryMigrationStore implements MigrationStore {
    private final Map<Long, Batch> batches = new LinkedHashMap<>();
    private final Map<Long, Map<Integer, RowRec>> rows = new LinkedHashMap<>();
    private final Map<String, KeyRec> keys = new LinkedHashMap<>();
    private long seq = 0;

    @Override public synchronized long insertBatch(Batch b) { long id = ++seq; batches.put(id, b.withId(id)); rows.put(id, new java.util.TreeMap<>()); return id; }
    @Override public synchronized Optional<Batch> batch(long id) { return Optional.ofNullable(batches.get(id)); }
    @Override public synchronized List<Batch> batches(String importer, String status, int limit) {
        return batches.values().stream().filter(b -> importer == null || importer.isBlank() || b.importer().equals(importer)).filter(b -> status == null || status.isBlank() || b.status().equals(status))
                .sorted(Comparator.comparingLong(Batch::id).reversed()).limit(limit).toList();
    }
    @Override public synchronized List<Batch> demoBatches() { return batches.values().stream().filter(Batch::demo).toList(); }
    @Override public synchronized void updateBatch(Batch b) { batches.put(b.id(), b); }
    @Override public synchronized boolean claim(long id, String expected, String next) {
        Batch b = batches.get(id);
        if (b == null || !b.status().equals(expected)) return false;
        batches.put(id, b.withStatus(next));
        return true;
    }
    @Override public synchronized void insertRows(List<RowRec> rs) { for (RowRec r : rs) rows.get(r.batchId()).put(r.rowNo(), r); }
    @Override public synchronized void updateRows(List<RowRec> rs) { for (RowRec r : rs) rows.get(r.batchId()).put(r.rowNo(), r); }
    @Override public synchronized void deleteRows(long batchId) { rows.get(batchId).clear(); }
    @Override public synchronized List<RowRec> rows(long batchId, String status, int limit) {
        List<RowRec> out = new ArrayList<>();
        for (RowRec r : rows.getOrDefault(batchId, Map.of()).values()) { if (status == null || status.isBlank() || r.status().equals(status)) out.add(r); if (out.size() >= limit) break; }
        return out;
    }
    @Override public synchronized Optional<KeyRec> key(String importer, String key) { return Optional.ofNullable(keys.get(importer + "\u0000" + key)); }
    @Override public synchronized boolean insertKey(KeyRec k) { return keys.putIfAbsent(k.importer() + "\u0000" + k.key(), k) == null; }
    @Override public synchronized List<KeyRec> keysOf(long batchId) { return keys.values().stream().filter(k -> k.batchId() == batchId).sorted(Comparator.comparingInt(KeyRec::rowNo)).toList(); }
    @Override public synchronized void deleteKeys(long batchId) { keys.values().removeIf(k -> k.batchId() == batchId); }
}
