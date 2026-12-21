package com.alphaxine.alphavyne.hcm.api;

/**
 * Hand-off point to an external service that HR processes need (job boards, social media, candidate e-mail, site access control, IT/facilities provisioning).
 * Every request is recorded as an OUTBOUND document whatever the adapter answers, so nothing leaves AlphaVyne unrecorded. The shipped adapter
 * ({@code LogOnlyOutboundAdapter}) transmits nothing and says so; a real adapter is a new implementation chosen under approvals A-22 and A-600 to A-603.
 */
public interface HrOutboundAdapter {
    /** Channels this adapter serves: JOB_BOARD, SOCIAL, EMAIL, ACCESS_CONTROL, PROVISIONING. */
    boolean supports(String channel);

    /** True for the catch-all that only records (LogOnlyOutboundAdapter): used only when no other adapter serves the channel, whatever the bean order. */
    default boolean fallback() { return false; }

    /** @return the outcome; an exception is recorded as FAILED with its message. */
    Result deliver(Message message);

    record Message(String channel, String subject, String body, String target, String relatedKind, String relatedNumber) {}

    /** @param transmitted true only if the external service accepted the request; {@code reference} is that service's id for it. */
    record Result(boolean transmitted, String reference, String detail) {}
}
