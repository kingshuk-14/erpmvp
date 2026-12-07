package com.alphaxine.alphavyne.platform.migration.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.MigrationPermissions;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationStore.Batch;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationStore.Counts;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationStore.KeyRec;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationStore.RowRec;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The data-migration framework: upload, column mapping, validation (dry run), staged batches, idempotent commit (all in one transaction or chunk by chunk),
 * audit and rollback bookkeeping. Importers ({@link ImportHandler}) are contributed by the modules that own the data. Nothing is written to a module until
 * a batch has been validated without errors and somebody with the commit permission commits it.
 *
 * <p>Transactions: {@link #commitChunk} and {@link #rollback} are the only methods that call an importer's {@code commit} / {@code rollback}; each is one
 * database transaction. Chunking is therefore a sequence of calls made by {@link ImportRunner} (a separate bean, so the calls pass the transaction proxy).
 */
@Service
public class MigrationService {
    public static final int MAX_ROWS = 20_000, MAX_COLUMNS = 60, MAX_BYTES = 8_000_000, MAX_CELL = 2_000, PROBLEM_PREVIEW = 200;
    public static final String MODE_ALL = "ALL", MODE_CHUNK = "CHUNK";

    public record ImporterView(String code, String module, String title, String description, int order, List<ImportColumn> columns, List<String> keyColumns,
                               String permission, String rollback, boolean atomicBatch, boolean allowed) {}

    public record BatchView(long id, String importer, String importerTitle, String label, String status, String fileName, Map<String, String> mapping, String commitMode, int chunkSize,
                            String onExisting, int total, int valid, int invalid, int duplicate, int committed, int failed, String lastError, boolean demo, String createdBy,
                            String createdAt, String validatedAt, String committedBy, String committedAt, String rolledBackBy, String rolledBackAt) {}

    public record RowView(int row, String status, String key, Map<String, String> values, List<String> errors, List<String> warnings, String ref) {}

    public record StageRequest(String importer, String csv, String fileName, String label, Map<String, String> mapping, String onExisting) {}

    public record StageResult(BatchView batch, List<String> headers, List<String> notes, List<RowView> problems) {}

    public record CsvFile(String filename, String csv) {}

    public record ChunkResult(BatchView batch, int committedNow, boolean done) {}

    private final MigrationStore store;
    private final Map<String, ImportHandler> handlers = new LinkedHashMap<>();
    private final AuditLog audit;
    private final Clock clock;

    public MigrationService(MigrationStore store, List<ImportHandler> importers, AuditLog audit, Clock clock) {
        this.store = store;
        importers.stream().sorted(Comparator.comparingInt(ImportHandler::order).thenComparing(ImportHandler::code)).forEach(h -> {
            if (handlers.put(h.code(), h) != null) throw new IllegalStateException("Two importers share the code " + h.code());
        });
        this.audit = audit;
        this.clock = clock;
    }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static void need(Principal p, String permission) {
        if (p == null || !p.has(permission)) throw new PlatformException.Forbidden("Your roles do not include " + permission + ".");
    }

    ImportHandler handler(String code) {
        ImportHandler h = code == null ? null : handlers.get(code.trim().toUpperCase(Locale.ROOT));
        if (h == null) throw new PlatformException.NotFound("Unknown importer " + code + ". Known importers: " + handlers.keySet() + ".");
        return h;
    }

    // ---- catalogue --------------------------------------------------------------------------------------------------------

    public List<ImporterView> importers(Principal by) {
        need(by, MigrationPermissions.IMPORT_READ);
        List<ImporterView> out = new ArrayList<>();
        for (ImportHandler h : handlers.values()) {
            out.add(new ImporterView(h.code(), h.module(), h.title(), h.description(), h.order(), h.columns(), h.keyColumns(), h.permission(), h.rollbackSupport().name(), h.atomicBatch(), by.has(h.permission())));
        }
        return out;
    }

    /** The CSV template: the header row, and with {@code examples} the fictional example row of every column in one line. */
    public CsvFile template(String importer, boolean examples, Principal by) {
        need(by, MigrationPermissions.IMPORT_READ);
        ImportHandler h = handler(importer);
        StringBuilder sb = new StringBuilder(Csv.line(h.columns().stream().map(ImportColumn::name).toList()));
        if (examples) sb.append(Csv.line(h.columns().stream().map(c -> c.example() == null ? "" : c.example()).toList()));
        return new CsvFile(h.code().toLowerCase(Locale.ROOT) + "-template.csv", sb.toString());
    }

    // ---- staging and validation ---------------------------------------------------------------------------------------------

    @Transactional
    public StageResult stage(StageRequest q, Principal by) { return stage(q, by, false); }

    @Transactional
    public StageResult stage(StageRequest q, Principal by, boolean demo) {
        need(by, MigrationPermissions.IMPORT_STAGE);
        if (q == null) throw new PlatformException.BadRequest("The request is empty.");
        ImportHandler h = handler(q.importer());
        need(by, h.permission());
        String csv = q.csv();
        if (csv == null || csv.isBlank()) throw new PlatformException.BadRequest("The CSV is empty.");
        if (csv.length() > MAX_BYTES) throw new PlatformException.BadRequest("The CSV is larger than " + MAX_BYTES / 1_000_000 + " MB; split it into several files.");
        String onExisting = q.onExisting() == null || q.onExisting().isBlank() ? "SKIP" : q.onExisting().trim().toUpperCase(Locale.ROOT);
        if (!onExisting.equals("SKIP") && !onExisting.equals("ERROR")) throw new PlatformException.BadRequest("onExisting must be SKIP or ERROR.");
        List<List<String>> table = Csv.parse(csv);
        if (table.size() < 2) throw new PlatformException.BadRequest("The CSV needs a header row and at least one data row.");
        if (table.size() - 1 > MAX_ROWS) throw new PlatformException.BadRequest("At most " + MAX_ROWS + " rows per batch; split the file.");
        List<String> header = table.get(0).stream().map(String::trim).toList();
        if (header.size() > MAX_COLUMNS) throw new PlatformException.BadRequest("At most " + MAX_COLUMNS + " columns.");
        Set<String> seenHeaders = new LinkedHashSet<>();
        for (String x : header) if (!x.isEmpty() && !seenHeaders.add(Csv.norm(x))) throw new PlatformException.BadRequest("The header names the column '" + x + "' twice.");

        // column mapping: explicit (target column -> header in the file), else the header with the same normalised name or label
        Map<String, Integer> index = new LinkedHashMap<>();
        Map<String, String> mapping = new LinkedHashMap<>();
        List<String> mappingErrors = new ArrayList<>();
        Map<String, String> asked = q.mapping() == null ? Map.of() : q.mapping();
        for (String target : asked.keySet()) {
            if (h.columns().stream().noneMatch(c -> c.name().equals(target))) mappingErrors.add("Mapping names '" + target + "', which is not a column of importer " + h.code() + ".");
        }
        for (ImportColumn c : h.columns()) {
            String want = asked.get(c.name());
            int at = -1;
            if (want != null && !want.isBlank()) {
                for (int i = 0; i < header.size() && at < 0; i++) if (header.get(i).equals(want.trim())) at = i;
                for (int i = 0; i < header.size() && at < 0; i++) if (Csv.norm(header.get(i)).equals(Csv.norm(want))) at = i;
                if (at < 0) mappingErrors.add("Column " + c.name() + " is mapped to '" + want + "', which is not a header of the file.");
            } else {
                for (int i = 0; i < header.size() && at < 0; i++) if (Csv.norm(header.get(i)).equals(Csv.norm(c.name())) || Csv.norm(header.get(i)).equals(Csv.norm(c.label()))) at = i;
            }
            if (at >= 0) { index.put(c.name(), at); mapping.put(c.name(), header.get(at)); }
            else if (c.required()) mappingErrors.add("Required column " + c.name() + " (" + c.label() + ") is missing from the file; add it or map it.");
        }
        if (!mappingErrors.isEmpty()) throw new PlatformException.Invalid(mappingErrors);
        List<String> notes = new ArrayList<>();
        Set<Integer> used = new LinkedHashSet<>(index.values());
        for (int i = 0; i < header.size(); i++) if (!used.contains(i)) notes.add("Column '" + header.get(i) + "' is not used by importer " + h.code() + " and was ignored.");
        for (ImportColumn c : h.columns()) if (!index.containsKey(c.name())) notes.add("Optional column " + c.name() + " is not in the file.");

        List<ImportRow> rows = new ArrayList<>();
        for (int r = 1; r < table.size(); r++) {
            List<String> cells = table.get(r);
            Map<String, String> v = new LinkedHashMap<>();
            for (ImportColumn c : h.columns()) {
                Integer i = index.get(c.name());
                v.put(c.name(), i == null || i >= cells.size() ? "" : cells.get(i).trim());
            }
            ImportRow row = new ImportRow(r, v);
            if (cells.size() > header.size()) row.error("The row has " + cells.size() + " cells but the header has " + header.size() + ".");
            for (String x : v.values()) if (x.length() > MAX_CELL) { row.error("A value is longer than " + MAX_CELL + " characters."); break; }
            rows.add(row);
        }
        Batch draft = new Batch(0, h.code(), q.label() == null ? "" : q.label().trim(), MigrationStore.STAGED, q.fileName() == null ? "" : q.fileName().trim(), mapping, "", 0, onExisting,
                Counts.ZERO, null, demo, by.username(), now(), null, null, null, null, null);
        long id = store.insertBatch(draft);
        Batch b = draft.withId(id);
        List<String> status = new ArrayList<>();
        checkAll(h, b, rows, by, status);
        store.insertRows(toRecs(id, rows, status));
        b = finishValidation(h, b, rows, status);
        audit.record(AuditEvent.of(by.username(), "migration", "BATCH_STAGED", "import_batch", String.valueOf(id)).withAfter(auditMap(b)));
        return new StageResult(view(b), header, notes, problems(id));
    }

    /** Keys, duplicates and the importer's validation. {@code status} receives the row status per row (same order). */
    private void checkAll(ImportHandler h, Batch b, List<ImportRow> rows, Principal by, List<String> status) {
        status.clear();
        Map<String, Integer> firstSeen = new LinkedHashMap<>();
        List<ImportRow> toValidate = new ArrayList<>();
        Set<Integer> duplicates = new LinkedHashSet<>();
        for (ImportRow row : rows) {
            List<String> parts = new ArrayList<>();
            for (String kc : h.keyColumns()) {
                String v = row.get(kc);
                if (v.isEmpty() && h.columns().stream().anyMatch(c -> c.name().equals(kc) && c.required())) row.error("Key column " + kc + " is empty; it identifies the row so that a re-run does not import it twice.");
                parts.add(v.trim().toLowerCase(Locale.ROOT));
            }
            row.key(keyOf(h.code(), parts));
            if (!h.keyColumns().isEmpty() && row.ok()) {
                Integer prev = firstSeen.putIfAbsent(row.key(), row.number());
                if (prev != null) row.error("Duplicate of row " + prev + " in this file (same " + String.join(" + ", h.keyColumns()) + ").");
                else {
                    Optional<KeyRec> existing = store.key(h.code(), row.key());
                    if (existing.isPresent()) {
                        if ("ERROR".equals(b.onExisting())) row.error("Already imported in batch " + existing.get().batchId() + " as " + existing.get().ref() + ".");
                        else { duplicates.add(row.number()); row.warning("Already imported in batch " + existing.get().batchId() + " as " + existing.get().ref() + "; skipped."); }
                    }
                }
            }
            if (row.ok() && !duplicates.contains(row.number())) toValidate.add(row);
        }
        if (!toValidate.isEmpty()) h.validate(new Cx(by, b.id(), true), toValidate);
        for (ImportRow row : rows) status.add(!row.ok() ? MigrationStore.ROW_INVALID : duplicates.contains(row.number()) ? MigrationStore.ROW_DUPLICATE : MigrationStore.ROW_VALID);
    }

    static String keyOf(String importer, List<String> parts) { return importer + "|" + String.join("|", parts); }

    private List<RowRec> toRecs(long id, List<ImportRow> rows, List<String> status) {
        List<RowRec> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            ImportRow r = rows.get(i);
            out.add(new RowRec(id, r.number(), status.get(i), r.key(), r.values(), List.copyOf(r.errors()), List.copyOf(r.warnings()), r.ref()));
        }
        return out;
    }

    private Batch finishValidation(ImportHandler h, Batch b, List<ImportRow> rows, List<String> status) {
        int valid = (int) status.stream().filter(MigrationStore.ROW_VALID::equals).count();
        int invalid = (int) status.stream().filter(MigrationStore.ROW_INVALID::equals).count();
        int dup = (int) status.stream().filter(MigrationStore.ROW_DUPLICATE::equals).count();
        Counts c = new Counts(rows.size(), valid, invalid, dup, b.counts().committed(), 0);
        String st = invalid == 0 && valid > 0 ? MigrationStore.READY : MigrationStore.STAGED;
        String err = invalid == 0 && valid == 0 ? "Nothing to import: all " + dup + " rows were imported by earlier batches." : null;
        Batch n = b.withCounts(c).withStatus(st).withError(err).validated(now());
        store.updateBatch(n);
        return n;
    }

    /** Re-runs the importer's validation on a staged batch (for example after the master data it refers to was loaded). Nothing is written to modules. */
    @Transactional
    public StageResult revalidate(long id, Principal by) {
        need(by, MigrationPermissions.IMPORT_STAGE);
        Batch b = require(id);
        ImportHandler h = handler(b.importer());
        need(by, h.permission());
        if (!MigrationStore.STAGED.equals(b.status()) && !MigrationStore.READY.equals(b.status())) throw new PlatformException.Conflict("Batch " + id + " is " + b.status() + " and can no longer be validated again.");
        List<RowRec> recs = store.rows(id, null, MAX_ROWS);
        List<ImportRow> rows = new ArrayList<>();
        for (RowRec r : recs) { ImportRow row = new ImportRow(r.rowNo(), r.values()); row.key(r.key()); rows.add(row); }
        List<String> status = new ArrayList<>();
        checkAll(h, b, rows, by, status);
        store.updateRows(toRecs(id, rows, status));
        Batch n = finishValidation(h, b, rows, status);
        audit.record(AuditEvent.of(by.username(), "migration", "BATCH_VALIDATED", "import_batch", String.valueOf(id)).withAfter(auditMap(n)));
        return new StageResult(view(n), List.of(), List.of(), problems(id));
    }

    // ---- commit -------------------------------------------------------------------------------------------------------------

    /**
     * Commits the next {@code chunkSize} valid rows (all of them in mode ALL) in ONE database transaction: the importer's writes, the idempotency keys and the
     * row results commit together or not at all. Rows are validated again first (the world may have changed since staging); any problem aborts before a write.
     */
    @Transactional
    public ChunkResult commitChunk(long id, String mode, int chunkSize, Principal by) {
        need(by, MigrationPermissions.IMPORT_COMMIT);
        Batch b = require(id);
        ImportHandler h = handler(b.importer());
        need(by, h.permission());
        boolean all = MODE_ALL.equals(mode);
        if (!all && !MODE_CHUNK.equals(mode)) throw new PlatformException.BadRequest("Mode must be ALL or CHUNK.");
        if (!all && h.atomicBatch()) throw new PlatformException.Conflict("Importer " + h.code() + " posts balanced documents and must be committed in one transaction (mode ALL).");
        if (!all && (chunkSize < 1 || chunkSize > 5000)) throw new PlatformException.BadRequest("Chunk size must be between 1 and 5000.");
        String st = b.status();
        if (!MigrationStore.READY.equals(st) && !MigrationStore.COMMITTING.equals(st) && !MigrationStore.PARTIAL.equals(st))
            throw new PlatformException.Conflict("Batch " + id + " is " + st + (MigrationStore.STAGED.equals(st) ? ": fix the problems in the file or switch to a corrected upload first (a batch with invalid rows cannot be committed)." : "."));
        if (b.counts().invalid() > 0) throw new PlatformException.Conflict("Batch " + id + " still has " + b.counts().invalid() + " invalid row(s); correct the file and upload it again.");
        List<RowRec> recs = store.rows(id, MigrationStore.ROW_VALID, all ? MAX_ROWS : chunkSize);
        if (recs.isEmpty()) throw new PlatformException.Conflict("Batch " + id + " has nothing left to commit.");
        List<ImportRow> rows = new ArrayList<>();
        for (RowRec r : recs) { ImportRow row = new ImportRow(r.rowNo(), r.values()); row.key(r.key()); rows.add(row); }
        List<String> problems = new ArrayList<>();
        for (ImportRow row : rows) {
            Optional<KeyRec> existing = store.key(h.code(), row.key());
            if (existing.isPresent()) problems.add("Row " + row.number() + ": already imported in batch " + existing.get().batchId() + " as " + existing.get().ref() + ".");
        }
        if (problems.isEmpty()) {
            h.validate(new Cx(by, id, true), rows);
            for (ImportRow row : rows) for (String e : row.errors()) problems.add("Row " + row.number() + ": " + e);
        }
        if (!problems.isEmpty()) throw new PlatformException.Invalid(problems);
        if ((MigrationStore.READY.equals(st) || MigrationStore.PARTIAL.equals(st)) && !store.claim(id, st, MigrationStore.COMMITTING))
            throw new PlatformException.Conflict("Batch " + id + " is being committed by somebody else.");
        h.commit(new Cx(by, id, false), rows);
        Instant at = now();
        List<RowRec> done = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            ImportRow row = rows.get(i);
            if (row.ref() == null || row.ref().isBlank()) throw new IllegalStateException("Importer " + h.code() + " did not return a reference for row " + row.number() + ".");
            if (!store.insertKey(new KeyRec(h.code(), row.key(), id, row.number(), row.ref(), at))) throw new PlatformException.Conflict("Row " + row.number() + " was imported concurrently by another batch.");
            done.add(recs.get(i).with(MigrationStore.ROW_COMMITTED, List.of(), List.copyOf(row.warnings()), row.ref()));
        }
        store.updateRows(done);
        Counts c = b.counts();
        boolean finished = store.rows(id, MigrationStore.ROW_VALID, 1).isEmpty();
        Batch n = b.withCounts(new Counts(c.total(), c.valid() - rows.size(), c.invalid(), c.duplicate(), c.committed() + rows.size(), c.failed())).withMode(mode, all ? 0 : chunkSize)
                .withStatus(finished ? MigrationStore.COMMITTED : MigrationStore.COMMITTING).withError(null);
        if (finished) n = n.committed(by.username(), at);
        store.updateBatch(n);
        audit.record(AuditEvent.of(by.username(), "migration", finished ? "BATCH_COMMITTED" : "BATCH_CHUNK_COMMITTED", "import_batch", String.valueOf(id)).withAfter(auditMap(n))
                .withDetail(rows.size() + " row(s) committed by importer " + h.code()));
        return new ChunkResult(view(n), rows.size(), finished);
    }

    /** Called by the runner (outside the failed transaction) so the reason survives the rollback; the batch becomes READY again, or PARTIAL if chunks went through. */
    public BatchView recordFailure(long id, String message, Principal by) {
        Batch b = require(id);
        String st = b.counts().committed() > 0 ? MigrationStore.PARTIAL : MigrationStore.READY;
        if (MigrationStore.COMMITTED.equals(b.status()) || MigrationStore.ROLLED_BACK.equals(b.status()) || MigrationStore.DISCARDED.equals(b.status())) return view(b);
        Batch n = b.withStatus(st).withError(message == null ? "Commit failed." : (message.length() > 1500 ? message.substring(0, 1500) : message));
        store.updateBatch(n);
        audit.record(AuditEvent.of(by.username(), "migration", "BATCH_COMMIT_FAILED", "import_batch", String.valueOf(id)).withDetail(n.lastError()));
        return view(n);
    }

    // ---- rollback and discard -----------------------------------------------------------------------------------------------

    @Transactional
    public BatchView rollback(long id, Principal by) {
        need(by, MigrationPermissions.IMPORT_ROLLBACK);
        Batch b = require(id);
        ImportHandler h = handler(b.importer());
        need(by, h.permission());
        if (!MigrationStore.COMMITTED.equals(b.status()) && !MigrationStore.PARTIAL.equals(b.status())) throw new PlatformException.Conflict("Batch " + id + " is " + b.status() + "; only a committed batch can be rolled back.");
        if (h.rollbackSupport() == RollbackSupport.NONE) {
            throw new PlatformException.Conflict("Importer " + h.code() + " cannot be rolled back: its data is immutable or referenced once created. Correct it with the owning module's own corrections.");
        }
        List<CommittedRow> committed = new ArrayList<>();
        for (RowRec r : store.rows(id, MigrationStore.ROW_COMMITTED, MAX_ROWS)) committed.add(new CommittedRow(r.rowNo(), r.key(), r.ref(), r.values()));
        h.rollback(new Cx(by, id, false), committed);
        List<RowRec> rolled = new ArrayList<>();
        for (RowRec r : store.rows(id, MigrationStore.ROW_COMMITTED, MAX_ROWS)) rolled.add(r.with(MigrationStore.ROW_ROLLED_BACK, r.errors(), r.warnings(), r.ref()));
        store.updateRows(rolled);
        store.deleteKeys(id);
        Counts c = b.counts();
        Batch n = b.withStatus(MigrationStore.ROLLED_BACK).withCounts(new Counts(c.total(), c.valid(), c.invalid(), c.duplicate(), 0, c.failed())).rolledBack(by.username(), now());
        store.updateBatch(n);
        audit.record(AuditEvent.of(by.username(), "migration", "BATCH_ROLLED_BACK", "import_batch", String.valueOf(id)).withAfter(auditMap(n))
                .withDetail(h.rollbackSupport() + ": " + committed.size() + " row(s)"));
        return view(n);
    }

    @Transactional
    public BatchView discard(long id, Principal by) {
        need(by, MigrationPermissions.IMPORT_STAGE);
        Batch b = require(id);
        need(by, handler(b.importer()).permission());
        if (!MigrationStore.STAGED.equals(b.status()) && !MigrationStore.READY.equals(b.status())) throw new PlatformException.Conflict("Batch " + id + " is " + b.status() + " and cannot be discarded.");
        store.deleteRows(id);
        Batch n = b.withStatus(MigrationStore.DISCARDED);
        store.updateBatch(n);
        audit.record(AuditEvent.of(by.username(), "migration", "BATCH_DISCARDED", "import_batch", String.valueOf(id)));
        return view(n);
    }

    // ---- reading --------------------------------------------------------------------------------------------------------------

    public List<BatchView> batches(String importer, String status, int limit, Principal by) {
        need(by, MigrationPermissions.IMPORT_READ);
        return store.batches(importer, status, Math.max(1, Math.min(limit <= 0 ? 50 : limit, 500))).stream().map(this::view).toList();
    }

    public BatchView batch(long id, Principal by) {
        need(by, MigrationPermissions.IMPORT_READ);
        return view(require(id));
    }

    public List<RowView> rows(long id, String status, int limit, Principal by) {
        need(by, MigrationPermissions.IMPORT_READ);
        require(id);
        return store.rows(id, status, Math.max(1, Math.min(limit <= 0 ? 500 : limit, MAX_ROWS))).stream().map(MigrationService::rowView).toList();
    }

    /** Rows with problems (and the reason), as a CSV the user can fix and upload again. */
    public CsvFile errorsCsv(long id, Principal by) {
        need(by, MigrationPermissions.IMPORT_READ);
        Batch b = require(id);
        ImportHandler h = handler(b.importer());
        List<String> head = new ArrayList<>(h.columns().stream().map(ImportColumn::name).toList());
        head.add("_row");
        head.add("_problems");
        StringBuilder sb = new StringBuilder(Csv.line(head));
        for (RowRec r : store.rows(id, MigrationStore.ROW_INVALID, MAX_ROWS)) {
            List<String> cells = new ArrayList<>();
            for (ImportColumn c : h.columns()) cells.add(r.values().getOrDefault(c.name(), ""));
            cells.add(String.valueOf(r.rowNo()));
            cells.add(String.join(" | ", r.errors()));
            sb.append(Csv.line(cells));
        }
        return new CsvFile("batch-" + id + "-errors.csv", sb.toString());
    }

    /** The mapping from the file's key to what was created: the cut-over reconciliation list (legacy id to new number). */
    public CsvFile resultCsv(long id, Principal by) {
        need(by, MigrationPermissions.IMPORT_READ);
        Batch b = require(id);
        StringBuilder sb = new StringBuilder(Csv.line(List.of("row", "status", "key", "result", "warnings")));
        for (RowRec r : store.rows(id, null, MAX_ROWS)) {
            sb.append(Csv.line(List.of(String.valueOf(r.rowNo()), r.status(), r.key().contains("|") ? r.key().substring(r.key().indexOf('|') + 1) : r.key(), r.ref() == null ? "" : r.ref(), String.join(" | ", r.warnings()))));
        }
        return new CsvFile("batch-" + b.id() + "-result.csv", sb.toString());
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------------------

    /** Batches flagged as DEMO (loaded by the pilot demo set); used to remove the demo set. */
    public List<BatchView> demoBatches() { return store.demoBatches().stream().map(this::view).toList(); }

    Batch require(long id) { return store.batch(id).orElseThrow(() -> new PlatformException.NotFound("Import batch " + id + " does not exist.")); }

    private List<RowView> problems(long id) {
        return store.rows(id, MigrationStore.ROW_INVALID, PROBLEM_PREVIEW).stream().map(MigrationService::rowView).toList();
    }

    private static RowView rowView(RowRec r) { return new RowView(r.rowNo(), r.status(), r.key().contains("|") ? r.key().substring(r.key().indexOf('|') + 1) : r.key(), r.values(), r.errors(), r.warnings(), r.ref()); }

    BatchView view(Batch b) {
        ImportHandler h = handlers.get(b.importer());
        Counts c = b.counts();
        return new BatchView(b.id(), b.importer(), h == null ? b.importer() : h.title(), b.label(), b.status(), b.fileName(), b.mapping(), b.commitMode(), b.chunkSize(), b.onExisting(), c.total(), c.valid(),
                c.invalid(), c.duplicate(), c.committed(), c.failed(), b.lastError(), b.demo(), b.createdBy(), str(b.createdAt()), str(b.validatedAt()), b.committedBy(), str(b.committedAt()), b.rolledBackBy(), str(b.rolledBackAt()));
    }

    private static String str(Instant i) { return i == null ? null : i.toString(); }

    private static Map<String, Object> auditMap(Batch b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("importer", b.importer()); m.put("label", b.label()); m.put("status", b.status()); m.put("file", b.fileName());
        m.put("rows", b.counts().total()); m.put("valid", b.counts().valid()); m.put("invalid", b.counts().invalid()); m.put("duplicates", b.counts().duplicate()); m.put("committed", b.counts().committed());
        return m;
    }

    private final class Cx implements ImportContext {
        private final Principal user;
        private final long batch;
        private final boolean dry;

        Cx(Principal user, long batch, boolean dry) { this.user = user; this.batch = batch; this.dry = dry; }

        @Override public Principal user() { return user; }

        @Override public long batchId() { return batch; }

        @Override public boolean dryRun() { return dry; }

        @Override public Optional<String> resolve(String importer, String legacyKey) {
            if (importer == null || legacyKey == null || legacyKey.isBlank()) return Optional.empty();
            return store.key(importer, keyOf(importer, List.of(legacyKey.trim().toLowerCase(Locale.ROOT)))).map(KeyRec::ref);
        }
    }
}
