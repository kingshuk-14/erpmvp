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
        private final SdA1Service a1;
        private final SdW1Service w1;
        public QuotationHook(SalesOrderService s) { this(s, null, null); }
        public QuotationHook(SalesOrderService s, SdA1Service a1) { this(s, a1, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public QuotationHook(SalesOrderService s, SdA1Service a1, SdW1Service w1) { this.s = s; this.a1 = a1; this.w1 = w1; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdDocTypes.QUOTATION; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { SdB2Pricing.requireManualPermission(d, by); Doc x = a1 == null ? d : a1.partners(d, by, creating); if (w1 != null) x = w1.beforeSave(x, by, creating, true); return s.beforeSave(x, true); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { if (w1 != null) w1.beforeTransition(d, a, by, true); return d; }
        @Override public boolean routeThroughApproval(Doc d, String action, Principal by) { return a1 != null && a1.needsApproval("QUOTATION", action, d); }
    }

    @Component
    public static class OrderHook implements DocHook {
        private final SalesOrderService s;
        private final SdA1Service a1;
        private final SdW1Service w1;
        public OrderHook(SalesOrderService s) { this(s, null, null); }
        public OrderHook(SalesOrderService s, SdA1Service a1) { this(s, a1, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public OrderHook(SalesOrderService s, SdA1Service a1, SdW1Service w1) { this.s = s; this.a1 = a1; this.w1 = w1; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdDocTypes.ORDER; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { SdB2Pricing.requireManualPermission(d, by); Doc x = a1 == null ? d : a1.partners(d, by, creating); if (w1 != null) x = w1.beforeSave(x, by, creating, false); return s.beforeSave(x, false); }
        @Override public boolean routeThroughApproval(Doc d, String action, Principal by) { return a1 != null && a1.needsApproval("ORDER", action, d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { if (w1 != null) w1.beforeTransition(d, a, by, false); return s.onOrderTransition(d, a, p, by); }
    }

    @Component
    public static class DeliveryHook implements DocHook {
        private final DeliveryService s;
        public DeliveryHook(DeliveryService s) { this.s = s; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdDocTypes.DELIVERY; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "ship_info".equals(a) ? SdExtHooks.shipInfo(d, p) : s.onTransition(d, a, p, by); }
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

    @Component
    public static class OrderChangeHook implements DocHook {
        private final SdA1Service s;
        public OrderChangeHook(SdA1Service s) { this.s = s; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return com.alphaxine.alphavyne.sd.api.SdA1Types.SOCHANGE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.changeBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.changeTransition(d, a, p, by); }
        @Override public boolean routeThroughApproval(Doc d, String action, Principal by) { return s.changeNeedsApproval(d, action); }
    }
}
