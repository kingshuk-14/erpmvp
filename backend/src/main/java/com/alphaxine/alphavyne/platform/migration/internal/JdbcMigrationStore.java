package com.alphaxine.alphavyne.platform.migration.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcMigrationStore implements MigrationStore {
    static final String BATCH_COLS = "id, importer, label, status, file_name, mapping::text AS mapping, commit_mode, chunk_size, on_existing, total_rows, valid_rows, invalid_rows, "
            + "duplicate_rows, committed_rows, failed_rows, last_error, demo, created_by, created_at, validated_at, committed_by, committed_at, rolled_back_by, rolled_back_at";
    static final String Q_INS_BATCH = "INSERT INTO migration.import_batch (importer, label, status, file_name, mapping, commit_mode, chunk_size, on_existing, total_rows, valid_rows, "
            + "invalid_rows, duplicate_rows, committed_rows, failed_rows, last_error, demo, created_by, created_at, validated_at) "
            + "VALUES (?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id";
    static final String Q_BATCH = "SELECT " + BATCH_COLS + " FROM migration.import_batch WHERE id = ?";
    static final String Q_BATCHES = "SELECT " + BATCH_COLS + " FROM migration.import_batch WHERE (?::text IS NULL OR importer = ?) AND (?::text IS NULL OR status = ?) ORDER BY id DESC LIMIT ?";
    static final String Q_DEMO_BATCHES = "SELECT " + BATCH_COLS + " FROM migration.import_batch WHERE demo ORDER BY id";
    static final String Q_UPD_BATCH = "UPDATE migration.import_batch SET label = ?, status = ?, commit_mode = ?, chunk_size = ?, total_rows = ?, valid_rows = ?, invalid_rows = ?, duplicate_rows = ?, "
            + "committed_rows = ?, failed_rows = ?, last_error = ?, validated_at = ?, committed_by = ?, committed_at = ?, rolled_back_by = ?, rolled_back_at = ? WHERE id = ?";
    static final String Q_CLAIM = "UPDATE migration.import_batch SET status = ? WHERE id = ? AND status = ?";
    static final String Q_INS_ROW = "INSERT INTO migration.import_row (batch_id, row_no, status, key, \"values\", errors, warnings, ref) VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?)";
    static final String Q_UPD_ROW = "UPDATE migration.import_row SET status = ?, errors = ?::jsonb, warnings = ?::jsonb, ref = ? WHERE batch_id = ? AND row_no = ?";
    static final String Q_DEL_ROWS = "DELETE FROM migration.import_row WHERE batch_id = ?";
    static final String Q_ROWS = "SELECT batch_id, row_no, status, key, \"values\"::text AS vals, errors::text AS errs, warnings::text AS warns, ref FROM migration.import_row "
            + "WHERE batch_id = ? AND (?::text IS NULL OR status = ?) ORDER BY row_no LIMIT ?";
    static final String Q_KEY = "SELECT importer, key, batch_id, row_no, ref, created_at FROM migration.import_key WHERE importer = ? AND key = ?";
    static final String Q_INS_KEY = "INSERT INTO migration.import_key (importer, key, batch_id, row_no, ref, created_at) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (importer, key) DO NOTHING";
    static final String Q_KEYS_OF = "SELECT importer, key, batch_id, row_no, ref, created_at FROM migration.import_key WHERE batch_id = ? ORDER BY row_no";
    static final String Q_DEL_KEYS = "DELETE FROM migration.import_key WHERE batch_id = ?";

    private final JdbcTemplate jdbc;

    JdbcMigrationStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static Timestamp ts(Instant i) { return i == null ? null : Timestamp.from(i); }

    private static Instant inst(Timestamp t) { return t == null ? null : t.toInstant(); }

    private static Map<String, String> strMap(String json) {
        Map<String, String> out = new LinkedHashMap<>();
        if (json != null) Json.parseObject(json).forEach((k, v) -> out.put(k, v == null ? "" : String.valueOf(v)));
        return out;
    }

    private static List<String> strList(String json) {
        List<String> out = new ArrayList<>();
        if (json != null && Json.parse(json) instanceof List<?> l) for (Object o : l) out.add(String.valueOf(o));
        return out;
    }

    private static Batch batch(ResultSet rs, int n) throws SQLException {
        return new Batch(rs.getLong("id"), rs.getString("importer"), rs.getString("label"), rs.getString("status"), rs.getString("file_name"), strMap(rs.getString("mapping")),
                rs.getString("commit_mode"), rs.getInt("chunk_size"), rs.getString("on_existing"),
                new Counts(rs.getInt("total_rows"), rs.getInt("valid_rows"), rs.getInt("invalid_rows"), rs.getInt("duplicate_rows"), rs.getInt("committed_rows"), rs.getInt("failed_rows")),
                rs.getString("last_error"), rs.getBoolean("demo"), rs.getString("created_by"), inst(rs.getTimestamp("created_at")), inst(rs.getTimestamp("validated_at")),
                rs.getString("committed_by"), inst(rs.getTimestamp("committed_at")), rs.getString("rolled_back_by"), inst(rs.getTimestamp("rolled_back_at")));
    }

    @Override
    public long insertBatch(Batch b) {
        Long id = jdbc.queryForObject(Q_INS_BATCH, Long.class, b.importer(), b.label(), b.status(), b.fileName(), Json.write(b.mapping()), b.commitMode(), b.chunkSize(), b.onExisting(),
                b.counts().total(), b.counts().valid(), b.counts().invalid(), b.counts().duplicate(), b.counts().committed(), b.counts().failed(), b.lastError(), b.demo(),
                b.createdBy(), ts(b.createdAt()), ts(b.validatedAt()));
        return id == null ? 0L : id;
    }

    @Override public Optional<Batch> batch(long id) { return jdbc.query(Q_BATCH, JdbcMigrationStore::batch, id).stream().findFirst(); }

    @Override
    public List<Batch> batches(String importer, String status, int limit) {
        String i = importer == null || importer.isBlank() ? null : importer, s = status == null || status.isBlank() ? null : status;
        return jdbc.query(Q_BATCHES, JdbcMigrationStore::batch, i, i, s, s, limit);
    }

    @Override public List<Batch> demoBatches() { return jdbc.query(Q_DEMO_BATCHES, JdbcMigrationStore::batch); }

    @Override
    public void updateBatch(Batch b) {
        Counts c = b.counts();
        jdbc.update(Q_UPD_BATCH, b.label(), b.status(), b.commitMode(), b.chunkSize(), c.total(), c.valid(), c.invalid(), c.duplicate(), c.committed(), c.failed(), b.lastError(),
                ts(b.validatedAt()), b.committedBy(), ts(b.committedAt()), b.rolledBackBy(), ts(b.rolledBackAt()), b.id());
    }

    @Override public boolean claim(long id, String expected, String next) { return jdbc.update(Q_CLAIM, next, id, expected) == 1; }

    @Override
    public void insertRows(List<RowRec> rows) {
        for (RowRec r : rows) jdbc.update(Q_INS_ROW, r.batchId(), r.rowNo(), r.status(), r.key() == null ? "" : r.key(), Json.write(r.values()), Json.write(r.errors()), Json.write(r.warnings()), r.ref());
    }

    @Override
    public void updateRows(List<RowRec> rows) {
        for (RowRec r : rows) jdbc.update(Q_UPD_ROW, r.status(), Json.write(r.errors()), Json.write(r.warnings()), r.ref(), r.batchId(), r.rowNo());
    }

    @Override public void deleteRows(long batchId) { jdbc.update(Q_DEL_ROWS, batchId); }

    @Override
    public List<RowRec> rows(long batchId, String status, int limit) {
        String s = status == null || status.isBlank() ? null : status;
        return jdbc.query(Q_ROWS, (rs, n) -> new RowRec(rs.getLong("batch_id"), rs.getInt("row_no"), rs.getString("status"), rs.getString("key"), strMap(rs.getString("vals")),
                strList(rs.getString("errs")), strList(rs.getString("warns")), rs.getString("ref")), batchId, s, s, limit);
    }

    private static KeyRec key(ResultSet rs, int n) throws SQLException {
        return new KeyRec(rs.getString("importer"), rs.getString("key"), rs.getLong("batch_id"), rs.getInt("row_no"), rs.getString("ref"), inst(rs.getTimestamp("created_at")));
    }

    @Override public Optional<KeyRec> key(String importer, String key) { return jdbc.query(Q_KEY, JdbcMigrationStore::key, importer, key).stream().findFirst(); }

    @Override public boolean insertKey(KeyRec k) { return jdbc.update(Q_INS_KEY, k.importer(), k.key(), k.batchId(), k.rowNo(), k.ref(), ts(k.at())) == 1; }

    @Override public List<KeyRec> keysOf(long batchId) { return jdbc.query(Q_KEYS_OF, JdbcMigrationStore::key, batchId); }

    @Override public void deleteKeys(long batchId) { jdbc.update(Q_DEL_KEYS, batchId); }
}
