package com.alphaxine.alphavyne.platform.workflow.internal;

import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(5)
public class WorkflowBootstrap implements ApplicationRunner {
    private final NumberingApi numbering;

    public WorkflowBootstrap(NumberingApi numbering) { this.numbering = numbering; }

    @Override
    public void run(ApplicationArguments args) {
        numbering.ensureRange(WorkflowService.CHAIN_RANGE, "*", 0, "CH-", 6, "Approval chains");
        numbering.ensureRange(WorkflowService.REQUEST_RANGE, "*", 0, "AR-", 8, "Approval requests");
        numbering.ensureRange(WorkflowService.DELEGATION_RANGE, "*", 0, "DG-", 6, "Approval delegations");
    }
}
