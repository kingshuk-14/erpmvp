package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.sd.api.SdB1;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave B1 switches of Sales. All off (or 0 = none) by default: documents, credit checks and approvals are those of wave A1 until a company turns them on. */
@Component
public class SdB1Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(SdB1.CFG_AMEND_ADD_LINES, ValueType.BOOLEAN, "A sales order change document can add new lines to a confirmed order (priced from the conditions unless a price is entered; delivery availability is not re-checked). Needs sd.order.amend_enabled. Off by default.", false),
                new ConfigKeySpec(SdB1.CFG_MARGIN_APPROVAL, ValueType.BOOLEAN, "Margin approval (SD-040): a quotation or order with a line whose margin is below sd.margin.min_bp goes through approval (also needs sd.approval.enabled). The cost is the average cost of past deliveries of the material, or the cost rate of the line's grade. Off by default.", false),
                new ConfigKeySpec(SdB1.CFG_MARGIN_MIN_BP, ValueType.NUMBER, "Margin approval: the lowest margin in basis points of the price that needs no approval (2000 = 20 %). 0 = no rule. NOT set by the product.", 0L),
                new ConfigKeySpec(SdB1.CFG_MARGIN_UNKNOWN_OK, ValueType.BOOLEAN, "Margin approval: when the cost of a line is not known (no past delivery, no grade rate, foreign currency) the line passes. Off (default): an unknown cost needs approval (fail closed).", false),
                new ConfigKeySpec(SdB1.CFG_CREDIT_RULES, ValueType.BOOLEAN, "Credit risk classes (SD-044): the order confirmation also applies the credit risk class of the customer's credit profile: limit cap, review due, and the oldest-open-invoice rule. Needs sd.credit.enforce. Off by default.", false));
    }
}
