package com.alphaxine.alphavyne.platform.mail.api;

/**
 * Outcome of a send. {@code transmitted()} is true only when the provider accepted the message (status SENT); every other status means the
 * caller must NOT mark its document as sent. {@code retryable}: the failure is visible in the delivery log and can be retried there.
 *
 * @param deliveryId id of the delivery-log row (0 when nothing was logged because the channel is switched off)
 * @param status     SENT, FAILED, SUPPRESSED, or NOT_ENABLED (mail.enabled is false: the behaviour before the channel existed; nothing is logged)
 */
public record MailResult(long deliveryId, String status, String providerMessageId, String detail, boolean retryable) {
    public static final String SENT = "SENT", FAILED = "FAILED", SUPPRESSED = "SUPPRESSED", NOT_ENABLED = "NOT_ENABLED";

    public boolean transmitted() { return SENT.equals(status); }
}
