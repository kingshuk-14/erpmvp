package com.alphaxine.alphavyne.platform.events.api;

import java.util.Map;

/** Handles outbox events of the topics it names ({@code *} suffix matches a prefix, e.g. "mm.*"). Must be idempotent. */
public interface EventSubscriber {
    String name();

    boolean accepts(String topic);

    void handle(String topic, String companyCode, Map<String, Object> payload);
}
