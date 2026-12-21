package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** The GST invoice layout (A-1303): used only for an invoice that was determined by the GST engine (tax.gst.enabled); every wording is configuration, nothing statutory is built in. */
@Component
public class SdGstInvoiceConfigKeys implements ConfigKeyProvider {
    public static final String HEADER = "tax.invoice.header", FOOTER = "tax.invoice.footer", BANK = "tax.invoice.bank_details", DECLARATION = "tax.invoice.declaration", REVERSE_YES = "tax.invoice.reverse_charge_yes_text";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(HEADER, ValueType.STRING, "GST invoice layout: text printed above the supplier name (for example a logo line or registered-office line; lines separated by a line break)", ""),
                new ConfigKeySpec(FOOTER, ValueType.STRING, "GST invoice layout: additional footer line on every page, printed after the fixed GSTIN disclaimer", ""),
                new ConfigKeySpec(BANK, ValueType.STRING, "GST invoice layout: bank details printed under the totals (bank, account, branch, IFSC; lines separated by a line break)", ""),
                new ConfigKeySpec(DECLARATION, ValueType.STRING, "GST invoice layout: declaration printed above the signature (wording from the tax adviser)", ""),
                new ConfigKeySpec(REVERSE_YES, ValueType.STRING, "GST invoice layout: sentence printed when the supply is on reverse charge (empty = the a17.invoice.reverse_charge_text setting)", ""));
    }
}
