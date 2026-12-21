package com.alphaxine.alphavyne.ps.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.ps.api.PsW1;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave 1 switches of the Project System; all default to the behaviour before the wave. */
@Component
public class PsW1Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(PsW1.CFG_BUDGET_YEARS, ValueType.BOOLEAN, "Projects (PS-013): the budget of a leaf element may be split by fiscal year (PS_BUDGET_YEAR); the years of an element may not add up to more than its budget. Off (default): the records are not checked and the report refuses.", false),
                new ConfigKeySpec(PsW1.CFG_FY_START_MONTH, ValueType.NUMBER, "Projects (PS-013): the month (1 to 12) in which the fiscal year starts, for the split of cost by fiscal year. NOT set by the product: 0 = not set, the report refuses until it is set.", 0L));
    }
}
