package com.alphaxine.alphavyne.platform.events.api;

import java.util.Map;

/** Processes the inbound integration messages of one channel (PLATFORM-112). Must be idempotent (a failed message can be reprocessed) and must throw to report an error; the message text is the error shown to the operator (no personal data). */
public interface InboundHandler {
    String channel();

    void process(String messageId, String companyCode, Map<String, Object> payload);
}
