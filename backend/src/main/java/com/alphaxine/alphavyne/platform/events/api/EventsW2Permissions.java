package com.alphaxine.alphavyne.platform.events.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Webhooks to external systems (PLATFORM-111) and inbound messages (PLATFORM-112). */
@Component
public class EventsW2Permissions implements PermissionProvider {
    public static final String HOOK_READ = "events.webhook.read", HOOK_MANAGE = "events.webhook.manage", INBOUND_POST = "events.inbound.post", INBOUND_READ = "events.inbound.read", INBOUND_MANAGE = "events.inbound.manage";

    @Override public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(HOOK_READ, "See webhook subscriptions and their deliveries (never the secret)"),
                new PermissionDef(HOOK_MANAGE, "Create, switch off and test webhook subscriptions; retry or replay a delivery"),
                new PermissionDef(INBOUND_POST, "Send an inbound integration message (for a service account)"),
                new PermissionDef(INBOUND_READ, "See inbound integration messages and their errors"),
                new PermissionDef(INBOUND_MANAGE, "Reprocess or set aside an inbound message that failed"));
    }
}
