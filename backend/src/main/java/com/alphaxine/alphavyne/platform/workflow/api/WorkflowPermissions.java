package com.alphaxine.alphavyne.platform.workflow.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class WorkflowPermissions implements PermissionProvider {
    public static final String CHAIN_READ = "workflow.chain.read";
    public static final String CHAIN_UPDATE = "workflow.chain.update";
    public static final String INBOX_READ = "workflow.inbox.read";
    public static final String REQUEST_READ = "workflow.request.read";
    public static final String LEVEL1 = "workflow.approval.level1";
    public static final String LEVEL2 = "workflow.approval.level2";
    public static final String LEVEL3 = "workflow.approval.level3";
    public static final String DELEGATION_UPDATE = "workflow.delegation.update";
    public static final String DELEGATION_ADMIN = "workflow.delegation.admin";
    public static final String ESCALATED = "workflow.approval.escalated";
    public static final String ESCALATION_RUN = "workflow.escalation.run";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(
                new PermissionDef(CHAIN_READ, "View approval chains"),
                new PermissionDef(CHAIN_UPDATE, "Create, change and switch off approval chains"),
                new PermissionDef(INBOX_READ, "Open the approval inbox"),
                new PermissionDef(REQUEST_READ, "View all approval requests"),
                new PermissionDef(LEVEL1, "Approve at level 1 (when a chain names this permission)"),
                new PermissionDef(LEVEL2, "Approve at level 2"),
                new PermissionDef(LEVEL3, "Approve at level 3"),
                new PermissionDef(DELEGATION_UPDATE, "Name a substitute for my approvals and see my delegations"),
                new PermissionDef(DELEGATION_ADMIN, "See and manage everybody's approval delegations"),
                new PermissionDef(ESCALATED, "Decide approval requests that have been escalated (they waited too long for their approver)"),
                new PermissionDef(ESCALATION_RUN, "Run the reminder and escalation sweep of waiting approval requests now"));
    }
}
