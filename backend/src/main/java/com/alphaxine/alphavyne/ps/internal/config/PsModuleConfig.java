package com.alphaxine.alphavyne.ps.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import com.alphaxine.alphavyne.ps.api.PsPermissions;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

@Configuration
public class PsModuleConfig {
    @Bean
    public ModuleDescriptor psModuleTile() {
        return new ModuleDescriptor("ps", "Project System (PS)", "Projects with a work-breakdown structure, budgets, cost bookings and budget against actual", "/ps", PsPermissions.MODULE_ACCESS, 110);
    }

    @Component
    public static class Keys implements ConfigKeyProvider {
        public static final String BLOCK_OVERRUN = "ps.budget.block_overrun", EAC_METHOD = "ps.evm.eac_method", REQUIRE_WBS_COMPLETE = "ps.billing.require_wbs_complete", RETENTION_AFTER_COMPLETION = "ps.billing.retention_after_completion", AMBER_BP = "ps.portfolio.amber_below_bp", RED_BP = "ps.portfolio.red_below_bp", HOURS_PER_DAY = "ps.network.hours_per_day", RISK_ITERATIONS = "ps.risk.iterations", RISK_MAX = "ps.risk.max_iterations", RISK_SEED = "ps.risk.seed", WIP_UNBILLED_KEY = "ps.wip.unbilled_account_key", WIP_REVENUE_KEY = "ps.wip.revenue_account_key", LABOUR_COST_ENABLED = "ps.labour_cost.enabled", RETENTION_RECEIVABLE = "ps.billing.retention_receivable";
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(BLOCK_OVERRUN, ValueType.BOOLEAN, "Projects: hold cost bookings that take a WBS element beyond its budget as BLOCKED until a user with ps.pscost.override allows or rejects them", true),
                    new ConfigKeySpec(EAC_METHOD, ValueType.STRING, "Earned value: estimate at completion by CPI (BAC / CPI, assumes today's cost efficiency continues) or BUDGET (actual + remaining budget, assumes the rest goes to plan)", "CPI"),
                    new ConfigKeySpec(REQUIRE_WBS_COMPLETE, ValueType.BOOLEAN, "Billing plan: a milestone linked to a WBS element can be marked achieved only when the latest progress report shows that element 100 % complete", true),
                    new ConfigKeySpec(RETENTION_AFTER_COMPLETION, ValueType.BOOLEAN, "Billing plan: retention is released only after every stage milestone is invoiced", true),
                    new ConfigKeySpec(RETENTION_RECEIVABLE, ValueType.BOOLEAN, "Billing plan (A-32): hold the retention as a separate receivable (determination key RETENTION_RECEIVABLE) booked with the stage invoice, so revenue is recognised for the whole work done and retention is never netted against it; the release invoice moves it to the customer receivable and carries the tax then. Off (default): the stage invoice is for the net after retention and the release is a new invoice, as before. The CA maps the account (approval A-32).", false),
                    new ConfigKeySpec(AMBER_BP, ValueType.NUMBER, "Portfolio: a project is AMBER when its CPI or SPI is below this, in basis points (10000 = 1.00)", 9500L),
                    new ConfigKeySpec(RED_BP, ValueType.NUMBER, "Portfolio: a project is RED when its CPI or SPI is below this, in basis points", 9000L),
                    new ConfigKeySpec(HOURS_PER_DAY, ValueType.NUMBER, "Schedule exchange: working hours in a working day, used to convert MS Project and Primavera durations and lags to days", 8L),
                    new ConfigKeySpec(RISK_ITERATIONS, ValueType.NUMBER, "Schedule risk: default number of simulation runs", 1000L),
                    new ConfigKeySpec(RISK_MAX, ValueType.NUMBER, "Schedule risk: the most runs a request may ask for", 10000L),
                    new ConfigKeySpec(RISK_SEED, ValueType.NUMBER, "Schedule risk: default seed of the random generator (the same seed gives the same result)", 20261126L),
                    new ConfigKeySpec(LABOUR_COST_ENABLED, ValueType.BOOLEAN, "Projects: allow booking approved timesheet hours as LABOUR project cost (hours times the cost rate of the employee grade) in Controlling; the general ledger is never posted by it", false),
                    new ConfigKeySpec(com.alphaxine.alphavyne.ps.api.PsA1.CFG_HOURS_PER_DAY, ValueType.NUMBER, "Utilisation report: standard hours per working day (Monday to Friday, no holidays) used for each consultant's capacity; 0 = not set, capacity and utilisation are then not computed", 0L),
                    new ConfigKeySpec(WIP_UNBILLED_KEY, ValueType.STRING, "Unbilled revenue report: the account KEY printed on the debit line of the journal template (not an account number; the CA maps it)", "UNBILLED_REVENUE"),
                    new ConfigKeySpec(WIP_REVENUE_KEY, ValueType.STRING, "Unbilled revenue report: the account KEY printed on the credit line of the journal template (project revenue, offsetting WIP)", "PROJECT_REVENUE"));
        }
    }
}
