package com.alphaxine.alphavyne.crm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave A1 switches of CRM. Every flag is off (or neutral) by default so existing behaviour is unchanged. */
@Component
public class CrmA1Config implements ConfigKeyProvider {
    public static final String OWNER_DEFAULT = "crm.owner.default_to_creator", OWNER_ENFORCE = "crm.owner.restrict_to_owner", SLA_BUSINESS = "crm.sla.business_hours", AUTO_ROUTE = "crm.ticket.auto_route", ENT_REQUIRED = "crm.entitlement.require_for_tickets",
            ENT_BLOCK = "crm.entitlement.block_when_exhausted", QUOTE_APPROVAL_BP = "crm.quote.discount_approval_bp", RENEWAL_DAYS = "crm.renewal.window_days", ACCOUNT_AUTO = "crm.account.auto_promote", ESCALATE_BREACH = "crm.ticket.escalate_on_breach";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(OWNER_DEFAULT, ValueType.BOOLEAN, "Leads, opportunities and tickets get the creating user as owner when no owner is given", true),
                new ConfigKeySpec(OWNER_ENFORCE, ValueType.BOOLEAN, "Only the owner, an account team member or a user with crm.owner.reassign may change a lead or opportunity. Off (default): anyone with the edit permission may", false),
                new ConfigKeySpec(SLA_BUSINESS, ValueType.BOOLEAN, "Ticket SLA deadlines count working time of the SLA policy's business calendar and the clock stops while the ticket waits for the customer. Off (default): deadlines are calendar hours", false),
                new ConfigKeySpec(AUTO_ROUTE, ValueType.BOOLEAN, "A new ticket with a queue is assigned by the queue's routing rule (LEAST_LOADED). Off (default): tickets stay unassigned until someone assigns them", false),
                new ConfigKeySpec(ENT_REQUIRED, ValueType.BOOLEAN, "A ticket may be created only for a customer with an active entitlement covering today. Off (default): entitlements are optional", false),
                new ConfigKeySpec(ENT_BLOCK, ValueType.BOOLEAN, "Refuse to resolve a ticket with minutes that exceed the entitlement's hours bucket. Off (default): the overrun is only recorded", false),
                new ConfigKeySpec(QUOTE_APPROVAL_BP, ValueType.NUMBER, "A quote with a discount above this many basis points needs approval before it can be sent; 0 switches the rule off", 0L),
                new ConfigKeySpec(RENEWAL_DAYS, ValueType.NUMBER, "The renewal run looks this many days ahead for contracts and subscriptions that end", 60L),
                new ConfigKeySpec(ACCOUNT_AUTO, ValueType.BOOLEAN, "A prospect account becomes a customer when its first sales order is confirmed. Off (default): promote by hand", false),
                new ConfigKeySpec(ESCALATE_BREACH, ValueType.BOOLEAN, "The SLA sweep escalates a breached ticket to its queue's escalation target. Off (default): the sweep only reports", false));
    }
}
