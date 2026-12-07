package com.alphaxine.alphavyne.platform.events.api;

import java.util.Map;

/**
 * Transactional outbox: {@link #publish} writes an event row in the caller's transaction, so the event exists exactly when the change that
 * caused it was committed. Delivery to {@link EventSubscriber}s is asynchronous and at-least-once; use events for reactions that need not be
 * atomic (notifications, indexing, integrations), never for postings.
 */
public interface EventPublisher {
    void publish(String topic, String companyCode, Map<String, Object> payload);
}
