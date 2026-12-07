package com.alphaxine.alphavyne.platform.events.internal;

import com.alphaxine.alphavyne.platform.events.api.EventSubscriber;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Built-in subscriber: logs every delivered event at debug level (proves the dispatcher path; integrations register their own subscribers). */
@Component
public class EventLogSubscriber implements EventSubscriber {
    private static final Logger log = LoggerFactory.getLogger(EventLogSubscriber.class);

    @Override public String name() { return "event-log"; }

    @Override public boolean accepts(String topic) { return true; }

    @Override public void handle(String topic, String companyCode, Map<String, Object> payload) { log.debug("event {} company={}", topic, companyCode); }
}
