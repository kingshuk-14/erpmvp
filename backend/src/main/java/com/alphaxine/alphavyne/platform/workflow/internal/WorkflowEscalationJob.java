package com.alphaxine.alphavyne.platform.workflow.internal;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Hourly reminder and escalation sweep (PLATFORM-049). Opt in through alphavyne.jobs.names, and workflow.escalation.enabled must be on. */
@Component
public class WorkflowEscalationJob implements ScheduledJob {
    private final EscalationService escalation;
    public WorkflowEscalationJob(EscalationService escalation) { this.escalation = escalation; }
    @Override public String name() { return "workflow-escalation"; }
    @Override public Duration interval() { return Duration.ofHours(1); }
    @Override public void run() { escalation.sweep("system"); }
}
