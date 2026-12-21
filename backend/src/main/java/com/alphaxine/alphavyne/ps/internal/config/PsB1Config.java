package com.alphaxine.alphavyne.ps.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.ps.api.PsB1;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave B1 configuration of the Project System. Every key defaults to the behaviour before the wave. */
@Component
public class PsB1Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(PsB1.CFG_PROGRESS_METHODS, ValueType.BOOLEAN, "Projects (PS-017): WBS elements may carry a progress measurement method (0-100, 0-50-100, milestones, effort) and a weight; progress can be measured and recorded from them. Off (default): every element is measured by its latest progress report", false),
                new ConfigKeySpec(PsB1.CFG_DATES_STRICT, ValueType.BOOLEAN, "Projects (PS-005): an actual start or finish date of a WBS element may not lie in the future. Off (default): any date is accepted", false),
                new ConfigKeySpec(PsB1.CFG_ALLOC, ValueType.BOOLEAN, "Projects (PS-025, CO-019): allocate hours of a service cost centre at its activity price to projects (debit the project, credit the cost centre). Off (default): the allocation document cannot be executed", false),
                new ConfigKeySpec(PsB1.CFG_ALLOC_OVERHEAD, ValueType.BOOLEAN, "Projects (CO-049): allocate overhead by surcharge rate onto projects. Needs ps.alloc.enabled. Off (default): overhead allocations are refused", false),
                new ConfigKeySpec(PsB1.CFG_BILLPLAN_APPROVAL, ValueType.BOOLEAN, "Projects (PS-041): activating a billing plan goes through the approval chain configured for project billing plans (with no chain configured it runs at once). Off (default): direct activation", false),
                new ConfigKeySpec(PsB1.CFG_JOBS_LABOUR, ValueType.BOOLEAN, "Projects (PS-057): the scheduled job ps-period-close books approved timesheet hours of the previous month as labour cost of the projects (also needs ps.labour_cost.enabled and the job listed in alphavyne.jobs.names). Off (default): the job does nothing", false),
                new ConfigKeySpec(PsB1.CFG_FORECAST_MAX_AGE, ValueType.NUMBER, "Projects (PS-036): the closing cockpit calls a project forecast out of date when the active forecast is older than this many days at the period end (0 = do not check)", 0L),
                new ConfigKeySpec(PsB1.CFG_CLOSING_REQUIRE, ValueType.BOOLEAN, "Projects (PS-036): the closing cockpit reports the period as NOT READY while a step before the results analysis is open. Informational only: it never blocks a posting. Off (default): steps are listed without a verdict", false));
    }
}
