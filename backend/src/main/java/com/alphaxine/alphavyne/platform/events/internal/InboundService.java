package com.alphaxine.alphavyne.platform.events.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import com.alphaxine.alphavyne.platform.events.api.InboundHandler;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Inbound integration messages (PLATFORM-112, like IDoc inbound with BD87): a partner system posts a JSON message to a channel; the message is stored first (RECEIVED), then processed by
 * the channel's {@link InboundHandler} or, when the channel has none, published as the event inbound.{channel}. A repeated message id is recognised and not processed twice. A message that fails
 * is kept with its error (ERROR) and can be reprocessed or set aside by an operator. Only channels listed in events.inbound.channels exist; off until events.inbound.enabled.
 */
@Service
public class InboundService {
    public static final String MSG = "INBOUND_MSG", MODULE = "events", ENABLED = "events.inbound.enabled", CHANNELS = "events.inbound.channels", MAX_BYTES = "events.inbound.max_bytes";
    private final RecordStores stores;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;
    private final List<InboundHandler> handlers;
    private final EventPublisher events;

    public InboundService(RecordStores stores, ConfigApi config, AuditLog audit, Clock clock, List<InboundHandler> handlers, EventPublisher events) {
        this.stores = stores; this.config = config; this.audit = audit; this.clock = clock; this.handlers = handlers; this.events = events;
    }

    private RecordStore store() { return stores.of(MODULE); }
    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }
    public boolean enabled() { return config.bool(ENABLED, "*"); }

    public record Receipt(String id, String status, boolean duplicate) {}

    /** Stores the message. Processing is a separate step (separate transaction) so that a failing handler can never lose the message. */
    @Transactional
    public Receipt receive(String channel, String messageId, String companyCode, Map<String, Object> payload, Principal by) {
        if (!enabled()) throw new PlatformException.Conflict("Inbound integration is switched off (events.inbound.enabled).");
        if (channel == null || !config.stringList(CHANNELS, "*").contains(channel)) throw new PlatformException.NotFound("No inbound channel " + channel + ".");
        if (messageId == null || !messageId.matches("[A-Za-z0-9._:-]{1,100}")) throw new PlatformException.Invalid("The message id is 1 to 100 letters, digits or . _ : -.");
        String text = Json.write(payload == null ? Map.of() : payload);
        long max = config.number(MAX_BYTES, "*");
        if (max > 0 && text.length() > max) throw new PlatformException.Invalid("The message is larger than " + max + " characters.");
        String id = channel + "~" + messageId;
        Doc ex = store().find(MSG, id).orElse(null);
        if (ex != null) return new Receipt(id, ex.status(), true);
        Instant at = now();
        store().insert(new Doc(0, MSG, id, companyCode == null || companyCode.isBlank() ? null : companyCode, "RECEIVED", null, null, null, 0,
                Data.mapOf("channel", channel, "messageId", messageId, "payload", text, "attempts", 0L, "error", "", "sender", by.username()), by.username(), at, by.username(), at, 0));
        audit.record(AuditEvent.of(by.username(), MODULE, "INBOUND_RECEIVED", "inbound_message", id).withDetail(text.length() + " characters"));
        return new Receipt(id, "RECEIVED", false);
    }

    /** Processes one message (RECEIVED or ERROR). The handler's failure is recorded on the message; it is not rethrown. */
    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> process(String id, Principal by) {
        Doc d = store().findForUpdate(MSG, id).orElseThrow(() -> new PlatformException.NotFound("No inbound message " + id + "."));
        if (!"RECEIVED".equals(d.status()) && !"ERROR".equals(d.status())) throw new PlatformException.Conflict("The message is " + d.status() + ".");
        String channel = Data.str(d.data(), "channel");
        Map<String, Object> payload = Json.parseObject(Data.str(d.data(), "payload"));
        String error = null;
        try {
            InboundHandler h = handlers.stream().filter(x -> x.channel().equals(channel)).findFirst().orElse(null);
            if (h != null) h.process(Data.str(d.data(), "messageId"), d.companyCode(), payload);
            else events.publish("inbound." + channel, d.companyCode(), Map.of("messageId", Data.str(d.data(), "messageId"), "payload", payload));
        } catch (RuntimeException e) { error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        data.put("attempts", Data.lng(d.data(), "attempts") + 1);
        data.put("error", error == null ? "" : error.substring(0, Math.min(300, error.length())));
        store().update(new Doc(d.id(), MSG, d.number(), d.companyCode(), error == null ? "PROCESSED" : "ERROR", null, null, null, 0, data, d.createdBy(), d.createdAt(), by.username(), now(), d.version()));
        audit.record(AuditEvent.of(by.username(), MODULE, error == null ? "INBOUND_PROCESSED" : "INBOUND_FAILED", "inbound_message", id).withDetail(error));
        return Data.mapOf("id", id, "status", error == null ? "PROCESSED" : "ERROR", "error", error);
    }

    @Transactional
    public Map<String, Object> setAside(String id, String note, Principal by) {
        Doc d = store().findForUpdate(MSG, id).orElseThrow(() -> new PlatformException.NotFound("No inbound message " + id + "."));
        if ("PROCESSED".equals(d.status())) throw new PlatformException.Conflict("The message was processed.");
        store().update(d.put("note", note == null ? "" : note).withStatus("IGNORED"));
        audit.record(AuditEvent.of(by.username(), MODULE, "INBOUND_SET_ASIDE", "inbound_message", id).withDetail(note));
        return Data.mapOf("id", id, "status", "IGNORED");
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String status, String channel) {
        RecordStore.Query q = RecordStore.Query.of(MSG).limit(500);
        if (status != null && !status.isBlank()) q = q.status(status);
        if (channel != null && !channel.isBlank()) q = q.data("channel", channel);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : store().list(q)) out.add(Data.mapOf("id", d.number(), "channel", Data.str(d.data(), "channel"), "messageId", Data.str(d.data(), "messageId"), "status", d.status(), "attempts", Data.lng(d.data(), "attempts"),
                "error", Data.str(d.data(), "error"), "sender", Data.str(d.data(), "sender"), "receivedAt", d.createdAt().toString()));
        out.sort(Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.get("receivedAt"))).reversed());
        return out;
    }

    @Component public static class Keys implements ConfigKeyProvider {
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(ENABLED, ValueType.BOOLEAN, "Inbound integration: partner systems post JSON messages to named channels (POST /api/events/inbound/{channel}) with a service account. Off: every message is refused (A-2005)", false),
                    new ConfigKeySpec(CHANNELS, ValueType.STRING_LIST, "Channel names that exist (lower case letters, digits, _). A channel with no handler publishes the event inbound.{channel}. Empty = none", List.of()),
                    new ConfigKeySpec(MAX_BYTES, ValueType.NUMBER, "Largest accepted message in characters (0 = no limit)", 200000L));
        }
    }
}
