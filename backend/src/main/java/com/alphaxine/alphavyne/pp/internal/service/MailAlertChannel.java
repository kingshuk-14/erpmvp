package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.mail.api.MailApi;
import com.alphaxine.alphavyne.platform.mail.api.MailDocTypes;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.pp.api.AlertChannel;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Alert channel EMAIL (listed in pp.alert.channels; the default stays LOG). Internal recipients only: the role of the routing rule is looked up in mail.alert.recipients
 * (role=address,address;role=address) and the channel itself refuses any address outside mail.internal_domains. Nothing here ever reaches a supplier or candidate.
 * Returns false when nothing was handed over (channel off, no address for the role, suppressed) and throws on a provider failure so the alert records FAILED.
 */
@Service
public class MailAlertChannel implements AlertChannel {
    private final MailApi mail;
    private final ConfigApi config;

    public MailAlertChannel(MailApi mail, ConfigApi config) { this.mail = mail; this.config = config; }

    @Override public String name() { return "EMAIL"; }

    @Override
    public boolean send(String event, String recipientRole, String alertNumber, String severity, String subject, String message) {
        if (!mail.enabled()) return false;
        List<String> to = new ArrayList<>();
        String raw = config.string(MailDocTypes.ALERT_RECIPIENTS_KEY, null);
        if (raw != null) for (String rule : raw.split(";")) {
            int eq = rule.indexOf('=');
            if (eq > 0 && rule.substring(0, eq).trim().equalsIgnoreCase(recipientRole)) for (String a : rule.substring(eq + 1).split(",")) if (!a.isBlank()) to.add(a.trim());
        }
        if (to.isEmpty()) return false;
        MailResult r = mail.send(MailRequest.internal(MailDocTypes.ALERT, to, "[" + severity + "] " + subject, event + " " + alertNumber + "\n\n" + message, "ALERT", alertNumber, MailDocTypes.ALERT + "|" + event + "|" + alertNumber + "|" + recipientRole));
        if (MailResult.FAILED.equals(r.status())) throw new IllegalStateException(r.detail());
        return r.transmitted();
    }
}
