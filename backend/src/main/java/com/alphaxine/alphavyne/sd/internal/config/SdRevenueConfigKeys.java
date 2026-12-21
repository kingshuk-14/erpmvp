package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.sd.api.SdRevenue;
import java.util.List;
import org.springframework.stereotype.Component;

/** Configuration of wave A2 billing (A-1301). Every switch defaults to OFF. */
@Component
public class SdRevenueConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(SdRevenue.CFG_SERVICE_BILLING, ValueType.BOOLEAN, "Service billing (A-1301), per company code or for all: allow service invoices that are not tied to a delivery (order-related billing of service lines, time-and-material and plan billing runs from Project System). Off by default: no such invoice can be created or posted.", false),
                new ConfigKeySpec(SdRevenue.CFG_MEMO_REQUEST, ValueType.BOOLEAN, "Credit and debit memo requests (A-1301): allow requests with approval and release to billing; the release posts the memo. Off by default.", false),
                new ConfigKeySpec(SdRevenue.CFG_SELF_APPROVAL, ValueType.BOOLEAN, "Memo requests: allow the person who wrote a request to approve and release it. Off by default (maker-checker); turn on only for a one-person company.", false));
    }
}
