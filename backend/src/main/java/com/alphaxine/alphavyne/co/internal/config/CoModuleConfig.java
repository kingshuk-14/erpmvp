package com.alphaxine.alphavyne.co.internal.config;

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
                    new ConfigKeySpec(MARGIN_BASIS, ValueType.STRING, "Contribution margin basis: HOURS = approved timesheet hours at the cost rate of the employee grade are a cost of the project (and an employee without a grade blocks timesheet approval); GOODS = the previous formula (revenue less cost of goods less posted project cost), nothing added", "HOURS"));
        }
    }
}
