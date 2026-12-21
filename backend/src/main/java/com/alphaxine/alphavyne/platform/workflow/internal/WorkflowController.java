package com.alphaxine.alphavyne.platform.workflow.internal;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/workflow")
public class WorkflowController {
    public record Decision(String comment) {}

    private final WorkflowService workflow;
    private final ApprovalDecisionService decisions;
    private final DelegationService delegations;
    private final EscalationService escalation;

    public WorkflowController(WorkflowService workflow, ApprovalDecisionService decisions, DelegationService delegations, EscalationService escalation) {
        this.workflow = workflow;
        this.decisions = decisions;
        this.delegations = delegations;
        this.escalation = escalation;
    }

    @GetMapping("/delegations")
    @RequirePermission(WorkflowPermissions.DELEGATION_UPDATE)
    public List<Doc> delegations() { return delegations.list(CurrentUser.require()); }

    @PostMapping("/delegations")
    @RequirePermission(WorkflowPermissions.DELEGATION_UPDATE)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc createDelegation(@RequestBody DelegationService.In body) { return delegations.create(body, CurrentUser.require()); }

    @PostMapping("/delegations/{number}/revoke")
    @RequirePermission(WorkflowPermissions.DELEGATION_UPDATE)
    public Doc revokeDelegation(@PathVariable("number") String number) { return delegations.revoke(number, CurrentUser.require()); }

    @PostMapping("/escalation/run")
    @RequirePermission(WorkflowPermissions.ESCALATION_RUN)
    public EscalationService.Result runEscalation() { return escalation.sweep(CurrentUser.username()); }

    @GetMapping("/chains")
    @RequirePermission(WorkflowPermissions.CHAIN_READ)
    public List<Doc> chains() { return workflow.chains(); }

    @PostMapping("/chains")
    @RequirePermission(WorkflowPermissions.CHAIN_UPDATE)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc createChain(@RequestBody WorkflowService.ChainIn body) { return workflow.createChain(body, CurrentUser.username()); }

    @PutMapping("/chains/{number}")
    @RequirePermission(WorkflowPermissions.CHAIN_UPDATE)
    public Doc updateChain(@PathVariable("number") String number, @RequestBody WorkflowService.ChainIn body) { return workflow.updateChain(number, body, CurrentUser.username()); }

    @GetMapping("/requests")
    @RequirePermission(WorkflowPermissions.REQUEST_READ)
    public List<Doc> requests(@RequestParam(name = "status", required = false) String status) { return workflow.requests(status); }

    /** Pending requests this person may decide right now (holds the step permission, is not the maker, in company scope). */
    @GetMapping("/inbox")
    @RequirePermission(WorkflowPermissions.INBOX_READ)
    public List<Doc> inbox() { return decisions.inbox(CurrentUser.require()); }

    @PostMapping("/requests/{number}/approve")
    @RequirePermission(WorkflowPermissions.INBOX_READ)
    public Doc approve(@PathVariable("number") String number, @RequestBody Decision body) {
        return decisions.decide(number, true, body == null ? null : body.comment(), CurrentUser.require());
    }

    @PostMapping("/requests/{number}/reject")
    @RequirePermission(WorkflowPermissions.INBOX_READ)
    public Doc reject(@PathVariable("number") String number, @RequestBody Decision body) {
        return decisions.decide(number, false, body == null ? null : body.comment(), CurrentUser.require());
    }
}
