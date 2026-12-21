package com.alphaxine.alphavyne.platform.mail.internal;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence port of the delivery log (schema mail). */
public interface MailStore {
    String SENT = "SENT", FAILED = "FAILED", SUPPRESSED = "SUPPRESSED";

    record Row(long id, String docType, List<String> to, String subject, String status, String reason, boolean retryable, String provider, String providerMessageId, String sender, String replyTo,
               String origin, String relatedKind, String relatedNumber, String idempotencyKey, String requestedBy, Instant createdAt, Instant lastAttemptAt, int attempts,
               String body, String attachmentName, String attachmentType, byte[] attachment, Instant bodyPurgedAt) {
        public Row withId(long newId) { return new Row(newId, docType, to, subject, status, reason, retryable, provider, providerMessageId, sender, replyTo, origin, relatedKind, relatedNumber, idempotencyKey, requestedBy, createdAt, lastAttemptAt, attempts, body, attachmentName, attachmentType, attachment, bodyPurgedAt); }

        /** The outcome of the attempt this row has just been claimed for (attempts was already counted by {@link MailStore#claimRetry}). */
        public Row outcome(String newStatus, String newReason, boolean newRetryable, String newProvider, String newProviderId, String newSender, String newReplyTo, String newRequestedBy, Instant at) {
            return new Row(id, docType, to, subject, newStatus, newReason, newRetryable, newProvider, newProviderId, newSender, newReplyTo, origin, relatedKind, relatedNumber, idempotencyKey, newRequestedBy, createdAt, at, attempts, body, attachmentName, attachmentType, attachment, bodyPurgedAt);
        }

        public boolean bodyRetained() { return body != null; }
    }

    /** Inserts and returns the new id (the id in {@code r} is ignored). */
    long insert(Row r);

    /** Writes the outcome of a retry. */
    void update(Row r);

    /**
     * Atomic compare-and-set used before a retry: succeeds only if the row is still FAILED or SUPPRESSED with {@code attempts} attempts, and then records the claim
     * (attempts + 1, last attempt time). False when somebody else retried first, so one failure is never sent twice by two people.
     */
    boolean claimRetry(long id, int expectedAttempts, Instant at);

    Optional<Row> find(long id);

    /** Newest first; null filters match everything. */
    List<Row> list(String status, String docType, int limit);

    /** The SENT delivery carrying this idempotency key, if any. */
    Optional<Row> sentByKey(String key);

    /** Messages with status SENT whose last attempt falls in [from, to). */
    long sentBetween(Instant from, Instant to);

    /** Clears body and attachment of rows created before {@code before} and stamps body_purged_at; returns the number of rows cleared. */
    int purgeBodies(Instant before, Instant now);
}
