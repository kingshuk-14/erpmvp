package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.sd.api.SdW3b;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W3 switches of Sales, second part. All off by default. */
@Component
public class SdW3bConfig implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(SdW3b.CFG_NUMBERS, ValueType.BOOLEAN, "Number ranges per sales document type, company code and fiscal year (SD-012): the kinds in sd.numbers.kinds take their number from the platform range SDR_<KIND>; a missing range is refused. Off by default.", false),
                new ConfigKeySpec(SdW3b.CFG_NUMBER_KINDS, ValueType.STRING, "Sales document kinds numbered by range (SD-012), comma separated, for example ORDER,DELIVERY,BILLING. Blank = none.", ""),
                new ConfigKeySpec(SdW3b.CFG_COMBINE, ValueType.BOOLEAN, "Proposal of combined invoices (SD-055): groups the deliveries that are due by the split criteria. Creates no invoice; the billing model (A-1760) is not changed. Off by default.", false),
                new ConfigKeySpec(SdW3b.CFG_SPLIT_CRITERIA, ValueType.STRING, "Split criteria of the combined invoice proposal, comma separated: ORDER, PAYMENT_TERMS, MONTH. Blank = customer and currency only.", ""),
                new ConfigKeySpec(SdW3b.CFG_DOWN_PAYMENT, ValueType.BOOLEAN, "Down payment requests (SD-059): a request against a sales order is invoiced through a Finance business event. Clearing in the final invoice is not built. Off by default.", false),
                new ConfigKeySpec(SdW3b.CFG_DOWN_PAYMENT_EVENT, ValueType.STRING, "Finance business event posted when a down payment is invoiced (blank = none; the request is then refused). Finance must hold its template and account determination (approval A-2229).", ""),
                new ConfigKeySpec(SdW3b.CFG_DOWN_PAYMENT_MAX_BP, ValueType.NUMBER, "Largest total of down payment requests of one order, in basis points of the order value (0 = 10000).", 0));
    }
}
