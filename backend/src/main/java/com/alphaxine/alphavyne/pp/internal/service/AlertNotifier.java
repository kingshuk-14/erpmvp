package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.events.api.EventSubscriber;
import com.alphaxine.alphavyne.pp.api.AlertChannel;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.config.PpModuleConfig;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Delivers alert events (topics pp.alert.raised and pp.alert.escalated, published through the transactional outbox) to the configured channels and records every delivery
 * on the alert ("notified"). Idempotent: a recipient is told once per event and alert. Channel failures are recorded, not thrown, so the outbox does not retry forever.
 */
@Service
public class AlertNotifier implements EventSubscriber {
    private final RecordStores stores;
    private final ConfigApi config;
    private final List<AlertChannel> channels;
    private final Clock clock;

    public AlertNotifier(RecordStores stores, ConfigApi config, List<AlertChannel> channels, Clock clock) { this.stores = stores; this.config = config; this.channels = channels; this.clock = clock; }

    @Override public String name() { return "pp-alert-notifier"; }
    @Override public boolean accepts(String topic) { return topic.startsWith("pp.alert."); }

    @Override
    @SuppressWarnings("unchecked")
    public void handle(String topic, String companyCode, Map<String, Object> payload) {
        String event = topic.endsWith("escalated") ? "ESCALATED" : "RAISED", number = Data.str(payload, "alert");
        Doc a = stores.of("pp").find(PpDocTypes.ALERT, number).orElse(null);
        if (a == null || "CLOSED".equals(a.status())) return;
        List<Object> log = new ArrayList<>(a.data().get("notified") instanceof List<?> x ? x : List.of());
        List<String> wanted = new ArrayList<>();
        for (String c : String.valueOf(config.string(PpModuleConfig.Keys.ALERT_CHANNELS, null)).split(",")) if (!c.isBlank()) wanted.add(c.trim().toUpperCase());
        boolean changed = false;
        for (Object r : (List<Object>) payload.getOrDefault("recipients", List.of()))
            for (String ch : wanted) {
                String key = event + "|" + r + "|" + ch;
                if (log.stream().anyMatch(l -> l instanceof Map<?, ?> m && key.equals(m.get("key")))) continue;
                AlertChannel impl = channels.stream().filter(x -> x.name().equalsIgnoreCase(ch)).findFirst().orElse(null);
                String status;
                if (impl == null) status = "NO_ADAPTER";
                else try { status = impl.send(event, String.valueOf(r), number, Data.str(a.data(), "severity"), Data.str(a.data(), "subject"), Data.str(a.data(), "message")) ? "SENT" : "REFUSED"; } catch (RuntimeException e) { status = "FAILED"; }
                Map<String, Object> rec = new LinkedHashMap<>(); rec.put("key", key); rec.put("event", event); rec.put("to", String.valueOf(r)); rec.put("channel", ch); rec.put("status", status); rec.put("at", java.time.Instant.now(clock).toString());
                log.add(rec); changed = true;
            }
        if (changed) { Doc cur = stores.of("pp").find(PpDocTypes.ALERT, number).orElse(a); stores.of("pp").update(cur.put("notified", log)); }
    }
}
