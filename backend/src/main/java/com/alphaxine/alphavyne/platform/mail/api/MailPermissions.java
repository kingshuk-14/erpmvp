package com.alphaxine.alphavyne.platform.mail.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class MailPermissions implements PermissionProvider {
    public static final String LOG_READ = "mail.log.read";
    public static final String LOG_RETRY = "mail.log.retry";
    public static final String TEST_SEND = "mail.test.send";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(LOG_READ, "View the mail delivery log (recipient, subject, outcome, reason) and the state of the e-mail channel"),
                new PermissionDef(LOG_RETRY, "Retry a failed or suppressed e-mail from the delivery log (a person pressing send again)"),
                new PermissionDef(TEST_SEND, "Send a test message from the Admin Console to check the e-mail configuration (a person pressing send)"));
    }
}
