package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.events.api.EventSubscriber;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Hooks of the wave A1 CRM documents and the subscriber that promotes a prospect to customer on its first confirmed order. */
public final class CrmA1Hooks {
    private CrmA1Hooks() {}

    @Component
    public static class AccountHook implements DocHook {
        private final CrmA1Service a1;
        private final CrmW1Service w1;
        public AccountHook(CrmA1Service a1) { this(a1, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public AccountHook(CrmA1Service a1, CrmW1Service w1) { this.a1 = a1; this.w1 = w1; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmA1Types.ACCOUNT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { Doc x = a1.accountBeforeSave(d, by, creating); return w1 == null ? x : w1.accountSave(x, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return a1.accountTransition(d, a); }
    }

    @Component
    public static class TeamHook implements DocHook {
        private final CrmA1Service a1;
        public TeamHook(CrmA1Service a1) { this.a1 = a1; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmA1Types.ACCOUNT_TEAM; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return a1.teamBeforeSave(d, creating); }
    }

    @Component
    public static class EntitlementHook implements DocHook {
        private final CrmA1Service a1;
        public EntitlementHook(CrmA1Service a1) { this.a1 = a1; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmA1Types.ENTITLEMENT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return a1.entitlementBeforeSave(d); }
    }

    @Component
    public static class QuoteHook implements DocHook {
        private final CrmA1Service a1;
        private final CrmW1Service w1;
        public QuoteHook(CrmA1Service a1) { this(a1, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public QuoteHook(CrmA1Service a1, CrmW1Service w1) { this.a1 = a1; this.w1 = w1; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmA1Types.QUOTE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { Doc x = a1.quoteBeforeSave(d, creating); return w1 == null || creating ? x : w1.quoteSave(x, by); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return a1.quoteTransition(d, a, p); }
        @Override public boolean routeThroughApproval(Doc d, String action, Principal by) { return a1.quoteNeedsApproval(d, action); }
    }

    @Component
    public static class OrderConfirmedSubscriber implements EventSubscriber {
        private final AccountPromotion promotion;
        public OrderConfirmedSubscriber(AccountPromotion promotion) { this.promotion = promotion; }
        @Override public String name() { return "crm-account-promotion"; }
        @Override public boolean accepts(String topic) { return "sd.order.confirm".equals(topic); }
        @Override public void handle(String topic, String companyCode, Map<String, Object> payload) { promotion.onOrderConfirmed(Data.str(payload, "partnerId")); }
    }
}
