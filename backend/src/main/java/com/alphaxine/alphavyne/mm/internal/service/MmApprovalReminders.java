package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmW3;
import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import com.alphaxine.alphavyne.platform.workflow.api.ApprovalApi;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Reminders and escalation for documents waiting for approval (MM-097, MM-033), opt-in job {@code mm-approval-reminders}. A document that has waited longer than mm.approval.reminder_hours gets one
 * {@code mm.approval.pending} event naming the permission of the current step; longer than mm.approval.escalate_hours, one {@code mm.approval.escalated} event. The notification rules of the platform turn the events into
 * messages. Each stage is sent once per document and approval step. Nothing is approved or changed here. Needs mm.approval.reminder_company (one company code).
 */
@Component
public class MmApprovalReminders implements ScheduledJob {
    static final String[] KINDS = {"PR", "PO", "IV", "MOVE", "STO", "PHYSCOUNT", "CAT_MOVEMENT", "REVALUATION", "RECEIPT_COST", "OUTLINE_AGREEMENT"};
    private final RecordStores stores; private final ConfigApi config; private final EventPublisher events; private final ApprovalApi approvals; private final Clock clock;

    public MmApprovalReminders(RecordStores stores, ConfigApi config, EventPublisher events, ApprovalApi approvals, Clock clock) { this.stores = stores; this.config = config; this.events = events; this.approvals = approvals; this.clock = clock; }

    @Override public String name() { return "mm-approval-reminders"; }

    @Override public Duration interval() { return Duration.ofHours(1); }

    /** Sends the due reminders and escalations; returns how many events were published. */
    public int sweep(String company, Instant now) {
        long remindH = config.number(MmW3.CFG_REMIND_HOURS, company), escalateH = config.number(MmW3.CFG_ESCALATE_HOURS, company);
        if (remindH <= 0 && escalateH <= 0) return 0;
        RecordStore mm = stores.of("mm");
        int n = 0;
        for (String kind : KINDS) {
            for (Doc d : mm.list(RecordStore.Query.of(kind).company(company).status("IN_APPROVAL").limit(10_000))) {
                @SuppressWarnings("unchecked") Map<String, Object> ap = d.data().get("approval") instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
                if (ap == null) continue;
                var req = approvals.latest("mm." + kind, d.number()).orElse(null);
                if (req == null || req.currentStep() == null) continue;
                long hours = Duration.between(d.updatedAt(), now).toHours();
                String step = req.currentLevel() + "";
                String sent = Data.str(ap, "reminded") == null ? "" : Data.str(ap, "reminded");
                String stage = escalateH > 0 && hours >= escalateH ? "escalated" : remindH > 0 && hours >= remindH ? "pending" : null;
                if (stage == null || sent.contains(stage + ":" + step + ";")) continue;
                Map<String, Object> payload = new LinkedHashMap<>(Data.mapOf("docType", "mm." + kind, "document", d.number(), "step", req.currentStep().label(), "permission", req.currentStep().permission(), "maker", req.maker(), "waitingHours", hours, "amount", d.amount(), "currency", d.currency()));
                events.publish("mm.approval." + stage, company, payload);
                Map<String, Object> data = new LinkedHashMap<>(d.data());
                Map<String, Object> ap2 = new LinkedHashMap<>(ap);
                ap2.put("reminded", sent + stage + ":" + step + ";");
                data.put("approval", ap2);
                mm.update(new Doc(d.id(), d.kind(), d.number(), d.companyCode(), d.status(), d.partnerId(), d.docDate(), d.currency(), d.amount(), data, d.createdBy(), d.createdAt(), d.updatedBy(), d.updatedAt(), d.version()));
                n++;
            }
        }
        return n;
    }

    @Override public void run() {
        String co = config.string(MmW3.CFG_REMIND_COMPANY, null);
        if (!config.bool(MmW3.CFG_REMIND, null) || co == null || co.isBlank() || co.contains(",") || co.trim().equals("*")) return;
        sweep(co.trim(), Instant.now(clock));
    }
}
