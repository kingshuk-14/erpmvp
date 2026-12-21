package com.alphaxine.alphavyne.co.internal.config;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoPermissions;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;

@Configuration
public class CoModuleConfig {
    @Bean
    public ModuleDescriptor coModuleTile() {
        return new ModuleDescriptor("co", "Controlling (CO)", "Cost-centre and profit-centre actuals, allocation cycles, standard cost estimates and production variance analysis", "/co", CoPermissions.MODULE_ACCESS, 70);
    }

    @Component
    public static class Keys implements ConfigKeyProvider {
        public static final String BLOCK_ORDER_OVERRUN = "co.order.block_overrun", VARIANCE_AMBER_BP = "co.variance.amber_bp", VARIANCE_RED_BP = "co.variance.red_bp", MARGIN_BASIS = com.alphaxine.alphavyne.co.api.CostRateApi.MARGIN_BASIS;
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(BLOCK_ORDER_OVERRUN, ValueType.BOOLEAN, "Internal orders: refuse a cost posting that takes the order beyond its budget", true),
                    new ConfigKeySpec(VARIANCE_AMBER_BP, ValueType.NUMBER, "Cost-centre variance dashboard: a cost centre is AMBER when actual exceeds budget by more than this, in basis points of the budget", 500L),
                    new ConfigKeySpec(VARIANCE_RED_BP, ValueType.NUMBER, "Cost-centre variance dashboard: a cost centre is RED when actual exceeds budget by more than this, in basis points of the budget", 1000L),
                    new ConfigKeySpec(CoA1.CFG_COST_ELEMENT, ValueType.BOOLEAN, "Direct cost postings need an active, valid primary cost element from the cost element master (off = any text, as before)", false),
                    new ConfigKeySpec(CoA1.CFG_PERIOD_LOCK, ValueType.BOOLEAN, "Refuse Controlling postings into a period that has an active period lock (off = no period is ever refused)", false),
                    new ConfigKeySpec(CoA1.CFG_CC_MASTER, ValueType.BOOLEAN, "Direct cost postings need the cost centre master record to be valid on the posting date and not locked for actual postings (off = as before)", false),
                    new ConfigKeySpec(CoA1.CFG_PC_DERIVE, ValueType.BOOLEAN, "Derive the profit centre of a posting from the assignment rules (order, then cost centre, then the cost-centre assignment, then the dummy) and require it to exist in the profit centre master (off = the cost-centre assignment only, as before)", false),
                    new ConfigKeySpec(CoA1.CFG_PC_DUMMY, ValueType.STRING, "Profit centre used when none can be derived (blank = refuse such a posting when derivation is on)", ""),
                    new ConfigKeySpec(CoA1.CFG_ORDER_TYPES, ValueType.BOOLEAN, "Internal orders must name an active order type of the order type master whose base behaviour matches the order (off = the three built-in types only, as before)", false),
                    new ConfigKeySpec(CoA1.CFG_REPOST_STAT, ValueType.BOOLEAN, "Allow statistical cost repostings (recorded only, nothing moves)", false),
                    new ConfigKeySpec(CoA1.CFG_PLAN_MULTI, ValueType.BOOLEAN, "Plans: several approved versions of one year and kind side by side (each needs its own version label); off = approving a plan supersedes the earlier approved one, as before", false),
                    new ConfigKeySpec(CoA1.CFG_RECON_TOLERANCE, ValueType.NUMBER, "FI-CO reconciliation: the difference, in minor units, up to which an account counts as matched", 0L),
                    new ConfigKeySpec(MARGIN_BASIS, ValueType.STRING, "Contribution margin basis: HOURS = approved timesheet hours at the cost rate of the employee grade are a cost of the project (and an employee without a grade blocks timesheet approval); GOODS = the previous formula (revenue less cost of goods less posted project cost), nothing added", "HOURS"));
        }
    }
}
