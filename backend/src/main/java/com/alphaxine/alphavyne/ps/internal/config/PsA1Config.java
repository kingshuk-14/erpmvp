package com.alphaxine.alphavyne.ps.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Wave A1 configuration of the Project System. Every key that changes how cost is booked, who sees a project or whether a project may be closed defaults to OFF (or to the current behaviour),
 * so an installation that sets nothing books, blocks and reports exactly as before.
 */
@Component
public class PsA1Config implements ConfigKeyProvider {
    public static final String STATUS_CONTROL = "ps.wbs.status_control", ENFORCE_INDICATORS = "ps.wbs.enforce_indicators", RELEASE_WITH_PROJECT = "ps.wbs.release_with_project",
            ACCESS_BY_PROJECT = "ps.access.by_project", AVC_ENABLED = "ps.avc.enabled", COMMITMENTS_ENABLED = "ps.commitments.enabled", COST_ELEMENT_STRICT = "ps.cost_element.strict",
            PLAN_FOR_EVM = "ps.plan.evm_planned_value", CLOSE_ENFORCE = "ps.close.enforce_checks", MARGIN_VALUE_UNRATED = "ps.margin.value_unrated_hours", MARGIN_FALLBACK_RATE = "ps.margin.fallback_rate_per_hour",
            LINE_ITEM_LIMIT = "ps.report.line_item_limit";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(STATUS_CONTROL, ValueType.BOOLEAN, "Projects (PS-004): WBS elements carry a status (CRTD, REL, TECO, CLSD, LKD). Cost can be booked only on an element that is released (REL) and whose parents are not technically complete, closed or locked. Off (default): element status is not checked and cost booking behaves as before", false),
                new ConfigKeySpec(ENFORCE_INDICATORS, ValueType.BOOLEAN, "Projects (PS-003): cost can be booked only on elements marked as account assignment elements (blank = every leaf) and a billing milestone may be linked only to an element marked as billing element. Off (default): the indicators are information only", false),
                new ConfigKeySpec(RELEASE_WITH_PROJECT, ValueType.BOOLEAN, "Projects (PS-004): releasing the project also releases all its WBS elements (only with ps.wbs.status_control on). Off: elements are released one by one or per branch", true),
                new ConfigKeySpec(ACCESS_BY_PROJECT, ValueType.BOOLEAN, "Projects (PS-053): a person sees a project and its documents only when they manage it, created it, or are an active team member (project team documents); people with ps.project.access_all see all. Off (default): every holder of the read permission sees every project of the company codes in scope", false),
                new ConfigKeySpec(AVC_ENABLED, ValueType.BOOLEAN, "Projects (PS-014): availability control with the thresholds of the project's availability control profile (warning, error, commitments). Off (default): the binary rule of ps.budget.block_overrun applies", false),
                new ConfigKeySpec(COMMITMENTS_ENABLED, ValueType.BOOLEAN, "Projects (PS-015): show open purchase order commitments next to budget and actual on projects and in reports, and subtract them in 'available'. Off (default): commitments are not shown", false),
                new ConfigKeySpec(COST_ELEMENT_STRICT, ValueType.BOOLEAN, "Projects (PS-019): a cost booking must use a cost element that exists and is active in the Project cost elements configuration. Off (default): the cost element is free text", false),
                new ConfigKeySpec(PLAN_FOR_EVM, ValueType.BOOLEAN, "Projects (PS-012): earned value uses the time-phased active cost plan as planned value where an element has plan lines; off (default): planned value is linear in time", false),
                new ConfigKeySpec(CLOSE_ENFORCE, ValueType.BOOLEAN, "Projects (PS-035): closing a project runs the close checks (open commitments, unbilled milestones, blocked bookings, open change orders...) and refuses while a blocking item is open, unless a person with ps.project.close_override gives a reason. Off (default): close is a plain status change", false),
                new ConfigKeySpec(MARGIN_VALUE_UNRATED, ValueType.BOOLEAN, "Projects (PS-045): value approved hours that have no cost rate at the fallback rate below and mark the margin as estimated. Off (default): such hours are reported, never valued", false),
                new ConfigKeySpec(MARGIN_FALLBACK_RATE, ValueType.NUMBER, "Projects (PS-045): fallback cost per hour in minor units for hours without a cost rate (used only with ps.margin.value_unrated_hours; 0 = none). The product ships no rate", 0L),
                new ConfigKeySpec(LINE_ITEM_LIMIT, ValueType.NUMBER, "Projects (PS-042): the most line items one report request returns", 5000L));
    }
}
