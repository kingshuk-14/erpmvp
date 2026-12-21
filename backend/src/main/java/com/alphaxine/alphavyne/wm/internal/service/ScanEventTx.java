package com.alphaxine.alphavyne.wm.internal.service;

import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Runs one scan event in a transaction of its own. {@link ScanService#submit} holds the row lock of the scan session in an outer transaction; an event that is refused rolls back only its own
 * transaction (the refusal is then recorded on the session), instead of marking the outer transaction rollback-only.
 */
@Component
public class ScanEventTx {
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public <T> T run(Supplier<T> work) { return work.get(); }
}
