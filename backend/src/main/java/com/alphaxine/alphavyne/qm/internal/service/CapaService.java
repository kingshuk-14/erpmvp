package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CAPA tracking and supplier notice on non-conformance reports (QM-003). Every report in status ACTION carries an owner and a due date; {@link #due} lists those due within the reminder
 * window or overdue, and {@link #remind} publishes one reminder event per action and kind (qm.capa.due, qm.capa.overdue) through the transactional outbox, remembering what it sent so a second
 * run sends nothing new. {@link #notifySupplier} records a notice to the supplier named on the report and publishes qm.ncr.supplier_notice. Delivery (e-mail, supplier portal) is an adapter
 * on the outbox (approval A-320); nothing leaves the system here.
 */
@Service
public class CapaService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final EventPublisher events;
    private final Clock clock;

    public CapaService(RecordStores stores, ConfigApi config, EventPublisher events, Clock clock) { this.stores = stores; this.config = config; this.events = events; this.clock = clock; }

    private RecordStore store() { return stores.of("qm"); }

    public List<Map<String, Object>> due(LocalDate asOf) {
        LocalDate on = asOf == null ? LocalDate.now(clock) : asOf;
        long window = Math.max(0, config.number(QmConfig.Keys.CAPA_REMIND_DAYS, null));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc n : store().list(RecordStore.Query.of(QmDocTypes.NCR).status("ACTION").limit(100000))) {
            String due = Data.str(n.data(), "dueDate");
            if (due == null) continue;
            long left = java.time.temporal.ChronoUnit.DAYS.between(on, LocalDate.parse(due));
            if (left > window) continue;
            out.add(Data.mapOf("ncr", n.number(), "title", Data.str(n.data(), "title"), "owner", Data.str(n.data(), "owner"), "action", Data.str(n.data(), "action"), "dueDate", due, "daysLeft", left, "state", left < 0 ? "OVERDUE" : "DUE", "supplier", Data.str(n.data(), "supplier")));
        }
        out.sort((a, b) -> Long.compare(Data.lng(a, "daysLeft"), Data.lng(b, "daysLeft")));
        return out;
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> remind(LocalDate asOf, String actor) {
        int sent = 0;
        List<String> numbers = new ArrayList<>();
        for (Map<String, Object> d : due(asOf)) {
            Doc n = store().find(QmDocTypes.NCR, (String) d.get("ncr")).orElseThrow();
            List<String> done = new ArrayList<>(n.data().get("remindersSent") instanceof List<?> l ? (List<String>) l : List.of());
            String kind = "OVERDUE".equals(d.get("state")) ? "overdue" : "due";
            if (done.contains(kind)) continue;
            done.add(kind);
            store().update(n.put("remindersSent", done).put("lastReminderAt", Instant.now(clock).toString()));
            events.publish("qm.capa." + kind, null, Data.mapOf("ncr", n.number(), "owner", Data.str(n.data(), "owner"), "dueDate", Data.str(n.data(), "dueDate"), "action", Data.str(n.data(), "action")));
            sent++; numbers.add(n.number());
        }
        return Data.mapOf("sent", sent, "ncrs", numbers, "by", actor);
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public Doc notifySupplier(String number, String message, String actor) {
        Doc n = store().findForUpdate(QmDocTypes.NCR, number).orElseThrow(() -> new PlatformException.NotFound("Non-conformance report " + number + " does not exist."));
        String supplier = Data.str(n.data(), "supplier");
        if (supplier == null) throw new PlatformException.Invalid("Report " + number + " names no supplier; a notice goes to the supplier the defect came from.");
        if ("CLOSED".equals(n.status())) throw new PlatformException.Conflict("Report " + number + " is closed.");
        if (message == null || message.isBlank()) throw new PlatformException.Invalid("Write the notice to the supplier.");
        List<Object> notices = new ArrayList<>(n.data().get("supplierNotices") instanceof List<?> l ? (List<Object>) l : List.of());
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("at", Instant.now(clock).toString()); rec.put("by", actor); rec.put("supplier", supplier); rec.put("message", message.trim()); rec.put("delivery", "QUEUED");
        notices.add(rec);
        Doc saved = n.put("supplierNotices", notices);
        if (!store().update(saved)) throw new PlatformException.Conflict("Report " + number + " was changed concurrently; retry.");
        events.publish("qm.ncr.supplier_notice", null, Data.mapOf("ncr", number, "supplier", supplier, "message", message.trim(), "title", Data.str(n.data(), "title")));
        return saved;
    }
}
