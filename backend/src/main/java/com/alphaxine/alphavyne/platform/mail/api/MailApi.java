package com.alphaxine.alphavyne.platform.mail.api;

/**
 * The one transactional e-mail channel. Never throws for a delivery problem: the result says what happened and the delivery log keeps it
 * (the log row is written in its own transaction, so a caller that rolls back because the send failed still leaves the failure visible).
 * Callers must treat anything but {@link MailResult#transmitted()} as "not sent".
 */
public interface MailApi {
    /** mail.enabled. When false {@link #send} returns NOT_ENABLED and nothing is logged. */
    boolean enabled();

    MailResult send(MailRequest request);
}
