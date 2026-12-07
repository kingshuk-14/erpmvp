package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.ComplianceAlertChannel;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Stub channel: nothing leaves the system. Replace with an e-mail or push adapter once the provider is chosen (A-22). */
@Component
public class LogOnlyAlertChannel implements ComplianceAlertChannel {
    @Override public boolean deliver(Map<String, Object> alert) { return false; }
}
