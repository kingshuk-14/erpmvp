package com.alphaxine.alphavyne.platform.mail.internal;

import com.alphaxine.alphavyne.platform.mail.internal.MailStore.Row;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes to the delivery log in its OWN transaction. A caller (an offer being sent, a purchase order) that rolls back because the mail failed must not take the failure
 * record with it: the log is the place a person sees the failure and retries it. A separate bean, so the transaction proxy applies.
 */
@Service
public class MailLog {
    private final MailStore store;

    public MailLog(MailStore store) { this.store = store; }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long insert(Row r) { return store.insert(r); }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void update(Row r) { store.update(r); }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claimRetry(long id, int expectedAttempts, Instant at) { return store.claimRetry(id, expectedAttempts, at); }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int purge(Instant before, Instant now) { return store.purgeBodies(before, now); }
}
