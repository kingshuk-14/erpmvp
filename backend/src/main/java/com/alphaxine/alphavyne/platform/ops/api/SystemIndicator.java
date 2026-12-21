package com.alphaxine.alphavyne.platform.ops.api;

import java.util.List;

/**
 * A module's contribution to the Admin Console System page and to the alerting checklist (PLATFORM-067): counts an operator should watch, such as the number of dead
 * outbox events or failed mail deliveries. Read-only and cheap; must not throw (a failing indicator is shown as UNKNOWN).
 */
public interface SystemIndicator {
    enum Severity { OK, WARNING, CRITICAL }

    /** @param key stable, lower-case, dotted (events.outbox.dead); @param hint what to do when it is not OK */
    record Indicator(String key, String label, long value, Severity severity, String hint) {}

    List<Indicator> indicators();
}
