package com.alphaxine.alphavyne.ps.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import java.util.List;
import org.springframework.stereotype.Component;

/** Configuration of wave A2 project billing (A-1301). Every switch defaults to OFF. Revenue recognition switches are in Finance (fi.revenue.*). */
@Component
public class PsRevenueConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(PsRevenue.CFG_BILLING_RUN, ValueType.BOOLEAN, "Billing runs (A-1301), per company code or for all: allow billing runs that create draft service invoices from active billing plans (time and material from approved timesheets at the rate card, milestones, periodic lines). Needs sd.service_billing.enabled to create the drafts. Off by default.", false),
                new ConfigKeySpec(PsRevenue.CFG_BILLABLE_FROM_RULES, ValueType.BOOLEAN, "Billing runs: an approved hour whose timesheet line carries no billable flag counts as billable when a utilisation rule (UTIL_CATEGORY) classes its activity as BILLABLE. Off (default): an hour with no flag is never billed.", false),
                new ConfigKeySpec(PsRevenue.CFG_FALLBACK_GRADE_RATE, ValueType.BOOLEAN, "Billing runs: when no billing rate card row applies, use the bill rate of the grade in the cost rates (COST_RATE) if it has one in the plan currency. Off (default): no rate card row, no invoice line.", false));
    }
}
