package com.alphaxine.alphavyne.platform.migration.internal;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Persistence port of the migration framework (schema migration). */
public interface MigrationStore {
    String STAGED = "STAGED", READY = "READY", COMMITTING = "COMMITTING", COMMITTED = "COMMITTED", PARTIAL = "PARTIAL", ROLLED_BACK = "ROLLED_BACK", DISCARDED = "DISCARDED";
    String ROW_VALID = "VALID", ROW_INVALID = "INVALID", ROW_DUPLICATE = "DUPLICATE", ROW_COMMITTED = "COMMITTED", ROW_FAILED = "FAILED", ROW_ROLLED_BACK = "ROLLED_BACK";

    record Counts(int total, int valid, int invalid, int duplicate, int committed, int failed) {
        public static final Counts ZERO = new Counts(0, 0, 0, 0, 0, 0);
    }

    record Batch(long id, String importer, String label, String status, String fileName, Map<String, String> mapping, String commitMode, int chunkSize, String onExisting,
                 Counts counts, String lastError, boolean demo, String createdBy, Instant createdAt, Instant validatedAt, String committedBy, Instant committedAt,
                 String rolledBackBy, Instant rolledBackAt) {
        public Batch withId(long newId) { return new Batch(newId, importer, label, status, fileName, mapping, commitMode, chunkSize, onExisting, counts, lastError, demo, createdBy, createdAt, validatedAt, committedBy, committedAt, rolledBackBy, rolledBackAt); }

        public Batch withStatus(String s) { return new Batch(id, importer, label, s, fileName, mapping, commitMode, chunkSize, onExisting, counts, lastError, demo, createdBy, createdAt, validatedAt, committedBy, committedAt, rolledBackBy, rolledBackAt); }

        public Batch withCounts(Counts c) { return new Batch(id, importer, label, status, fileName, mapping, commitMode, chunkSize, onExisting, c, lastError, demo, createdBy, createdAt, validatedAt, committedBy, committedAt, rolledBackBy, rolledBackAt); }

        public Batch withError(String e) { return new Batch(id, importer, label, status, fileName, mapping, commitMode, chunkSize, onExisting, counts, e, demo, createdBy, createdAt, validatedAt, committedBy, committedAt, rolledBackBy, rolledBackAt); }

        public Batch withMode(String mode, int chunk) { return new Batch(id, importer, label, status, fileName, mapping, mode, chunk, onExisting, counts, lastError, demo, createdBy, createdAt, validatedAt, committedBy, committedAt, rolledBackBy, rolledBackAt); }

        public Batch validated(Instant at) { return new Batch(id, importer, label, status, fileName, mapping, commitMode, chunkSize, onExisting, counts, lastError, demo, createdBy, createdAt, at, committedBy, committedAt, rolledBackBy, rolledBackAt); }

        public Batch committed(String by, Instant at) { return new Batch(id, importer, label, status, fileName, mapping, commitMode, chunkSize, onExisting, counts, lastError, demo, createdBy, createdAt, validatedAt, by, at, rolledBackBy, rolledBackAt); }

        public Batch rolledBack(String by, Instant at) { return new Batch(id, importer, label, status, fileName, mapping, commitMode, chunkSize, onExisting, counts, lastError, demo, createdBy, createdAt, validatedAt, committedBy, committedAt, by, at); }
    }

    record RowRec(long batchId, int rowNo, String status, String key, Map<String, String> values, List<String> errors, List<String> warnings, String ref) {
        public RowRec with(String status, List<String> errors, List<String> warnings, String ref) { return new RowRec(batchId, rowNo, status, key, values, errors, warnings, ref); }
    }

    record KeyRec(String importer, String key, long batchId, int rowNo, String ref, Instant at) {}

    /** Inserts and returns the new id (the id in {@code b} is ignored). */
    long insertBatch(Batch b);

    Optional<Batch> batch(long id);

    /** Newest first. Null filters match everything. */
    List<Batch> batches(String importer, String status, int limit);

    List<Batch> demoBatches();

    void updateBatch(Batch b);

    /** Atomic compare-and-set of the status; false when the batch is not in the expected status (somebody else got there first). */
    boolean claim(long id, String expected, String next);

    void insertRows(List<RowRec> rows);

    void updateRows(List<RowRec> rows);

    void deleteRows(long batchId);

    /** In row order. A null status matches all rows. */
    List<RowRec> rows(long batchId, String status, int limit);

    Optional<KeyRec> key(String importer, String key);

    /** False when the key already exists (the primary key is the idempotency guard). */
    boolean insertKey(KeyRec k);

    List<KeyRec> keysOf(long batchId);

    void deleteKeys(long batchId);
}
