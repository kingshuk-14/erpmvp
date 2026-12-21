package com.alphaxine.alphavyne.crm.internal.config;

import com.alphaxine.alphavyne.crm.api.CrmB2;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave B2 switches of CRM. All off by default. */
@Component
public class CrmB2Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(CrmB2.CFG_WINLOSS, ValueType.BOOLEAN, "Win/loss (CRM-019): losing an opportunity needs an active loss reason; the competitor that won can be named. Off by default: the free-text reason only.", false),
                new ConfigKeySpec(CrmB2.CFG_TEAM, ValueType.BOOLEAN, "Opportunity team (CRM-018): team members with a share of the sales credit can be added to an opportunity; the shares must not exceed 100 percent. Off by default.", false),
                new ConfigKeySpec(CrmB2.CFG_CLASSIFY, ValueType.BOOLEAN, "Ticket classification (CRM-035): a ticket needs a category and a kind before it can be resolved; a sub-category must belong to its category. Off by default.", false),
                new ConfigKeySpec(CrmB2.CFG_CSAT, ValueType.BOOLEAN, "Customer satisfaction (CRM-040): survey results can be recorded for resolved or closed tickets, one per ticket. Off by default.", false),
                new ConfigKeySpec(CrmB2.CFG_RECORD_ACCESS, ValueType.BOOLEAN, "Record-level visibility (CRM-047): a user sees a lead, opportunity or ticket only if they own or created it, are on its team or the account team, or hold crm.access.all. Off by default: everybody with the read permission sees everything.", false),
                new ConfigKeySpec(CrmB2.CFG_HISTORY, ValueType.BOOLEAN, "Field history (CRM-051): changes to fields of a lead, opportunity or ticket are kept on the record with who and when. Off by default.", false),
                new ConfigKeySpec(CrmB2.CFG_HISTORY_FIELDS, ValueType.STRING, "Field history: the fields to keep, comma separated. Blank (default) = name, owner, stage, expectedClose, estimatedValue, priority, assignee, category, ticketKind, competitor, lossReasonCode, source, forecastCategory.", ""));
    }
}
