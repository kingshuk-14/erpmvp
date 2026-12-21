package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * MM-100: opt-in job ("mm-expiry-alert" in alphavyne.jobs.names). Publishes one event per LIMIT or BLANKET order that ends soon ({@code mm.po.validity_expiring}) and per draft order that waits too long for release
 * ({@code mm.po.release_reminder}); the notification rules of the platform turn them into messages. Reads only; does nothing until mm.w1.expiry_company names one company code.
 */
@Component
public class MmW1Jobs implements ScheduledJob {
    private final MmW1Service svc; private final ConfigApi config; private final EventPublisher events; private final Clock clock;

    public MmW1Jobs(MmW1Service svc, ConfigApi config, EventPublisher events, Clock clock) { this.svc = svc; this.config = config; this.events = events; this.clock = clock; }

    @Override public String name() { return "mm-expiry-alert"; }

    @Override public Duration interval() { return Duration.ofHours(24); }

    /** Publishes the events; returns how many were published. */
    public int sweep(String company, LocalDate today) {
        Map<String, List<Doc>> due = svc.due(company, today, config.number(MmW1.CFG_EXPIRY_DAYS, company), config.number(MmW1.CFG_REMINDER_DAYS, company));
        int n = 0;
        for (Doc po : due.get("ending")) { events.publish("mm.po.validity_expiring", company, Data.mapOf("po", po.number(), "vendor", po.partnerId(), "validTo", Data.str(po.data(), "validTo"), "date", today.toString())); n++; }
        for (Doc po : due.get("drafts")) { events.publish("mm.po.release_reminder", company, Data.mapOf("po", po.number(), "vendor", po.partnerId(), "docDate", String.valueOf(po.docDate()), "date", today.toString())); n++; }
        return n;
    }

    @Override public void run() {
        String co = config.string(MmW1.CFG_EXPIRY_COMPANY, null);
        if (co == null || co.isBlank() || co.contains(",") || co.trim().equals("*")) return;
        sweep(co.trim(), LocalDate.now(clock));
    }
}
