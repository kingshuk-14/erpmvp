package com.alphaxine.alphavyne.platform.events.internal;

import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import com.alphaxine.alphavyne.platform.events.api.EventSubscriber;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional outbox. {@link #publish} stores an event in the caller's transaction; {@link #dispatch} (run by an administrator or a scheduler)
 * delivers pending events to subscribers, at least once. A failing event is retried up to {@link #MAX_ATTEMPTS} times and then parked as DEAD
 * (visible in the Admin Console, can be retried). Events are never deleted.
 */
@Service
public class OutboxService implements EventPublisher {
    public static final String KIND = "OUTBOX";
    public static final int MAX_ATTEMPTS = 5;

    private final RecordStores stores;
    private final List<EventSubscriber> subscribers;
    private final Clock clock;

    public OutboxService(RecordStores stores, List<EventSubscriber> subscribers, Clock clock) {
        this.stores = stores;
        this.subscribers = subscribers;
        this.clock = clock;
    }

    private RecordStore store() { return stores.of("events"); }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    @Override
    @Transactional
    public void publish(String topic, String companyCode, Map<String, Object> payload) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("topic", topic);
        data.put("payload", payload == null ? Map.of() : payload);
        data.put("attempts", 0L);
        Instant at = now();
        store().insert(new Doc(0, KIND, UUID.randomUUID().toString(), companyCode, "PENDING", null, null, null, 0, data, "system", at, "system", at, 0));
    }

    public record Result(int delivered, int failed, int dead) {}

    @Transactional
    @SuppressWarnings("unchecked")
    public Result dispatch(int max) {
        int ok = 0, failed = 0, dead = 0;
        List<Doc> pending = new ArrayList<>(store().list(RecordStore.Query.of(KIND).status("PENDING").limit(Math.max(1, max))));
        pending.sort(java.util.Comparator.comparingLong(Doc::id));
        for (Doc d : pending) {
            Doc cur = store().findForUpdate(KIND, d.number()).orElse(null);
            if (cur == null || !"PENDING".equals(cur.status())) continue;
            String topic = Data.str(cur.data(), "topic");
            Map<String, Object> payload = (Map<String, Object>) cur.data().getOrDefault("payload", Map.of());
            String error = null;
            com.alphaxine.alphavyne.platform.events.api.EventContext.set(cur.number());
            try {
            for (EventSubscriber s : subscribers) {
                if (!s.accepts(topic)) continue;
                try { s.handle(topic, cur.companyCode(), payload); }
                catch (RuntimeException e) { error = s.name() + ": " + e.getMessage(); break; }
            }
            } finally { com.alphaxine.alphavyne.platform.events.api.EventContext.set(null); }
            Map<String, Object> data = new LinkedHashMap<>(cur.data());
            long attempts = Data.lng(data, "attempts") + 1;
            data.put("attempts", attempts);
            String status;
            if (error == null) { status = "DONE"; ok++; data.remove("error"); }
            else { data.put("error", error); status = attempts >= MAX_ATTEMPTS ? "DEAD" : "PENDING"; if (status.equals("DEAD")) dead++; else failed++; }
            store().update(new Doc(cur.id(), KIND, cur.number(), cur.companyCode(), status, null, null, null, 0, data, cur.createdBy(), cur.createdAt(), "system", now(), cur.version()));
        }
        return new Result(ok, failed, dead);
    }

    @Transactional
    public int retryDead() {
        int n = 0;
        for (Doc d : store().list(RecordStore.Query.of(KIND).status("DEAD").limit(500))) {
            Map<String, Object> data = new LinkedHashMap<>(d.data());
            data.put("attempts", 0L);
            if (store().update(new Doc(d.id(), KIND, d.number(), d.companyCode(), "PENDING", null, null, null, 0, data, d.createdBy(), d.createdAt(), "system", now(), d.version()))) n++;
        }
        return n;
    }

    public List<Doc> list(String status, int limit) {
        RecordStore.Query q = RecordStore.Query.of(KIND).limit(limit);
        return store().list(status == null || status.isBlank() ? q : q.status(status));
    }
}
