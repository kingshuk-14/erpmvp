package com.alphaxine.alphavyne.platform.workflow.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reminder and escalation of approval requests that wait too long (PLATFORM-049). Everything is off until workflow.escalation.enabled; the sweep publishes events
 * (workflow.request.reminder, workflow.request.escalated) that notification rules turn into messages, and marks the request escalated so that holders of
 * workflow.approval.escalated may decide it too. It never approves or rejects anything. At most one reminder and one escalation per approval level.
 */
@Service
public class EscalationService {
    private final WorkflowService workflow;
    private final AuditLog audit;
    private final Clock clock;

    public EscalationService(WorkflowService workflow, AuditLog audit, Clock clock) { this.workflow = workflow; this.audit = audit; this.clock = clock; }

    public record Result(int reminded, int escalated) {}

    @Transactional
    public Result sweep(String actor) {
        if (!workflow.flag(WorkflowConfigKeys.ESCALATION) || workflow.events() == null) return new Result(0, 0);
        long remindH = workflow.number(WorkflowConfigKeys.REMIND_HOURS), escH = workflow.number(WorkflowConfigKeys.ESCALATE_HOURS);
        Instant now = Instant.now(clock);
        int reminded = 0, escalated = 0, seen = 0, max = com.alphaxine.alphavyne.platform.common.jobs.JobParameters.bounded("max", Integer.MAX_VALUE, 1, 100000);   // job variant (PLATFORM-062): most requests looked at in one run
        for (Doc d : workflow.requests("PENDING")) {
            if (++seen > max) break;
            Doc cur = workflow.store().findForUpdate(WorkflowService.REQUEST, d.number()).orElse(null);
            if (cur == null || !"PENDING".equals(cur.status())) continue;
            long level = Data.lng(cur.data(), "currentLevel");
            Duration waited = Duration.between(cur.updatedAt(), now);
            Map<String, Object> data = new LinkedHashMap<>(cur.data());
            boolean changed = false;
            Object ap = cur.data().get("approvers");
            String approver = ap instanceof Map<?, ?> m && m.get(String.valueOf(level)) != null ? String.valueOf(m.get(String.valueOf(level))) : "";
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("number", cur.number()); payload.put("docType", Data.str(cur.data(), "docType")); payload.put("docId", Data.str(cur.data(), "docId"));
            payload.put("title", Data.str(cur.data(), "title")); payload.put("level", level); payload.put("approver", approver); payload.put("maker", Data.str(cur.data(), "maker"));
            payload.put("waitedHours", waited.toHours());
            if (escH > 0 && waited.toHours() >= escH && data.get("escalatedAt") == null) {
                data.put("escalatedAt", now.truncatedTo(ChronoUnit.SECONDS).toString());
                payload.put("dedup", cur.number() + ":" + level + ":escalated");
                workflow.events().publish("workflow.request.escalated", cur.companyCode(), payload);
                audit.record(AuditEvent.of(actor, "workflow", "REQUEST_ESCALATED", "approval_request", cur.number()).withDetail("waited " + waited.toHours() + " hours at level " + level));
                escalated++; changed = true;
            } else if (remindH > 0 && waited.toHours() >= remindH && data.get("remindedAt") == null) {
                data.put("remindedAt", now.truncatedTo(ChronoUnit.SECONDS).toString());
                payload.put("dedup", cur.number() + ":" + level + ":reminder");
                workflow.events().publish("workflow.request.reminder", cur.companyCode(), payload);
                reminded++; changed = true;
            }
            // updated_at must not move: the wait is measured from the last decision, not from the sweep
            if (changed) workflow.store().update(new Doc(cur.id(), cur.kind(), cur.number(), cur.companyCode(), cur.status(), null, null, cur.currency(), cur.amount(), data, cur.createdBy(), cur.createdAt(), cur.updatedBy(), cur.updatedAt(), cur.version()));
        }
        return new Result(reminded, escalated);
    }
}
