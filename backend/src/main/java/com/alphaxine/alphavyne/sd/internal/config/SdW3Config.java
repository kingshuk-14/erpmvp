package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.sd.api.SdW3;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W3 switches of Sales. All off by default. */
@Component
public class SdW3Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(SdW3.CFG_COPY, ValueType.BOOLEAN, "Copy control (SD-023): quotations, orders and scheduling agreements are copied into the next document by the rule SOURCE-TARGET in Reference data. A pair without a rule is refused. Off by default.", false),
                new ConfigKeySpec(SdW3.CFG_ATP_GROUPS, ValueType.BOOLEAN, "Availability checking groups (SD-041): a material's group (named in its material sales data) decides the scope of the availability check at order confirmation. Off by default: every material is checked as before.", false),
                new ConfigKeySpec(SdW3.CFG_PACKING, ValueType.BOOLEAN, "Packing (SD-049): packing documents with handling units for a delivery. Off by default.", false),
                new ConfigKeySpec(SdW3.CFG_PACKING_REQUIRED, ValueType.BOOLEAN, "Packing: goods issue is refused until closed packing documents cover every delivery line. Needs sd.packing.enabled. Off by default.", false),
                new ConfigKeySpec(SdW3.CFG_TRACKING, ValueType.BOOLEAN, "Batch and serial numbers on deliveries (SD-050): a delivery line of a batch- or serial-managed material (Reference data, Batch and serial control) must name them; a serial number can be on one live delivery only. Off by default.", false),
                new ConfigKeySpec(SdW3.CFG_SCHED_AGR, ValueType.BOOLEAN, "Scheduling agreements (SD-027): customer delivery schedules released into sales orders. Off by default.", false),
                new ConfigKeySpec(SdW3.CFG_VARIANTS, ValueType.BOOLEAN, "Variant configuration (SD-029): the configuration of a quotation or order line is checked against the characteristics and rules of the material (Reference data). Off by default.", false),
                new ConfigKeySpec(SdW3.CFG_VARIANT_PRICE, ValueType.BOOLEAN, "Variant configuration: the surcharges of the chosen values are added to the unit price. Needs sd.config.enabled. Off by default.", false),
                new ConfigKeySpec(SdW3.CFG_EXACT_VALUE, ValueType.BOOLEAN, "Exact line values (SD-034, SD-039): a line priced per N units or on a graduated scale carries its exact value, rounded to the minor unit once, instead of a rounded unit price times the quantity. Off by default (A-1757).", false),
                new ConfigKeySpec(SdW3.CFG_FX_REJECT, ValueType.BOOLEAN, "Item-level rejection (SD-020): a line of a foreign-currency order may be rejected; the open value in the company currency is worked out again at the order's document rate. Needs sd.lineblocks.enabled. Off by default (A-1759).", false));
    }
}
