package com.alphaxine.alphavyne.platform.masterdata.internal;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence of the four-eyes change requests for business partners (PLATFORM-138). */
public interface PartnerChangeStore {
    record Change(long id, String partnerNumber, String requestedBy, Instant requestedAt, String payload, String status, String decidedBy, Instant decidedAt, String comment) {}

    Change insert(String partnerNumber, String requestedBy, Instant at, String payloadJson);

    Optional<Change> find(long id);

    /** Newest first; {@code status} null = all. */
    List<Change> list(String status, int limit);

    /** Decides a PENDING request; false if it was already decided. */
    boolean decide(long id, String status, String by, Instant at, String comment);
}
