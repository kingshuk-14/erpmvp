package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Configuration of the later sales functions: contracts (SD-003), customer portal (SD-009), quote costing (SD-010), export compliance (SD-011). */
@Component
public class SdExtConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        List<ConfigKeySpec> k = new ArrayList<>();
        k.add(new ConfigKeySpec("sd.contract.block_overrun", ValueType.BOOLEAN, "Contracts: refuse a call-off order that would exceed the target quantity or value left on its contract (otherwise only reported)", true));
        k.add(new ConfigKeySpec("sd.export.enabled", ValueType.BOOLEAN, "Export compliance: screen orders against the export restrictions at confirmation", true));
        k.add(new ConfigKeySpec("sd.export.require_country", ValueType.BOOLEAN, "Export compliance: refuse to confirm an order that has no destination country", false));
        k.add(new ConfigKeySpec("sd.costing.provider", ValueType.STRING, "Quote costing: provider id (STATISTICAL = deterministic baseline over delivered sales)", "STATISTICAL"));
        k.add(new ConfigKeySpec("sd.costing.min_margin_bp", ValueType.NUMBER, "Quote costing: lowest margin the suggestion may use, in basis points of the price", 0L));
        return k;
    }
}
