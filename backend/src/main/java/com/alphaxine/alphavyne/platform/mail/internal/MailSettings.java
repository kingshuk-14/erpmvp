package com.alphaxine.alphavyne.platform.mail.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.util.List;

/** The channel's configuration at one moment (read per send, so an Admin Console change applies at once). The password is NOT held here: it is resolved from its reference at connect time. */
public record MailSettings(boolean enabled, long dailyCap, String transport, String host, int port, String tlsMode, String username, String passwordRef, int timeoutSeconds, String heloName,
                           String httpEndpoint, String httpTokenRef, long retentionDays, List<String> internalDomains, long maxAttachment) {
    static MailSettings read(ConfigApi c) {
        return new MailSettings(c.bool(MailConfigKeys.ENABLED, null), c.number(MailConfigKeys.DAILY_CAP, null), up(c.string(MailConfigKeys.TRANSPORT, null)), trim(c.string(MailConfigKeys.HOST, null)),
                (int) c.number(MailConfigKeys.PORT, null), up(c.string(MailConfigKeys.TLS, null)), trim(c.string(MailConfigKeys.USER, null)), trim(c.string(MailConfigKeys.PASSWORD_REF, null)),
                (int) Math.max(1, c.number(MailConfigKeys.TIMEOUT, null)), trim(c.string(MailConfigKeys.CLIENT_HOST, null)), trim(c.string(MailConfigKeys.HTTP_ENDPOINT, null)),
                trim(c.string(MailConfigKeys.HTTP_TOKEN_REF, null)), c.number(MailConfigKeys.RETENTION_DAYS, null),
                c.stringList(MailConfigKeys.INTERNAL_DOMAINS, null).stream().map(s -> s.trim().toLowerCase(java.util.Locale.ROOT)).filter(s -> !s.isEmpty()).toList(), c.number(MailConfigKeys.MAX_ATTACHMENT, null));
    }

    private static String trim(String s) { return s == null ? "" : s.trim(); }

    private static String up(String s) { return trim(s).toUpperCase(java.util.Locale.ROOT); }

    boolean loopbackHost() { return host.equals("localhost") || host.equals("127.0.0.1") || host.equals("::1") || host.equals("[::1]"); }
}
