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
        k.add(new ConfigKeySpec("sd.portal.enabled", ValueType.BOOLEAN, "Customer portal (WP-13): master switch. Off = every portal call answers 404 and no portal login can be provisioned", false));
        k.add(new ConfigKeySpec("sd.portal.allowed_customers", ValueType.STRING_LIST, "Customer portal: ids of the customer accounts (business partners) that may have a portal login and see data. Empty = nobody", List.of()));
        k.add(new ConfigKeySpec("sd.portal.rate_account_per_min", ValueType.NUMBER, "Customer portal: requests per minute per login before the portal answers 429", 60L));
        k.add(new ConfigKeySpec("sd.portal.rate_ip_per_min", ValueType.NUMBER, "Customer portal: requests per minute per client address before the portal answers 429 (needs sd.portal.trust_proxy)", 120L));
        k.add(new ConfigKeySpec("sd.portal.trust_proxy", ValueType.BOOLEAN, "Customer portal: take the client address from the first entry of X-Forwarded-For (only behind a proxy that sets it)", false));
        return k;
    }
}
