package com.alphaxine.alphavyne.pp.api;

/**
 * A way to tell people about a shop-floor alert (PP-009): e-mail, SMS, push, chat. The shipped channel is LOG (records the notification on the alert, nothing leaves the system);
 * a provider adapter implements this interface and is switched on by name in configuration (pp.alert.channels). Must be idempotent per (alert, recipient, event).
 */
public interface AlertChannel {
    /** Name used in configuration, upper case. */
    String name();

    /** @param event RAISED or ESCALATED; @param recipientRole role or group name from the routing configuration; @return true when handed over. */
    boolean send(String event, String recipientRole, String alertNumber, String severity, String subject, String message);
}
