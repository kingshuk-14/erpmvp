package com.alphaxine.alphavyne.crm.internal.config;

import com.alphaxine.alphavyne.crm.api.CrmW1;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W1 switches of CRM. All off by default. */
@Component
public class CrmW1Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(CrmW1.CFG_CREATE_ACCOUNT, ValueType.BOOLEAN, "Lead conversion (CRM-014): a lead converted without a customer creates the customer business partner (organisation, country, e-mail, phone) and uses it on the opportunity and the contact; the converting user needs crm.lead.create_customer. Off by default.", false),
                new ConfigKeySpec(CrmW1.CFG_TERRITORY, ValueType.BOOLEAN, "Territories (CRM-024): a new lead gets the territory whose rule matches its country, region and industry and, without an owner, the member of the territory's owner pool with the fewest open leads; accounts get their territory. Off by default.", false),
                new ConfigKeySpec(CrmW1.CFG_AUTOMATION, ValueType.BOOLEAN, "Automation rules (CRM-048): the active rules of the reference kind AUTOMATION_RULE run when a lead, opportunity or ticket is saved or an action runs. Off by default.", false),
                new ConfigKeySpec(CrmW1.CFG_OWNER_ALL, ValueType.BOOLEAN, "Owner restriction on every kind (CRM-002): together with crm.owner.restrict_to_owner, contacts, activities, quotes and tickets can also be changed only by their owner, the account team or a reassigner. Off by default (leads and opportunities only).", false),
                new ConfigKeySpec(CrmW1.CFG_ASSET_REQUIRED, ValueType.BOOLEAN, "Ticket asset (CRM-035): the installed asset named on a ticket must be active and belong to the ticket's customer. Off by default: the asset only has to exist.", false),
                new ConfigKeySpec(CrmW1.CFG_QUOTE_PAYMENT, ValueType.STRING, "Quotation PDF (CRM-020): the payment terms printed when the quote names none. Blank (default): none printed.", ""),
                new ConfigKeySpec(CrmW1.CFG_QUOTE_ACCEPTANCE, ValueType.BOOLEAN, "Quotation PDF: print a block for the customer's signature, name and date of acceptance. Off by default.", false),
                new ConfigKeySpec(CrmW1.CFG_QUOTE_PREPARED, ValueType.BOOLEAN, "Quotation PDF: print the owner of the opportunity as the person who prepared the quote. Off by default.", false),
                new ConfigKeySpec(CrmW1.CFG_KB_SUGGEST, ValueType.NUMBER, "Knowledge base (CRM-038): how many articles are suggested for a ticket.", 5L));
    }
}
