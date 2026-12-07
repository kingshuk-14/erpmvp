package com.alphaxine.alphavyne.hcm.api;

import java.util.Map;

/**
 * An outbound channel for compliance-expiry alerts (e-mail, push, chat). The in-app task and inbox entry are always created; a channel is an addition. No real channel is
 * built (A-22): the default {@code LogOnlyAlertChannel} transmits nothing and says so.
 */
public interface ComplianceAlertChannel {
    /** @return true if the alert was handed to the external service. Alert keys: employee, login, email, course, expiresOn, expired, task. */
    boolean deliver(Map<String, Object> alert);
}
