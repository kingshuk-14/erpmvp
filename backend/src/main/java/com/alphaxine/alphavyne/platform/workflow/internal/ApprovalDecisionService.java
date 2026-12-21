package com.alphaxine.alphavyne.platform.workflow.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.workflow.api.ApprovalApi;
import com.alphaxine.alphavyne.platform.workflow.api.ApprovalListener;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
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
    private DelegationService delegations;

    public ApprovalDecisionService(WorkflowService workflow, List<ApprovalListener> listeners, AuditLog audit, Clock clock) {
        this.workflow = workflow;
        this.listeners = listeners;
        this.audit = audit;
        this.clock = clock;
    }

    /** Delegation is optional (manual wirings of the tests do not have it). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setDelegations(DelegationService delegations) { this.delegations = delegations; }

    /** Who may decide: the person themself (actingFor null), or a substitute acting for a delegator; or nobody (reason set). */
    record Check(String actingFor, String reason, Integer level) {
        Check(String actingFor, String reason) { this(actingFor, reason, null); }
    }

    Check check(ApprovalApi.Request r, Doc d, Principal who) {
        boolean par = workflow.flag(WorkflowConfigKeys.PARALLEL);
        Check m = match(r, d, who, par);
        if (m.reason() == null) return m;
        String own = m.reason();
        if (!workflow.flag(WorkflowConfigKeys.DELEGATION) || delegations == null || !"PENDING".equals(r.status())) return new Check(null, own);
        if (who.username().equals(r.maker())) return new Check(null, own);
        for (Map<String, Object> h : r.history()) if (who.username().equals(Data.str(h, "by")) || who.username().equals(Data.str(h, "onBehalfOf"))) return new Check(null, own);
        for (String delegator : delegations.delegatorsOf(who.username(), r.docType())) {
            Principal dp = delegations.principal(delegator).orElse(null);
            if (dp != null) { Check dm = match(r, d, dp, par); if (dm.reason() == null) return new Check(delegator, null, dm.level()); }
        }
        return new Check(null, own);
    }

    /** May this person decide this request now? Returns the reason it cannot, or null. */
    @SuppressWarnings("unchecked")
    static String blocker(ApprovalApi.Request r, Doc d, Principal who) { return blocker(r, d, who, r.currentStep()); }

    /** The steps that are open now: the current one, or (parallel levels on) every not yet approved level of its group. */
    @SuppressWarnings("unchecked")
    static List<ApprovalApi.Step> activeSteps(ApprovalApi.Request r, Doc d, boolean parallel) {
        ApprovalApi.Step cur = r.currentStep();
        if (cur == null || !parallel) return cur == null ? List.of() : List.of(cur);
        String g = null;
        for (Map<String, Object> s : (List<Map<String, Object>>) d.data().get("steps")) if (Data.lng(s, "level") == cur.level()) g = Data.str(s, "group");
        if (g == null) return List.of(cur);
        List<ApprovalApi.Step> out = new ArrayList<>();
        for (Map<String, Object> s : (List<Map<String, Object>>) d.data().get("steps")) {
            if (!g.equals(Data.str(s, "group"))) continue;
            int lv = (int) Data.lng(s, "level");
            boolean done = r.history().stream().anyMatch(h -> "APPROVED".equals(Data.str(h, "decision")) && Data.lng(h, "level") == lv);
            if (!done) out.add(new ApprovalApi.Step(lv, Data.str(s, "permission"), Data.str(s, "label")));
        }
        return out.isEmpty() ? List.of(cur) : out;
    }

    static Check match(ApprovalApi.Request r, Doc d, Principal who, boolean parallel) {
        String first = null;
        for (ApprovalApi.Step st : activeSteps(r, d, parallel)) {
            String why = blocker(r, d, who, st);
            if (why == null) return new Check(null, null, st.level());
            if (first == null) first = why;
        }
        return new Check(null, first == null ? blocker(r, d, who, null) : first, null);
    }

    static String blocker(ApprovalApi.Request r, Doc d, Principal who, ApprovalApi.Step step) {
        if (!"PENDING".equals(r.status())) return "The request is " + r.status() + ".";
        Object ap = d.data().get("approvers");
        String assigned = ap instanceof Map<?, ?> m && step != null ? (String) m.get(String.valueOf(step.level())) : null;
        boolean escalated = d.data().get("escalatedAt") != null && who.has(WorkflowPermissions.ESCALATED);
        if (assigned != null && !assigned.equals(who.username()) && !escalated) return "Step '" + step.label() + "' is assigned to " + assigned + " (or their substitute).";
        if (!escalated && (step == null || !who.has(step.permission()))) return "Step '" + (step == null ? "?" : step.label()) + "' needs the permission " + (step == null ? "?" : step.permission()) + ".";
        if (r.companyCode() != null && !who.canAccess(Principal.SCOPE_COMPANY_CODE, r.companyCode())) return "You have no access to company code " + r.companyCode() + ".";
        if (who.username().equals(r.maker())) return "Segregation of duties: you submitted this request and cannot approve it.";
        for (Map<String, Object> h : r.history()) if ((who.username().equals(Data.str(h, "by")) || who.username().equals(Data.str(h, "onBehalfOf"))) && "APPROVED".equals(Data.str(h, "decision"))) return "Segregation of duties: you already approved an earlier level of this request.";
        return null;
    }

    /** After an approval of {@code lvl} with parallel levels on: stay at the lowest open level of the group, or move past the group (mode ANY, or all levels approved). */
    @SuppressWarnings("unchecked")
    private static int nextLevel(ApprovalApi.Request r, Doc d, int lvl) {
        String g = null, mode = "ALL";
        List<Map<String, Object>> steps = (List<Map<String, Object>>) d.data().get("steps");
        for (Map<String, Object> s : steps) if (Data.lng(s, "level") == lvl) { g = Data.str(s, "group"); if (Data.str(s, "mode") != null) mode = Data.str(s, "mode"); }
        if (g == null) return lvl + 1;
        int max = lvl, lowestOpen = Integer.MAX_VALUE;
        for (Map<String, Object> s : steps) {
            if (!g.equals(Data.str(s, "group"))) continue;
            int lv = (int) Data.lng(s, "level");
            max = Math.max(max, lv);
            boolean done = lv == lvl || r.history().stream().anyMatch(h -> "APPROVED".equals(Data.str(h, "decision")) && Data.lng(h, "level") == lv);
            if (!done) lowestOpen = Math.min(lowestOpen, lv);
        }
        return mode.equals("ANY") || lowestOpen == Integer.MAX_VALUE ? max + 1 : lowestOpen;
    }

    @Transactional(readOnly = true)
    public List<Doc> inbox(Principal who) {
        List<Doc> out = new ArrayList<>();
        for (Doc d : workflow.requests("PENDING")) if (check(WorkflowService.view(d), d, who).reason() == null) out.add(d);
        return out;
    }

    @Transactional
    public Doc decide(String number, boolean approve, String comment, Principal who) {
        Doc d = workflow.store().findForUpdate(WorkflowService.REQUEST, number).orElseThrow(() -> new PlatformException.NotFound("Approval request " + number + " not found."));
        ApprovalApi.Request r = WorkflowService.view(d);
        Check chk = check(r, d, who);
        String why = chk.reason();
        if (why != null) {
            if (!"PENDING".equals(r.status())) throw new PlatformException.Conflict(why);
            throw new PlatformException.Forbidden(why);
        }
        if (!approve && (comment == null || comment.isBlank())) throw new PlatformException.Invalid("A comment is required to reject.");
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        List<Map<String, Object>> hist = new ArrayList<>(r.history());
        boolean par = workflow.flag(WorkflowConfigKeys.PARALLEL);
        int lvl = chk.level() == null ? r.currentLevel() : chk.level();
        Map<String, Object> entry = Data.mapOf("level", (long) lvl, "by", who.username(), "decision", approve ? "APPROVED" : "REJECTED",
                "comment", comment == null ? "" : comment.trim(), "at", Instant.now(clock).truncatedTo(ChronoUnit.SECONDS).toString());
        if (chk.actingFor() != null) entry.put("onBehalfOf", chk.actingFor());
        hist.add(entry);
        data.put("history", hist);
        String status = "PENDING";
        boolean finished = false;
        if (!approve) { status = "REJECTED"; finished = true; }
        else {
            int next = lvl + 1;
            if (par) next = nextLevel(r, d, lvl);
            final int nx = next;
            if (r.steps().stream().noneMatch(s -> s.level() >= nx)) { status = "APPROVED"; finished = true; }
            else if (nx != r.currentLevel()) { data.put("currentLevel", (long) nx); data.remove("escalatedAt"); data.remove("remindedAt"); }
        }
        Doc n = new Doc(d.id(), d.kind(), d.number(), d.companyCode(), status, null, null, d.currency(), d.amount(), data, d.createdBy(), d.createdAt(), who.username(),
                Instant.now(clock).truncatedTo(ChronoUnit.MICROS), d.version());
        if (!workflow.store().update(n)) throw new PlatformException.Conflict("The request was decided by someone else; reload.");
        audit.record(AuditEvent.of(who.username(), "workflow", approve ? "APPROVED" : "REJECTED", "approval_request", number).withDetail(r.title() + " level " + r.currentLevel() + (chk.actingFor() == null ? "" : " as substitute of " + chk.actingFor())));
        Doc saved = workflow.store().find(WorkflowService.REQUEST, number).orElseThrow();
        if (finished) {
            ApprovalApi.Request done = WorkflowService.view(saved);
            for (ApprovalListener l : listeners) if (l.handles(done.docType())) l.decided(done, approve, comment, who);
        }
        return saved;
    }
}
