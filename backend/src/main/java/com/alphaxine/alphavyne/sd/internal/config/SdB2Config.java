package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.sd.api.SdB2;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave B2 switches of Sales. All off (or 0 = none) by default. */
@Component
public class SdB2Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(SdB2.CFG_BLOCKS, ValueType.BOOLEAN, "Billing and delivery blocks (SD-020, SD-056): an order with a billing block cannot be invoiced and one with a delivery block cannot be delivered, until the block is released. Off: the block actions are refused and no document looks at a block.", false),
                new ConfigKeySpec(SdB2.CFG_REASONS_REQUIRED, ValueType.BOOLEAN, "Reason codes (SD-020): cancelling an order and blocking billing or delivery need an active reason code of the right kind (reference data SD_REASON). Off: a reason code is optional (checked when given).", false),
                new ConfigKeySpec(SdB2.CFG_RUN_POST, ValueType.BOOLEAN, "Collective billing (SD-055): the run also posts the invoices it creates. Off (default): it creates drafts that a person posts. NEEDS A DECISION: approval A-1427.", false),
                new ConfigKeySpec(SdB2.CFG_RUN_MAX, ValueType.NUMBER, "Collective billing: the most invoices one run creates (0 = 200). The rest are left for the next run.", 0L),
                new ConfigKeySpec(SdB2.CFG_PRICE_GROUPS, ValueType.BOOLEAN, "Customer price groups (SD-035): a pricing condition can name a customer price group, between the customer's own conditions and the material-only ones in specificity. Off: group conditions are ignored.", false),
                new ConfigKeySpec(SdB2.CFG_VALUE_SCALES, ValueType.BOOLEAN, "Value scales (SD-034): a discount or surcharge condition can apply only from a line value. Off: the value scale is ignored.", false),
                new ConfigKeySpec(SdB2.CFG_ROUNDING, ValueType.BOOLEAN, "Rounding and minimum price (SD-039): a price condition can round the net unit price, and a MIN_PRICE condition sets a floor. Off: neither applies.", false),
                new ConfigKeySpec(SdB2.CFG_MANUAL, ValueType.BOOLEAN, "Manual conditions (SD-037): a user with sd.order.manual_condition can type a discount (basis points) or surcharge per unit on a document line, on top of the conditions. Off: refused.", false),
                new ConfigKeySpec(SdB2.CFG_MANUAL_MAX_DISCOUNT_BP, ValueType.NUMBER, "Manual conditions: the largest manual discount in basis points (0 = no limit). NOT set by the system: needs a business decision, approval A-1428.", 0L));
    }
}
