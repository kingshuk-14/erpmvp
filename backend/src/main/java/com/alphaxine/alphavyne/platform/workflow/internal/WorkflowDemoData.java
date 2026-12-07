package com.alphaxine.alphavyne.platform.workflow.internal;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** DEMO data only: one level-1 approval chain for each document type that has an approval step, any company and amount. Examples, not advice; change them in the Admin Console. */
@Component
@Order(30)
public class WorkflowDemoData implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(WorkflowDemoData.class);
    private final WorkflowService workflow;
    private final boolean demo;

    public WorkflowDemoData(WorkflowService workflow, @Value("${alphavyne.demo-data:false}") boolean demo) {
        this.workflow = workflow;
        this.demo = demo;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!demo || !workflow.chains().isEmpty()) return;
        for (String type : new String[] {"mm.PO", "mm.IV", "src.RFQ", "src.CONTRACT", "fi.PAYRUN"}) {
            workflow.createChain(new WorkflowService.ChainIn(type, "*", "*", 0L, null, List.of(new WorkflowService.StepIn(1, "workflow.approval.level1", "Approver (demo)")),
                    "DEMO chain: any company, any amount, one approver", true), "system.demo");
        }
        log.info("Loaded demo approval chains");
    }
}
