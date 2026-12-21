package com.alphaxine.alphavyne.crm.internal.config;

import com.alphaxine.alphavyne.crm.api.CrmW4;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W4 switches of CRM. Off by default. */
@Component
public class CrmW4Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(CrmW4.CFG_SURVEY_SEND, ValueType.BOOLEAN, "Satisfaction survey by e-mail (CRM-040): a person sends the survey of a resolved or closed ticket to the customer's e-mail address; one survey per ticket. Needs the mail provider (Mail settings). Off by default (A-2420).", false),
                new ConfigKeySpec(CrmW4.CFG_SURVEY_SUBJECT, ValueType.STRING, "Subject of the survey e-mail; {ticket} is replaced by the ticket number. Blank = 'How did we do on ticket {ticket}?'.", ""),
                new ConfigKeySpec(CrmW4.CFG_SURVEY_BODY, ValueType.STRING, "Text of the survey e-mail; {ticket}, {subject}, {name} and {link} are replaced. Blank = a short request to reply with a score from 0 (not likely) to 10 (very likely) and a comment.", ""),
                new ConfigKeySpec(CrmW4.CFG_SURVEY_URL, ValueType.STRING, "Address of the survey page; {ticket} is replaced by the ticket number. Blank = the mail asks for a reply instead. No public page ships (A-1952).", ""));
    }
}
