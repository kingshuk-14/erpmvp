package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.pp.api.AlertChannel;
import org.springframework.stereotype.Service;

/** The channel that is always present: the notification is recorded on the alert by {@link AlertNotifier}; nothing leaves the system (no e-mail, SMS or push provider is connected, A-320). */
@Service
public class LogAlertChannel implements AlertChannel {
    @Override public String name() { return "LOG"; }
    @Override public boolean send(String event, String recipientRole, String alertNumber, String severity, String subject, String message) { return true; }
}
