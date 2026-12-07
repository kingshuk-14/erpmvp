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

    @Override
    public List<PermissionDef> permissions() {
        return List.of(
                new PermissionDef(CHAIN_READ, "View approval chains"),
                new PermissionDef(CHAIN_UPDATE, "Create, change and switch off approval chains"),
                new PermissionDef(INBOX_READ, "Open the approval inbox"),
                new PermissionDef(REQUEST_READ, "View all approval requests"),
                new PermissionDef(LEVEL1, "Approve at level 1 (when a chain names this permission)"),
                new PermissionDef(LEVEL2, "Approve at level 2"),
                new PermissionDef(LEVEL3, "Approve at level 3"));
    }
}
