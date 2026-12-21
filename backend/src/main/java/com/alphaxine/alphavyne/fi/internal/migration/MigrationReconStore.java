package com.alphaxine.alphavyne.fi.internal.migration;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Persistence port of the migration reconciliation runs (table fi.migration_recon). */
public interface MigrationReconStore {
    String OPEN = "OPEN", SIGNED_OFF = "SIGNED_OFF", SUPERSEDED = "SUPERSEDED";

    record Run(long id, String companyCode, LocalDate cutOverDate, String status, int differences, Map<String, Object> report, String reportHash, String createdBy, Instant createdAt,
               String signedBy, Instant signedAt, String signNote) {}

    /** Inserts and returns the new id (the id in {@code r} is ignored). */
    long insert(Run r);

    Optional<Run> find(long id);

    /** Newest first. */
    List<Run> list(String companyCode, int limit);

    Optional<Run> currentSignOff(String companyCode);

    /**
     * In one step: marks every earlier SIGNED_OFF run of the company SUPERSEDED, then signs {@code id} if it is still OPEN. False (and nothing changed for this run) when it is not OPEN.
     * The caller runs this in one transaction.
     */
    boolean sign(long id, String by, Instant at, String note);

    /** The countersignature of a run that has differences (A-812). */
    record Second(String by, Instant at, String note) {}

    Optional<Second> second(long id);

    /** Records the countersignature; false when the run already has one. The caller has checked the rules; the database CHECKs repeat them. */
    boolean secondSign(long id, String by, Instant at, String note);
}
