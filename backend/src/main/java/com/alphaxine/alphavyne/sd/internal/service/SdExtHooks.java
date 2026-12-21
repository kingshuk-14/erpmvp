package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdExt;
import java.util.Map;
import org.springframework.stereotype.Component;

/** DocEngine hooks of the later sales documents (SD-003 and following). */
public final class SdExtHooks {
    private SdExtHooks() {}

    /** Carrier and tracking of a delivered delivery: shown to the customer in the portal (SD-009). */
    static Doc shipInfo(Doc d, Map<String, Object> p) {
        Doc out = d;
        for (String k : new String[] {"carrier", "trackingRef", "expectedArrival"}) if (p.get(k) != null) out = out.put(k, p.get(k));
        return out;
    }

    @Component
    public static class ContractHook implements DocHook {
        private final ContractService s;
        public ContractHook(ContractService s) { this.s = s; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdExt.CONTRACT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }

    @Component
    public static class SubscriptionHook implements DocHook {
        private final RecurringBillingService s;
        public SubscriptionHook(RecurringBillingService s) { this.s = s; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdExt.SUBSCRIPTION; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }

    @Component
    public static class CustomerAccountHook implements DocHook {
        private final CustomerPortalAccounts s;
        public CustomerAccountHook(CustomerPortalAccounts s) { this.s = s; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdExt.CUSTACCT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }

    /** A-1301: service invoice without delivery. */
    @Component
    public static class ServiceInvoiceHook implements DocHook {
        private final ServiceBillingService s;
        public ServiceInvoiceHook(ServiceBillingService s) { this.s = s; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return com.alphaxine.alphavyne.sd.api.SdRevenue.SVCINV; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, by, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }

    /** A-1301: credit and debit memo request. */
    @Component
    public static class MemoRequestHook implements DocHook {
        private final MemoRequestService s;
        public MemoRequestHook(MemoRequestService s) { this.s = s; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return com.alphaxine.alphavyne.sd.api.SdRevenue.BILLREQ; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, by, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }
}
