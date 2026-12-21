package com.alphaxine.alphavyne.platform.mail.internal;

import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv.MutableClock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Lets tests in other packages build a real MailService over the SMTP and HTTP transports (the internal constructors are package-private). */
public final class MailSmtpFixtures {
    private MailSmtpFixtures() {}

    public static MailService service(MailStore store, com.alphaxine.alphavyne.platform.config.api.ConfigApi cfg) {
        SecretRefs refs = r -> Optional.empty();
        return new MailService(store, new MailLog(store), cfg, List.of(new SmtpTransport(refs), new HttpMailTransport(refs)), new RecordingAudit(), new MutableClock(Instant.parse("2026-12-08T10:00:00Z")));
    }
}
