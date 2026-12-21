package com.alphaxine.alphavyne.platform.mail.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Keys of the transactional e-mail channel (WP-08). Everything is off or empty by default; the password and the HTTP token are secret references (env:NAME), never values. */
@Component
public class MailConfigKeys implements ConfigKeyProvider {
    public static final String ENABLED = "mail.enabled", DAILY_CAP = "mail.daily_cap", TRANSPORT = "mail.transport", HOST = "mail.smtp.host", PORT = "mail.smtp.port", TLS = "mail.smtp.tls_mode",
            USER = "mail.smtp.username", PASSWORD_REF = "mail.smtp.password_ref", TIMEOUT = "mail.smtp.timeout_seconds", HTTP_ENDPOINT = "mail.http.endpoint", HTTP_TOKEN_REF = "mail.http.token_ref",
            RETENTION_DAYS = "mail.body_retention_days", INTERNAL_DOMAINS = "mail.internal_domains", ALERT_RECIPIENTS = com.alphaxine.alphavyne.platform.mail.api.MailDocTypes.ALERT_RECIPIENTS_KEY, HANDOFF_PROVISIONING = com.alphaxine.alphavyne.platform.mail.api.MailDocTypes.HANDOFF_PROVISIONING_KEY,
            HANDOFF_ACCESS = com.alphaxine.alphavyne.platform.mail.api.MailDocTypes.HANDOFF_ACCESS_KEY, MAX_ATTACHMENT = "mail.max_attachment_bytes", CLIENT_HOST = "mail.smtp.helo_name", REQUIRE_REPLY_TO = "mail.require_reply_to";

    /** A-800: the domain is NOT invented. Until it is configured the sender and reply-to identities use the reserved TLD .invalid, which fails closed (the channel refuses to send as it). */
    public static final String PLACEHOLDER_DOMAIN = "configure-domain.invalid";

    /** Default sender identity per kind (A-800): purchaseorders@ (POs), careers@ (offers), hr@ (HR notices), alerts@ (system alerts), the domain left to be configured. */
    static String defaultSender(String kind) {
        String local = switch (kind) {
            case com.alphaxine.alphavyne.platform.mail.api.MailDocTypes.PURCHASE_ORDER -> "purchaseorders";
            case com.alphaxine.alphavyne.platform.mail.api.MailDocTypes.OFFER -> "careers";
            case com.alphaxine.alphavyne.platform.mail.api.MailDocTypes.HR_NOTICE -> "hr";
            default -> "alerts";
        };
        return local + "@" + PLACEHOLDER_DOMAIN;
    }

    @Override
    public List<ConfigKeySpec> keys() {
        List<ConfigKeySpec> k = new ArrayList<>(List.of(
                new ConfigKeySpec(ENABLED, ValueType.BOOLEAN, "E-mail channel master switch. Off: nothing is sent and every document behaves as before (not transmitted)", false),
                new ConfigKeySpec(DAILY_CAP, ValueType.NUMBER, "Messages sent per day (UTC), all document types; further sends are suppressed and can be retried the next day", 500L),
                new ConfigKeySpec(TRANSPORT, ValueType.STRING, "SMTP, or HTTP (a JSON-over-HTTPS relay at mail.http.endpoint)", "SMTP"),
                new ConfigKeySpec(HOST, ValueType.STRING, "SMTP host name (default: the Microsoft 365 SMTP relay, A-800; mail stays off until mail.enabled is set)", "smtp.office365.com"),
                new ConfigKeySpec(PORT, ValueType.NUMBER, "SMTP port (587 for STARTTLS, 465 for IMPLICIT, by convention)", 587L),
                new ConfigKeySpec(TLS, ValueType.STRING, "STARTTLS, IMPLICIT or NONE. NONE is only accepted for a loopback host (development) and never together with a user name on another host", "STARTTLS"),
                new ConfigKeySpec(USER, ValueType.STRING, "SMTP user name (blank = no authentication)", ""),
                new ConfigKeySpec(PASSWORD_REF, ValueType.STRING, "SMTP password as a secret reference (default env:SMTP_PASSWORD; the value itself is never stored here). A literal password is refused", "env:SMTP_PASSWORD"),
                new ConfigKeySpec(TIMEOUT, ValueType.NUMBER, "Connect and read timeout in seconds", 15L),
                new ConfigKeySpec(REQUIRE_REPLY_TO, ValueType.BOOLEAN, "Refuse a message of a kind that has no reply-to address: every sender identity needs a monitored human mailbox as reply-to (A-800). A reply-to that starts with no-reply, noreply or donotreply is always refused", true),
                new ConfigKeySpec(CLIENT_HOST, ValueType.STRING, "Name announced in EHLO (blank = alphavyne.invalid)", ""),
                new ConfigKeySpec(HTTP_ENDPOINT, ValueType.STRING, "HTTPS URL of the relay for transport HTTP (plain http only for a loopback host). The relay receives one JSON document per message", ""),
                new ConfigKeySpec(HTTP_TOKEN_REF, ValueType.STRING, "Bearer token of the relay as a secret reference such as env:MAIL_HTTP_TOKEN", ""),
                new ConfigKeySpec(RETENTION_DAYS, ValueType.NUMBER, "Days the body and attachment of a message stay in the delivery log (0 = never stored, so a failed message cannot be retried); the log row stays", 30L),
                new ConfigKeySpec(INTERNAL_DOMAINS, ValueType.STRING_LIST, "Own e-mail domains. Unattended mail (alerts, hand-offs) goes only to addresses in these domains; empty = unattended mail is refused", List.of()),
                new ConfigKeySpec(ALERT_RECIPIENTS, ValueType.STRING, "Shop-floor alert e-mail: role=address,address;role=address (the role is the recipient role of the alert routing)", ""),
                new ConfigKeySpec(HANDOFF_PROVISIONING, ValueType.STRING_LIST, "Internal addresses told about onboarding provisioning hand-offs (IT, facilities); empty = recorded only", List.of()),
                new ConfigKeySpec(HANDOFF_ACCESS, ValueType.STRING_LIST, "Internal addresses told about site-access hand-offs; empty = recorded only", List.of()),
                new ConfigKeySpec(MAX_ATTACHMENT, ValueType.NUMBER, "Largest attachment accepted, in bytes", 5242880L)));
        for (String t : com.alphaxine.alphavyne.platform.mail.api.MailDocTypes.ALL) {
            k.add(new ConfigKeySpec(com.alphaxine.alphavyne.platform.mail.api.MailDocTypes.senderKey(t), ValueType.STRING, "Sender identity of " + t + " mail, for example Purchasing <purchaseorders@your-domain>. The shipped default uses the placeholder domain " + PLACEHOLDER_DOMAIN + " and is refused until the real domain is set (A-800). Empty = this kind is refused", defaultSender(t)));
            k.add(new ConfigKeySpec(com.alphaxine.alphavyne.platform.mail.api.MailDocTypes.replyToKey(t), ValueType.STRING, "Reply-to address of " + t + " mail: a monitored human mailbox, never a no-reply address (A-800). Empty is refused while mail.require_reply_to is on", ""));
        }
        return k;
    }
}
