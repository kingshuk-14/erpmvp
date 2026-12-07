package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

public final class FiArHooks {
    private FiArHooks() {}

    @Component
    public static class ReceiptHook implements DocHook {
        private final CashApplicationService s;
        public ReceiptHook(CashApplicationService s) { this.s = s; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiDocTypes.CUSTRECEIPT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.receiptBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.receiptTransition(d, a, p, by); }
    }

    @Component
    public static class DunningHook implements DocHook {
        private final CashApplicationService s;
        public DunningHook(CashApplicationService s) { this.s = s; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiDocTypes.DUNNINGRUN; }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.dunningTransition(d, a); }
    }
}
