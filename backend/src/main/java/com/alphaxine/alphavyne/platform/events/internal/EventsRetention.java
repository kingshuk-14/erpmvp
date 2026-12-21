package com.alphaxine.alphavyne.platform.events.internal;

import com.alphaxine.alphavyne.platform.common.privacy.KindRetention;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * What the retention run may purge in the events tables (PLATFORM-073): outbox events that were delivered, webhook deliveries that were sent or given up, inbound messages that were processed.
 * Events not yet delivered, parked (DEAD) events and messages in error are never purged. Defaults keep everything (0 days): the numbers are a decision for the data owner (A-2007).
 */
public final class EventsRetention {
    public static final String OUTBOX_DAYS = "events.outbox.retention_days", WEBHOOK_DAYS = "events.webhooks.retention_days", INBOUND_DAYS = "events.inbound.retention_days";
    private EventsRetention() {}

    @Component public static class Outbox extends KindRetention {
        public Outbox(RecordStores s) { super(s, "events", OutboxService.KIND, "DONE"); }
        @Override public String code() { return "EVENTS_OUTBOX"; }
        @Override public String description() { return "Outbox events that were delivered"; }
        @Override public String configKey() { return OUTBOX_DAYS; }
    }

    @Component public static class Deliveries extends KindRetention {
        public Deliveries(RecordStores s) { super(s, "events", WebhookService.DELIVERY, "DONE"); }
        @Override public String code() { return "EVENTS_WEBHOOK"; }
        @Override public String description() { return "Webhook deliveries that were sent"; }
        @Override public String configKey() { return WEBHOOK_DAYS; }
    }

    @Component public static class Inbound extends KindRetention {
        public Inbound(RecordStores s) { super(s, "events", InboundService.MSG, "PROCESSED"); }
        @Override public String code() { return "EVENTS_INBOUND"; }
        @Override public String description() { return "Inbound messages that were processed"; }
        @Override public String configKey() { return INBOUND_DAYS; }
    }

    @Component public static class Keys implements ConfigKeyProvider {
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(OUTBOX_DAYS, ValueType.NUMBER, "Days a delivered outbox event is kept (0 = keep for ever); only the retention run deletes", 0L),
                    new ConfigKeySpec(WEBHOOK_DAYS, ValueType.NUMBER, "Days a sent webhook delivery is kept (0 = keep for ever)", 90L),
                    new ConfigKeySpec(INBOUND_DAYS, ValueType.NUMBER, "Days a processed inbound message is kept (0 = keep for ever)", 90L));
        }
    }
}
