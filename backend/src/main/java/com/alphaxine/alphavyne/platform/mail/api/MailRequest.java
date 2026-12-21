package com.alphaxine.alphavyne.platform.mail.api;

import java.util.List;

/**
 * One message to send.
 *
 * @param origin  PERSON: somebody pressed "send" (requestedBy is that person), external recipients allowed.
 *                INTERNAL_JOB: an unattended job or event; the channel refuses any recipient outside mail.internal_domains.
 * @param idempotencyKey if not blank and a SENT delivery with the same key exists, no second message is sent (the earlier delivery is returned)
 */
public record MailRequest(String docType, List<String> to, String subject, String body, String relatedKind, String relatedNumber, String requestedBy,
                          Origin origin, Attachment attachment, String idempotencyKey) {
    public enum Origin { PERSON, INTERNAL_JOB }

    public record Attachment(String fileName, String contentType, byte[] content) {}

    public MailRequest {
        to = to == null ? List.of() : List.copyOf(to);
        subject = subject == null ? "" : subject;
        body = body == null ? "" : body;
        relatedKind = relatedKind == null ? "" : relatedKind;
        relatedNumber = relatedNumber == null ? "" : relatedNumber;
        idempotencyKey = idempotencyKey == null ? "" : idempotencyKey;
    }

    /** A person pressed send. */
    public static MailRequest byPerson(String docType, List<String> to, String subject, String body, String relatedKind, String relatedNumber, String person, Attachment attachment, String idempotencyKey) {
        return new MailRequest(docType, to, subject, body, relatedKind, relatedNumber, person, Origin.PERSON, attachment, idempotencyKey);
    }

    /** An unattended job or event; internal recipients only. */
    public static MailRequest internal(String docType, List<String> to, String subject, String body, String relatedKind, String relatedNumber, String idempotencyKey) {
        return new MailRequest(docType, to, subject, body, relatedKind, relatedNumber, "system", Origin.INTERNAL_JOB, null, idempotencyKey);
    }
}
