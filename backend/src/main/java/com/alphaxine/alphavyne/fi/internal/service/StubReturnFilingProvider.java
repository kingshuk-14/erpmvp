package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.ReturnFilingProvider;
import org.springframework.stereotype.Component;

/** Stub for the tax return filing portal: transmits nothing and opens no connection; the request stays NOT_TRANSMITTED. Replace with a real adapter only after the specification, credentials and sign-off of approvals A-03, A-17 and A-700 exist. */
@Component
public class StubReturnFilingProvider implements ReturnFilingProvider {
    @Override public String name() { return "Stub (transmits nothing)"; }

    @Override public Result submit(Request request) { return new Result(false, null, "Stub adapter: no external service is connected for " + kind() + " (approvals A-03, A-17, A-700); recorded only."); }
}
