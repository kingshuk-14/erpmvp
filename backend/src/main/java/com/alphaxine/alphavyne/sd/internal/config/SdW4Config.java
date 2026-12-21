package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.sd.api.SdW4;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W4 switches of Sales. All off by default. */
@Component
public class SdW4Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(SdW4.CFG_CUSTOMER_DEFAULTS, ValueType.BOOLEAN, "Customer sales data, second part (SD-002): the shipping condition and delivery priority of the customer's sales data go to a blank field of a new sales order. Off by default (A-2400).", false),
                new ConfigKeySpec(SdW4.CFG_ITEM_CATEGORIES, ValueType.BOOLEAN, "Item categories (SD-018): a line's category (named on the line or the item category group of the material's sales data) makes it free of charge (priced at zero, goods still leave stock) or non-stock (no availability check, no stock movement, no cost of sales). Off by default (A-2401).", false),
                new ConfigKeySpec(SdW4.CFG_DELIVERY_RULES, ValueType.BOOLEAN, "Delivery rules per customer and material (SD-048): the over and under-delivery tolerance of the material, else of the customer's sales data, else the company setting; the customer's partial-delivery rule (COMPLETE or ANY). Off by default (A-2402).", false),
                new ConfigKeySpec(SdW4.CFG_DELIVERY_PROPOSAL, ValueType.BOOLEAN, "Delivery proposal (SD-048): open order lines grouped into delivery groups; nothing is created. Off by default (A-2402).", false),
                new ConfigKeySpec(SdW4.CFG_PAPERWORK, ValueType.BOOLEAN, "Delivery paperwork (SD-052): packing list and shipping labels as PDF. Off by default (A-2403).", false),
                new ConfigKeySpec(SdW4.CFG_BILLING_DIMENSIONS, ValueType.BOOLEAN, "Revenue dimensions (SD-060, SD-031): the invoice and credit memo posting carries the revenue group of the materials (as the material group of the revenue line, so Finance's own determination rules can choose accounts) and the order's profit centre, segment, project and WBS as ledger dimensions. No account is named in code. Off by default (A-2404).", false),
                new ConfigKeySpec(SdW4.CFG_PROFITABILITY, ValueType.BOOLEAN, "Profitability analysis (SD-079): revenue, discount, credits, cost of sales and margin of posted billing by one to three characteristics. Reading only. Off by default (A-2405).", false));
    }
}
