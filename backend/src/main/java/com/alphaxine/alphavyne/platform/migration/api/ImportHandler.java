package com.alphaxine.alphavyne.platform.migration.api;

import java.util.List;

/**
 * An importer contributed by a module (a Spring bean). The framework (platform.migration) owns upload, column mapping, validation reports,
 * batches, idempotency keys, audit and rollback bookkeeping; the importer owns the business rules and talks to its own module (or to another
 * module's {@code api}).
 *
 * <p>Contract: {@link #validate} never writes. {@link #commit} runs inside the framework's transaction, only for rows that validated, and
 * throws to abort the transaction (nothing of that transaction survives). Importers must call the owning module through the same services the
 * screens use, so every business rule, number range, org-scope check and audit entry applies.
 */
public interface ImportHandler {
    /** Stable code used in the API, in idempotency keys and in legacy-key resolution, e.g. BUSINESS_PARTNER. */
    String code();

    /** The module that owns the data (lower case), for grouping in the screen and the documentation. */
    String module();

    String title();

    String description();

    /** Recommended load order (lower first): organisation, finance setup, master data, then balances and stock. */
    int order();

    List<ImportColumn> columns();

    /** Columns that identify a row across re-runs. A row whose key was committed earlier is skipped (idempotent), never imported twice. */
    List<String> keyColumns();

    /** Permission (module.object.action) the person needs in addition to the generic migration permissions. */
    String permission();

    default RollbackSupport rollbackSupport() { return RollbackSupport.NONE; }

    /** True if all valid rows must be committed in one transaction (a balanced journal cannot be split into chunks). */
    default boolean atomicBatch() { return false; }

    /** Adds errors and warnings to the rows; must not write. Rows already marked with errors by the framework may be skipped. */
    void validate(ImportContext cx, List<ImportRow> rows);

    /** Creates the data and sets {@link ImportRow#ref} on every row. Called inside a transaction, only with rows that are valid and not yet imported. */
    void commit(ImportContext cx, List<ImportRow> rows);

    /** Undoes a committed batch as far as {@link #rollbackSupport} says; called inside a transaction. */
    default void rollback(ImportContext cx, List<CommittedRow> rows) {
        throw new UnsupportedOperationException("Rollback is not supported by importer " + code());
    }
}
