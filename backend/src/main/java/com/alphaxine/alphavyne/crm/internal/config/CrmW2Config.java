package com.alphaxine.alphavyne.crm.internal.config;

import com.alphaxine.alphavyne.crm.api.CrmW2;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W2 switches of CRM. All off (or blank) by default. */
@Component
public class CrmW2Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(CrmW2.CFG_FILES, ConfigKeySpec.ValueType.BOOLEAN, "Files on CRM documents (CRM-036): tickets, leads, opportunities and quotations. Needs the platform attachment API; without it uploads are refused. Off by default.", false),
                new ConfigKeySpec(CrmW2.CFG_FILES_MAX, ConfigKeySpec.ValueType.NUMBER, "Largest file accepted, in bytes (0 = uploads refused).", 0),
                new ConfigKeySpec(CrmW2.CFG_FILES_TYPES, ConfigKeySpec.ValueType.STRING, "Content types accepted, comma separated (blank = uploads refused).", ""),
                new ConfigKeySpec(CrmW2.CFG_CONSENT, ValueType.BOOLEAN, "Marketing consent (CRM-008): a lead or contact records its consent, the date it changed and where it was given. Off by default: the fields are stored but not checked.", false),
                new ConfigKeySpec(CrmW2.CFG_CONSENT_SOURCE, ValueType.BOOLEAN, "Marketing consent: OPT_IN must name where the consent was given (only while crm.consent.enabled is on).", true),
                new ConfigKeySpec(CrmW2.CFG_ERASE, ValueType.BOOLEAN, "Data-subject erasure (CRM-008): the personal data of one person can be erased from leads and contacts by a holder of crm.subject.erase. Off by default; the policy (retention, who approves) is a decision.", false),
                new ConfigKeySpec(CrmW2.CFG_INTAKE, ValueType.BOOLEAN, "Lead intake (CRM-011): leads can be created through the intake interface (web form, webhook, e-mail to lead). Off by default.", false),
                new ConfigKeySpec(CrmW2.CFG_INTAKE_SOURCE, ValueType.STRING, "Lead intake: the lead source when neither the web form nor the request names one (WEB, REFERRAL, EVENT, CAMPAIGN, COLD, OTHER).", "WEB"),
                new ConfigKeySpec(CrmW2.CFG_MAILING, ValueType.BOOLEAN, "Mailings (CRM-030): a mailing can be sent to a target group through the mail channel. Off by default.", false),
                new ConfigKeySpec(CrmW2.CFG_MAILING_FOOTER, ValueType.STRING, "Mailings: the opt-out wording added to every message. A mailing is refused while this is blank (the wording is a legal decision).", ""),
                new ConfigKeySpec(CrmW2.CFG_MAILING_MAX, ValueType.NUMBER, "Mailings: the most people one mailing may address.", 500L),
                new ConfigKeySpec(CrmW2.CFG_GROUP_MAX, ValueType.NUMBER, "Target groups: the most members stored in one group.", 5000L),
                new ConfigKeySpec(CrmW2.CFG_TIME, ValueType.BOOLEAN, "Time and cost on tickets (CRM-039): time entries can be recorded on a ticket, approved and billed. Off by default.", false),
                new ConfigKeySpec(CrmW2.CFG_TIME_ENTITLEMENT, ValueType.BOOLEAN, "Time on tickets: minutes inside the support minutes included in the ticket's entitlement are covered and not billed; only the rest is billable. Off by default: every billable minute is billed.", false),
                new ConfigKeySpec(CrmW2.CFG_TEMPLATE_REPLY, ValueType.BOOLEAN, "Ticket replies from canned responses (CRM-036). Off by default.", false));
    }
}
