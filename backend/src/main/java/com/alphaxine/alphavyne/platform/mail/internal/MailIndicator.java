package com.alphaxine.alphavyne.platform.mail.internal;

import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator;
import java.util.List;
import org.springframework.stereotype.Component;

/** Failed mail deliveries as a health indicator (PLATFORM-067). */
@Component
public class MailIndicator implements SystemIndicator {
    private final MailStore store;

    public MailIndicator(MailStore store) { this.store = store; }

    @Override public List<Indicator> indicators() {
        long failed = store.list(MailStore.FAILED, null, 200).size();
        return List.of(new Indicator("mail.failed", "Mail deliveries in FAILED state (counted up to 200)", failed, failed > 0 ? Severity.WARNING : Severity.OK, "Open the Mail delivery log; retry the retryable ones."));
    }
}
