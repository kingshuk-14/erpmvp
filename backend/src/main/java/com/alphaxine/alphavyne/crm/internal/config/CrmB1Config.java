package com.alphaxine.alphavyne.crm.internal.config;

import com.alphaxine.alphavyne.crm.api.CrmB1;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave B1 switches of CRM. All off by default: with them off leads, opportunities and reports behave as before. */
@Component
public class CrmB1Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(CrmB1.CFG_PROCESSES, ValueType.BOOLEAN, "Sales processes (CRM-016): an opportunity follows a sales process (pipeline); a stage can belong to one process and can require fields before an opportunity may be at it. Off by default.", false),
                new ConfigKeySpec(CrmB1.CFG_SERVICE_LINES, ValueType.BOOLEAN, "Service lines on opportunities (CRM-017): a line is one-time or recurring (monthly price), with a discount and a term; the opportunity value becomes the total contract value. Off by default.", false),
                new ConfigKeySpec(CrmB1.CFG_ASSIGN, ValueType.BOOLEAN, "Lead assignment rules (CRM-013): a new lead without an owner goes to the owner chosen by the first matching LEAD_ASSIGN_RULE. Off by default.", false),
                new ConfigKeySpec(CrmB1.CFG_QUOTE_PDF, ValueType.BOOLEAN, "Quote PDF (A1 open item): a CRM quote can be printed as a customer-facing PDF. Off by default.", false),
                new ConfigKeySpec(CrmB1.CFG_QUOTE_NAME, ValueType.STRING, "Quotation PDF: the company name in the letterhead. Blank = the company code.", ""),
                new ConfigKeySpec(CrmB1.CFG_QUOTE_ADDRESS, ValueType.STRING, "Quotation PDF: the company address in the letterhead.", ""),
                new ConfigKeySpec(CrmB1.CFG_QUOTE_TERMS, ValueType.STRING, "Quote PDF: the terms printed when the quote itself has none. The product ships none: they are the company's own.", ""),
                new ConfigKeySpec(CrmB1.CFG_QUOTE_FOOTER, ValueType.STRING, "Quotation PDF: the footer text on every page.", ""));
    }
}
