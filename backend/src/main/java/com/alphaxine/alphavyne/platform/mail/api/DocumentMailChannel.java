package com.alphaxine.alphavyne.platform.mail.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;

/**
 * Send hook for a printed document (purchase order PDF, invoice) to an external party. There was no existing seam for it (the alert and HR
 * outbound seams carry no attachment), so this is the one new interface of WP-08. It exists ONLY for a person pressing "send": the
 * {@code by} principal is required and recorded; there is no overload for unattended callers.
 *
 * <p>Typical use by the PO-PDF package: build the PDF, call {@link #send}, and mark the order transmitted only when
 * {@code result.transmitted()} is true. A failure shows in the Mail delivery log and can be retried there; sending again after a SENT result
 * needs {@code resend = true} (a deliberate second dispatch).
 */
public interface DocumentMailChannel {
    record DocumentMail(String docType, List<String> to, String subject, String body, String relatedKind, String relatedNumber, String fileName, String contentType, byte[] content, boolean resend) {}

    MailResult send(DocumentMail mail, Principal by);
}
