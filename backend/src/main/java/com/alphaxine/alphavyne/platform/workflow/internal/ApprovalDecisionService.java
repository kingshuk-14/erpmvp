package com.alphaxine.alphavyne.platform.workflow.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.workflow.api.ApprovalApi;
import com.alphaxine.alphavyne.platform.workflow.api.ApprovalListener;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decisions on approval requests. Rules: the approver must hold the current step's permission and have access to the company code; the maker can never
 * approve their own request; the same person cannot approve two levels of one request (four eyes at every level).
 */
@Service
public class ApprovalDecisionService {
    private final WorkflowService workflow;
    private final List<ApprovalListener> listeners;
    private final AuditLog audit;
    private final Clock clock;

    public ApprovalDecisionService(WorkflowService workflow, List<ApprovalListener> listeners, AuditLog audit, Clock clock) {
        this.workflow = workflow;
        this.listeners = listeners;
        this.audit = audit;
        this.clock = clock;
    }

    /** May this person decide this request now? Returns the reason it cannot, or null. */
    @SuppressWarnings("unchecked")
    static String blocker(ApprovalApi.Request r, Doc d, Principal who) {
        if (!"PENDING".equals(r.status())) return "The request is " + r.status() + ".";
        ApprovalApi.Step step = r.currentStep();
        if (step == null || !who.has(step.permission())) return "Step '" + (step == null ? "?" : step.label()) + "' needs the permission " + (step == null ? "?" : step.permission()) + ".";
        if (r.companyCode() != null && !who.canAccess(Principal.SCOPE_COMPANY_CODE, r.companyCode())) return "You have no access to company code " + r.companyCode() + ".";
        if (who.username().equals(r.maker())) return "Segregation of duties: you submitted this request and cannot approve it.";
        for (Map<String, Object> h : r.history()) if (who.username().equals(Data.str(h, "by")) && "APPROVED".equals(Data.str(h, "decision"))) return "Segregation of duties: you already approved an earlier level of this request.";
        return null;
    }

    @Transactional(readOnly = true)
    public List<Doc> inbox(Principal who) {
        List<Doc> out = new ArrayList<>();
        for (Doc d : workflow.requests("PENDING")) if (blocker(WorkflowService.view(d), d, who) == null) out.add(d);
        return out;
    }

    @Transactional
    public Doc decide(String number, boolean approve, String comment, Principal who) {
        Doc d = workflow.store().findForUpdate(WorkflowService.REQUEST, number).orElseThrow(() -> new PlatformException.NotFound("Approval request " + number + " not found."));
        ApprovalApi.Request r = WorkflowService.view(d);
        String why = blocker(r, d, who);
        if (why != null) {
            if (!"PENDING".equals(r.status())) throw new PlatformException.Conflict(why);
            throw new PlatformException.Forbidden(why);
        }
        if (!approve && (comment == null || comment.isBlank())) throw new PlatformException.Invalid("A comment is required to reject.");
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        List<Map<String, Object>> hist = new ArrayList<>(r.history());
        hist.add(Data.mapOf("level", (long) r.currentLevel(), "by", who.username(), "decision", approve ? "APPROVED" : "REJECTED",
                "comment", comment == null ? "" : comment.trim(), "at", Instant.now(clock).truncatedTo(ChronoUnit.SECONDS).toString()));
        data.put("history", hist);
        String status = "PENDING";
        boolean finished = false;
        if (!approve) { status = "REJECTED"; finished = true; }
        else if (r.steps().stream().noneMatch(s -> s.level() > r.currentLevel())) { status = "APPROVED"; finished = true; }
        else data.put("currentLevel", (long) r.currentLevel() + 1);
        Doc n = new Doc(d.id(), d.kind(), d.number(), d.companyCode(), status, null, null, d.currency(), d.amount(), data, d.createdBy(), d.createdAt(), who.username(),
                Instant.now(clock).truncatedTo(ChronoUnit.MICROS), d.version());
        if (!workflow.store().update(n)) throw new PlatformException.Conflict("The request was decided by someone else; reload.");
        audit.record(AuditEvent.of(who.username(), "workflow", approve ? "APPROVED" : "REJECTED", "approval_request", number).withDetail(r.title() + " level " + r.currentLevel()));
        Doc saved = workflow.store().find(WorkflowService.REQUEST, number).orElseThrow();
        if (finished) {
            ApprovalApi.Request done = WorkflowService.view(saved);
            for (ApprovalListener l : listeners) if (l.handles(done.docType())) l.decided(done, approve, comment, who);
        }
        return saved;
    }
}
