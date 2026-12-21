package com.alphaxine.alphavyne.co.internal.config;

import com.alphaxine.alphavyne.co.api.CoW2;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave 2 switches of Controlling. All off or empty by default. */
@Component
public class CoW2Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(CoW2.CFG_SETTLEMENT_RULES, ValueType.BOOLEAN, "Controlling (CO-026): an internal order settles by its settlement rules (CO_SETTLEMENT_RULE: cost centres or other internal orders by share in basis points, rest to the last receiver) and may be settled in part. Off (default): the single receiver of the order.", false),
                new ConfigKeySpec(CoW2.CFG_STANDARD_HIERARCHY, ValueType.STRING, "Controlling (CO-011): number of the cost-centre hierarchy (COHIER) that is the standard hierarchy of the company; the group roll-up lists the cost centres with plan or actual that are not in it. NOT set by the product: blank = none chosen.", ""),
                new ConfigKeySpec(CoW2.CFG_PLAN_ALLOCATION, ValueType.BOOLEAN, "Controlling (CO-057): a planned allocation (an allocation cycle run on the lines of an approved plan) may be saved as a draft plan. Off (default): it is shown as a proposal only.", false));
    }
}
