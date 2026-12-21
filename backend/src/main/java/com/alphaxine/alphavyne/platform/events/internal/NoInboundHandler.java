package com.alphaxine.alphavyne.platform.events.internal;

import com.alphaxine.alphavyne.platform.events.api.InboundHandler;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Keeps the handler list non-empty; its channel name cannot be configured, so it never receives a message. */
@Component
public class NoInboundHandler implements InboundHandler {
    @Override public String channel() { return "__none__"; }
    @Override public void process(String messageId, String companyCode, Map<String, Object> payload) { throw new IllegalStateException("no handler"); }
}
