package com.alphaxine.alphavyne.platform.notify.internal;

import com.alphaxine.alphavyne.platform.events.api.EventSubscriber;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Turns outbox events into notifications by the configured rules. Never fails an event: a notification problem is logged, not retried into the dead-letter list. */
@Component
public class NotifyEventSubscriber implements EventSubscriber {
    private final NotifyService service;

    public NotifyEventSubscriber(NotifyService service) { this.service = service; }

    @Override public String name() { return "notify"; }

    @Override public boolean accepts(String topic) { return true; }

    @Override public void handle(String topic, String companyCode, Map<String, Object> payload) { service.onEvent(topic, companyCode, payload); }
}
