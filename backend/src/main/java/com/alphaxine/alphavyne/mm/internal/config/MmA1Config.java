package com.alphaxine.alphavyne.mm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave A1 switches of Materials. Off by default: behaviour and postings are unchanged until a company turns them on. */
@Component
public class MmA1Config implements ConfigKeyProvider {
    public static final String AMEND_ENABLED = "mm.po.amend_enabled", REAPPROVAL_BP = "mm.po.amend_reapproval_bp", TWO_WAY = "mm.iv.two_way_enabled", OUTPUT_RULES = "mm.output.rules_required";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(AMEND_ENABLED, ValueType.BOOLEAN, "Released purchase orders can be changed through a PO change document (quantity, price, delivery date), with a version and change log. Off (default): a released order cannot be amended", false),
                new ConfigKeySpec(REAPPROVAL_BP, ValueType.NUMBER, "A PO change that moves the order value by more than this many basis points of the old value goes through the approval chain of the PO change document before it is applied; 0 = any change in value", 0L),
                new ConfigKeySpec(TWO_WAY, ValueType.BOOLEAN, "Order lines with 'goods-receipt-based invoice verification' unticked are matched against the ordered quantity, so an invoice can be posted before the receipt (services, licences billed in advance). Off (default): every invoice needs a receipt", false),
                new ConfigKeySpec(OUTPUT_RULES, ValueType.BOOLEAN, "A purchase order or change notice can be printed or sent only if an output rule (Admin Console, Module configuration) allows that medium for the vendor. Off (default): the purchase order PDF settings alone decide", false));
    }
}
