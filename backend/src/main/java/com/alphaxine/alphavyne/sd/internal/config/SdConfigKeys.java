package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class SdConfigKeys implements ConfigKeyProvider {
    public static final String REQUIRE_PRICE = "sd.pricing.require_price", ALLOW_MANUAL = "sd.pricing.allow_manual_price", ATP_BLOCK = "sd.atp.block_on_shortage", CREDIT_ENFORCE = "sd.credit.enforce",
            ATP_SUPPLY = "sd.atp.include_supply", ATP_BLOCK_LATE = "sd.atp.block_on_late", ATP_CTP = "sd.atp.include_capable_to_promise";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(REQUIRE_PRICE, ValueType.BOOLEAN, "Pricing: a line with no price condition and no manual price is refused (otherwise it is priced at zero)", true),
                new ConfigKeySpec(ALLOW_MANUAL, ValueType.BOOLEAN, "Pricing: users may type a unit price that overrides the conditions", true),
                new ConfigKeySpec(ATP_BLOCK, ValueType.BOOLEAN, "Availability: refuse to confirm an order line when the plant stock minus other open orders cannot cover it (otherwise only flagged)", false),
                new ConfigKeySpec(ATP_SUPPLY, ValueType.BOOLEAN, "Availability: count open purchase orders and production orders at their due dates when promising a date (otherwise only stock counts)", true),
                new ConfigKeySpec(ATP_BLOCK_LATE, ValueType.BOOLEAN, "Availability: refuse to confirm an order line whose promised date is later than the requested delivery date", false),
                new ConfigKeySpec(ATP_CTP, ValueType.BOOLEAN, "Availability: when stock and open supply cannot cover a line, ask Production when it could be produced with the capacity it has (capable to promise)", true),
                new ConfigKeySpec(CREDIT_ENFORCE, ValueType.BOOLEAN, "Credit management: apply the customer credit profiles when an order is confirmed", true));
    }
}
