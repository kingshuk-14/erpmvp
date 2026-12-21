package com.alphaxine.alphavyne.mm.api;

/**
 * The way a purchase order PDF leaves the building (WP-09). The transactional e-mail channel of WP-08 implements this; until it does, {@code NoopPoTransmission} answers every send with
 * "nothing was sent" and the order is not marked as transmitted. An implementation returns {@code sent = true} only when its channel accepted the message.
 */
public interface PoTransmission {
    /** False for the placeholder: the send button then reports that no channel is connected. */
    boolean available();

    Outcome send(Message m);

    record Message(String po, String vendor, String toAddress, String subject, String body, String filename, byte[] pdf) {}

    /** {@code reference}: the channel's own id of the message (may be null); {@code detail}: plain words for the user. */
    record Outcome(boolean sent, String reference, String detail) {}
}
