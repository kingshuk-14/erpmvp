package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

/** DocEngine hooks of the tax structure documents. */
public final class FiTaxHooks {
    private FiTaxHooks() {}

    @Component
    public static class RequestHook implements DocHook {
        private final TaxProviderService s;
        public RequestHook(TaxProviderService s) { this.s = s; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiTax.TAXREQ; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return creating ? s.attempt(d) : d; }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.attempt(d); }
    }

    @Component
    public static class InboundHook implements DocHook {
        private final TaxInboundService s;
        public InboundHook(TaxInboundService s) { this.s = s; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiTax.TAXINBOUND; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }
}
