package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.stereotype.Component;

/** DocEngine hooks of the sales document types; the rules live in the services. */
public final class SdHooks {
    private SdHooks() {}

    @Component
    public static class ConditionHook implements DocHook {
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdDocTypes.CONDITION; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            String to = Data.str(d.data(), "validTo");
            if (to != null && LocalDate.parse(to).isBefore(LocalDate.parse(Data.str(d.data(), "validFrom")))) throw new PlatformException.Invalid("Valid to is before valid from.");
            if (Data.lng(d.data(), "value") < 0) throw new PlatformException.Invalid("The value must not be negative.");
            return d;
        }
    }

    @Component
    public static class QuotationHook implements DocHook {
        private final SalesOrderService s;
        public QuotationHook(SalesOrderService s) { this.s = s; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdDocTypes.QUOTATION; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, true); }
    }

    @Component
    public static class OrderHook implements DocHook {
        private final SalesOrderService s;
        public OrderHook(SalesOrderService s) { this.s = s; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdDocTypes.ORDER; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, false); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onOrderTransition(d, a, p, by); }
    }

    @Component
    public static class DeliveryHook implements DocHook {
        private final DeliveryService s;
        public DeliveryHook(DeliveryService s) { this.s = s; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdDocTypes.DELIVERY; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "ship_info".equals(a) ? SdExtHooks.shipInfo(d, p) : s.onTransition(d, a, by); }
    }

    @Component
    public static class BillingHook implements DocHook {
        private final BillingService s;
        public BillingHook(BillingService s) { this.s = s; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdDocTypes.BILLING; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.billingBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onBillingTransition(d, a, p, by); }
    }

    @Component
    public static class ReturnHook implements DocHook {
        private final BillingService s;
        public ReturnHook(BillingService s) { this.s = s; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdDocTypes.RETURN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.returnBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onReturnTransition(d, a, by); }
    }

    @Component
    public static class CreditMemoHook implements DocHook {
        private final BillingService s;
        public CreditMemoHook(BillingService s) { this.s = s; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdDocTypes.CREDIT_MEMO; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.creditBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onCreditTransition(d, a, p, by); }
    }

    /** Project invoices are issued by Project System through ProjectBillingApi; the document API only reads them. */
    @Component
    public static class ProjectInvoiceHook implements DocHook {
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdDocTypes.PROJBILL; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Project invoices are issued from the project billing plan, not entered here."); }
    }
}
