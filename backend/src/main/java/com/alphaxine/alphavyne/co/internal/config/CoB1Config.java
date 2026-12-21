package com.alphaxine.alphavyne.co.internal.config;

import com.alphaxine.alphavyne.co.api.CoB1;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave B1 configuration of Controlling. Every key defaults to the behaviour before the wave. */
@Component
public class CoB1Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(CoB1.CFG_BY_RESPONSIBILITY, ValueType.BOOLEAN, "Controlling (CO-007): a person without co.access.all sees cost-centre actuals only of the cost centres they are responsible for (cost-centre assignment). Off (default): everyone with co.coactual.read sees all", false),
                new ConfigKeySpec(CoB1.CFG_PRICE_TOLERANCE_BP, ValueType.NUMBER, "Controlling (CO-015): the share, in basis points, by which the actual price of an activity may differ from its planned price before the analysis flags it (0 = flag every difference)", 0L));
    }
}
