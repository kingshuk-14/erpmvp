package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.config.PpModuleConfig;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bottleneck and exception alerts for a plant (PP-009). A scan evaluates the rules and keeps one alert per condition (idempotent by key): new conditions open an alert,
 * conditions that no longer hold close it. Rules: work-centre overload within the horizon, late orders (scheduled finish after the due date or due date passed),
 * stalled orders (no change for the configured days), component shortage on released orders, rework open. A scan is triggered by the supervisor screen (which polls)
 * or any caller of the endpoint; there is no push channel in this version.
 */
@Service
public class AlertService {
    private final RecordStores stores;
    private final SchedulingService scheduling;
    private final StockApi stock;
    private final ConfigApi config;
    private final NumberingApi numbering;
    private final Clock clock;
    private final com.alphaxine.alphavyne.platform.events.api.EventPublisher events;

    public AlertService(RecordStores stores, SchedulingService scheduling, StockApi stock, ConfigApi config, NumberingApi numbering, Clock clock, com.alphaxine.alphavyne.platform.events.api.EventPublisher events) {
        this.events = events; this.stores = stores; this.scheduling = scheduling; this.stock = stock; this.config = config; this.numbering = numbering; this.clock = clock;
    }

    private record Cond(String key, String rule, String subject, String severity, String message) {}

    @Transactional
    public Map<String, Object> scan(String plant, String actor) {
        LocalDate today = LocalDate.now(clock);
        Map<String, Cond> found = new LinkedHashMap<>();
        long overBp = Math.max(1, config.number(PpModuleConfig.Keys.ALERT_OVERLOAD_BP, null)), stalledDays = Math.max(1, config.number(PpModuleConfig.Keys.ALERT_STALLED_DAYS, null)), horizon = Math.max(1, config.number(PpModuleConfig.Keys.ALERT_HORIZON_DAYS, null));
        for (Map<String, Object> wc : scheduling.capacity(plant, today, (int) horizon)) {
            long worst = 0; String day = null;
            for (Object o : (List<?>) wc.get("days")) { @SuppressWarnings("unchecked") Map<String, Object> d = (Map<String, Object>) o; long u = Data.lng(d, "utilisationBp"); if (u > overBp && u > worst) { worst = u; day = Data.str(d, "date"); } }
            if (day != null) found.put("OVERLOAD|" + wc.get("workCentre"), new Cond("OVERLOAD|" + wc.get("workCentre"), "OVERLOAD", String.valueOf(wc.get("workCentre")), worst >= 15000 ? "CRITICAL" : "WARNING",
                    "Work centre " + wc.get("workCentre") + " is booked at " + worst / 100 + "% of its capacity on " + day + "."));
        }
        for (String st : new String[] {"CREATED", "RELEASED", "IN_PROGRESS"})
            for (Doc o : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PRODORDER).status(st).limit(5000))) {
                if (!plant.equals(Data.str(o.data(), "plant"))) continue;
                String due = Data.str(o.data(), "dueDate");
                boolean pastDue = due != null && LocalDate.parse(due).isBefore(today), schedLate = Boolean.TRUE.equals(o.data().get("scheduleLate"));
                if (pastDue) found.put("LATE|" + o.number(), new Cond("LATE|" + o.number(), "LATE", o.number(), "CRITICAL", "Order " + o.number() + " was due " + due + " and is " + o.status() + "."));
                else if (schedLate) found.put("LATE|" + o.number(), new Cond("LATE|" + o.number(), "LATE", o.number(), "WARNING", "Order " + o.number() + " is scheduled to finish " + Data.str(o.data(), "scheduledFinish") + ", after its due date " + due + "."));
                if (!"CREATED".equals(st) && o.updatedAt() != null && ChronoUnit.DAYS.between(o.updatedAt(), Instant.now(clock)) >= stalledDays)
                    found.put("STALLED|" + o.number(), new Cond("STALLED|" + o.number(), "STALLED", o.number(), "WARNING", "Order " + o.number() + " has not changed for " + ChronoUnit.DAYS.between(o.updatedAt(), Instant.now(clock)) + " days."));
                if (!"CREATED".equals(st)) for (Map<String, Object> l : Data.lines(o.data())) {
                    long left = Data.lng(l, "qtyMilli") - Data.lng(l, "issuedMilli");
                    if (left > 0 && stock.availableIn(Data.str(l, "component"), plant, Data.str(o.data(), "storageLocation")) < left)
                        found.put("SHORTAGE|" + o.number() + "|" + Data.str(l, "component"), new Cond("SHORTAGE|" + o.number() + "|" + Data.str(l, "component"), "SHORTAGE", o.number(), "WARNING", "Order " + o.number() + " lacks " + Data.str(l, "component") + ": " + Qty.text(left) + " still to issue, less in stock."));
                }
                if ("REWORK".equals(Data.str(o.data(), "orderType"))) found.put("REWORK_OPEN|" + o.number(), new Cond("REWORK_OPEN|" + o.number(), "REWORK_OPEN", o.number(), "INFO", "Rework order " + o.number() + " for " + Data.str(o.data(), "parentOrder") + " is open (" + o.status() + ")."));
            }
        Map<String, Doc> existing = new LinkedHashMap<>();
        for (Doc a : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.ALERT).limit(10000))) if (plant.equals(Data.str(a.data(), "plant")) && !"CLOSED".equals(a.status())) existing.put(Data.str(a.data(), "key"), a);
        int opened = 0, closed = 0;
        Instant at = Instant.now(clock);
        for (Cond c : found.values()) {
            if (existing.containsKey(c.key())) {
                Doc a = existing.get(c.key());
                if (!c.message().equals(Data.str(a.data(), "message")) || !c.severity().equals(Data.str(a.data(), "severity"))) stores.of("pp").update(a.put("message", c.message()).put("severity", c.severity()));
                continue;
            }
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("plant", plant); d.put("rule", c.rule()); d.put("subject", c.subject()); d.put("severity", c.severity()); d.put("message", c.message()); d.put("raisedOn", today.toString()); d.put("key", c.key());
            d.put("raisedAt", at.toString());
            Doc ins = stores.of("pp").insert(new Doc(0, PpDocTypes.ALERT, numbering.next("PP_" + PpDocTypes.ALERT, "*", 0), null, "OPEN", null, today, null, 0, d, actor, at, actor, at, 0));
            announce("pp.alert.raised", ins, routing(c.rule()));
            opened++;
        }
        for (Map.Entry<String, Doc> e : existing.entrySet()) if (!found.containsKey(e.getKey())) {
            Doc a = e.getValue().withStatus("CLOSED").put("closedBy", "scan: condition cleared");
            stores.of("pp").update(a); closed++;
        }
        int escalated = 0;
        long escalateHours = config.number(PpModuleConfig.Keys.ALERT_ESCALATE_HOURS, null);
        String escalationRole = config.string(PpModuleConfig.Keys.ALERT_ESCALATION_ROLE, null);
        if (escalateHours > 0 && escalationRole != null && !escalationRole.isBlank())
            for (Doc a : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.ALERT).status("OPEN").limit(10000))) {
                if (!plant.equals(Data.str(a.data(), "plant")) || Boolean.TRUE.equals(a.data().get("escalated")) || Data.str(a.data(), "raisedAt") == null) continue;
                if (ChronoUnit.HOURS.between(Instant.parse(Data.str(a.data(), "raisedAt")), at) < escalateHours) continue;
                Doc up = a.put("escalated", true).put("escalatedAt", at.toString());
                stores.of("pp").update(up);
                announce("pp.alert.escalated", up, List.of(escalationRole.trim()));
                escalated++;
            }
        List<Doc> open = new ArrayList<>();
        for (Doc a : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.ALERT).limit(10000))) if (plant.equals(Data.str(a.data(), "plant")) && !"CLOSED".equals(a.status())) open.add(a);
        return Data.mapOf("plant", plant, "opened", opened, "closed", closed, "escalated", escalated, "open", open);
    }

    /** Roles told about an alert of the rule, from configuration pp.alert.routing ("RULE=role,role;RULE=role"); no entry means nobody is pushed (the alert is still on the page). */
    List<String> routing(String rule) {
        for (String part : String.valueOf(config.string(PpModuleConfig.Keys.ALERT_ROUTING, null)).split(";")) {
            String[] kv = part.split("=", 2);
            if (kv.length == 2 && kv[0].trim().equalsIgnoreCase(rule)) { List<String> out = new ArrayList<>(); for (String r : kv[1].split(",")) if (!r.isBlank()) out.add(r.trim()); return out; }
        }
        return List.of();
    }

    private void announce(String topic, Doc alert, List<String> recipients) {
        if (events == null || recipients.isEmpty()) return;
        events.publish(topic, null, Data.mapOf("alert", alert.number(), "plant", Data.str(alert.data(), "plant"), "rule", Data.str(alert.data(), "rule"), "severity", Data.str(alert.data(), "severity"), "recipients", recipients));
    }
}
