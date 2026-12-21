package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.HrOutboundAdapter;
import org.springframework.stereotype.Component;

/** Stub adapter: nothing leaves the system and the request stays NOT_TRANSMITTED. Replace per channel once the service is chosen (A-22, A-600 to A-603). */
@Component
public class LogOnlyOutboundAdapter implements HrOutboundAdapter {
    @Override public boolean supports(String channel) { return true; }

    @Override public boolean fallback() { return true; }

    @Override public Result deliver(Message message) { return new Result(false, null, "No external service is connected for " + message.channel() + " (approval A-22); recorded only."); }
}
