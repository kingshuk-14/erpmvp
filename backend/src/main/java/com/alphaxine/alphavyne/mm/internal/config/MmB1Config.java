package com.alphaxine.alphavyne.mm.internal.config;

import com.alphaxine.alphavyne.mm.api.MmB1;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave B1 switches of Purchasing. Off by default: change documents behave as in wave A1. */
@Component
public class MmB1Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(new ConfigKeySpec(MmB1.CFG_CHANGE_PRICE_CHECK, ValueType.BOOLEAN, "Purchase-order change documents: a price that differs from the purchasing price condition of the vendor and material needs the permission mm.po.price_override, as on a new order (MM-034). Off by default.", false));
    }
}
