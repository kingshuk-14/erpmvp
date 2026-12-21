package com.alphaxine.alphavyne.platform.workflow.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class WorkflowConfigKeys implements ConfigKeyProvider {
    public static final String DELEGATION = "workflow.delegation.enabled", BY_RELATION = "workflow.approver_by_relation.enabled", ESCALATION = "workflow.escalation.enabled",
            REMIND_HOURS = "workflow.escalation.reminder_after_hours", ESCALATE_HOURS = "workflow.escalation.escalate_after_hours", PARALLEL = "workflow.parallel_levels.enabled";

    @Override public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(DELEGATION, ValueType.BOOLEAN, "Approval delegation: a person can name a substitute for a period; the substitute may decide what the person could decide (never their own requests, never two levels of one request). Off = delegations are stored but ignored", false),
                new ConfigKeySpec(BY_RELATION, ValueType.BOOLEAN, "Approval chain steps may name a relation (for example hcm.employee_manager): that person, and only that person or their substitute, decides the step. Off = relations on steps are ignored and the permission alone decides", false),
                new ConfigKeySpec(ESCALATION, ValueType.BOOLEAN, "Reminders and escalation of approval requests that wait too long (job workflow-escalation, opt in through alphavyne.jobs.names). Off = nothing is sent or changed", false),
                new ConfigKeySpec(REMIND_HOURS, ValueType.NUMBER, "Hours a request waits for its current step before a reminder event is published (0 = no reminders)", 24L),
                new ConfigKeySpec(ESCALATE_HOURS, ValueType.NUMBER, "Hours a request waits for its current step before it is escalated: holders of workflow.approval.escalated may then decide it too (0 = never escalate)", 72L),
                new ConfigKeySpec(PARALLEL, ValueType.BOOLEAN, "Parallel approval levels (PLATFORM-048): consecutive steps of a chain that carry the same group are open at the same time. Mode ANY = the first approval completes the group, ALL = every level of the group must approve (always by different people). Off = steps stay strictly one after another and group settings are ignored. Policy: A-1809", false));
    }
}
