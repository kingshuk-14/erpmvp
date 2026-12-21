package com.alphaxine.alphavyne.platform.workflow.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.iam.api.PrincipalLookup;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Approval delegation (PLATFORM-024, 050): a person names a substitute for a period (optionally for one document type). While the delegation is active and
 * {@code workflow.delegation.enabled} is on, the substitute may decide what the delegator could decide, subject to the same rules (see ApprovalDecisionService).
 * Delegations are switched off (revoked), never deleted, and every change is audited.
 */
@Service
public class DelegationService implements com.alphaxine.alphavyne.platform.workflow.api.DelegationLookup {
    private final WorkflowService workflow;
    private final NumberingApi numbering;
    private final AuditLog audit;
    private final Clock clock;
    private final PrincipalLookup people;

    public DelegationService(WorkflowService workflow, NumberingApi numbering, AuditLog audit, Clock clock, PrincipalLookup people) {
        this.workflow = workflow; this.numbering = numbering; this.audit = audit; this.clock = clock; this.people = people;
    }

    public record In(String delegator, String delegate, String fromDate, String toDate, String docType, String reason) {}

    private LocalDate today() { return LocalDate.now(clock.withZone(ZoneOffset.UTC)); }

    @Transactional
    public Doc create(In in, Principal by) {
        boolean admin = by.has(WorkflowPermissions.DELEGATION_ADMIN);
        String delegator = in.delegator() == null || in.delegator().isBlank() ? by.username() : in.delegator().trim().toLowerCase(java.util.Locale.ROOT);
        if (!delegator.equals(by.username()) && !admin) throw new PlatformException.Forbidden("You may only delegate your own approvals.");
        List<String> errors = new ArrayList<>();
        String delegate = in.delegate() == null ? "" : in.delegate().trim().toLowerCase(java.util.Locale.ROOT);
        if (delegate.isEmpty()) errors.add("The substitute is required.");
        else if (delegate.equals(delegator)) errors.add("A person cannot be their own substitute.");
        else if (people.activePrincipal(delegate).isEmpty()) errors.add("The substitute " + delegate + " is not an active login.");
        LocalDate from = null, to = null;
        try { from = LocalDate.parse(in.fromDate()); } catch (RuntimeException e) { errors.add("From date must be a date (yyyy-mm-dd)."); }
        try { to = LocalDate.parse(in.toDate()); } catch (RuntimeException e) { errors.add("To date must be a date (yyyy-mm-dd)."); }
        if (from != null && to != null && to.isBefore(from)) errors.add("To date must not be before the from date.");
        String docType = in.docType() == null || in.docType().isBlank() ? "*" : in.docType().trim();
        if (!"*".equals(docType) && !docType.matches("[a-z][a-z0-9_]*\\.[A-Z][A-Z0-9_]*")) errors.add("Document type must look like hcm.LEAVE, or be empty for all.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("delegator", delegator); data.put("delegate", delegate); data.put("fromDate", from.toString()); data.put("toDate", to.toString()); data.put("docType", docType);
        data.put("reason", in.reason() == null ? "" : in.reason().trim());
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        String number = numbering.next(WorkflowService.DELEGATION_RANGE, "*", 0);
        Doc d = workflow.store().insert(new Doc(0, WorkflowService.DELEGATION, number, null, "ACTIVE", null, null, null, 0, data, by.username(), at, by.username(), at, 0));
        audit.record(AuditEvent.of(by.username(), "workflow", "DELEGATION_CREATED", "approval_delegation", number).withAfter(data));
        return d;
    }

    @Transactional
    public Doc revoke(String number, Principal by) {
        Doc cur = workflow.store().findForUpdate(WorkflowService.DELEGATION, number).orElseThrow(() -> new PlatformException.NotFound("Delegation " + number + " not found."));
        String delegator = Data.str(cur.data(), "delegator");
        if (!delegator.equals(by.username()) && !by.has(WorkflowPermissions.DELEGATION_ADMIN)) throw new PlatformException.Forbidden("You may only revoke your own delegations.");
        if (!"ACTIVE".equals(cur.status())) return cur;
        Doc n = new Doc(cur.id(), cur.kind(), number, null, "INACTIVE", null, null, null, 0, cur.data(), cur.createdBy(), cur.createdAt(), by.username(), Instant.now(clock).truncatedTo(ChronoUnit.MICROS), cur.version());
        if (!workflow.store().update(n)) throw new PlatformException.Conflict("Changed by someone else; reload and retry.");
        audit.record(AuditEvent.of(by.username(), "workflow", "DELEGATION_REVOKED", "approval_delegation", number));
        return workflow.store().find(WorkflowService.DELEGATION, number).orElseThrow();
    }

    /** The caller's delegations (as delegator or substitute); everybody's for DELEGATION_ADMIN. */
    @Transactional(readOnly = true)
    public List<Doc> list(Principal who) {
        boolean all = who.has(WorkflowPermissions.DELEGATION_ADMIN);
        List<Doc> out = new ArrayList<>();
        for (Doc d : workflow.store().list(RecordStore.Query.of(WorkflowService.DELEGATION).limit(1000)))
            if (all || who.username().equals(Data.str(d.data(), "delegator")) || who.username().equals(Data.str(d.data(), "delegate"))) out.add(d);
        return out;
    }

    /** Logins that have named {@code substitute} for the document type today. Empty when the feature is off. */
    @Transactional(readOnly = true)
    @Override
    public List<String> delegatorsOf(String substitute, String docType) {
        if (!workflow.flag(WorkflowConfigKeys.DELEGATION)) return List.of();
        LocalDate t = today();
        List<String> out = new ArrayList<>();
        for (Doc d : workflow.store().list(RecordStore.Query.of(WorkflowService.DELEGATION).status("ACTIVE").limit(1000))) {
            if (!substitute.equals(Data.str(d.data(), "delegate"))) continue;
            String dt = Data.str(d.data(), "docType");
            if (!"*".equals(dt) && !dt.equals(docType)) continue;
            if (LocalDate.parse(Data.str(d.data(), "fromDate")).isAfter(t) || LocalDate.parse(Data.str(d.data(), "toDate")).isBefore(t)) continue;
            out.add(Data.str(d.data(), "delegator"));
        }
        return out;
    }

    public java.util.Optional<Principal> principal(String username) { return people.activePrincipal(username); }
}
