package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdW2;
import java.util.Map;
import org.springframework.stereotype.Component;

/** DocEngine hooks of the wave W2 Sales documents. */
public final class SdW2Hooks {
    private SdW2Hooks() {}

    @Component
    public static class CreditCaseHook implements DocHook {
        private final SdW2Service w2;
        public CreditCaseHook(SdW2Service w2) { this.w2 = w2; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdW2.CREDIT_CASE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w2.creditCaseSave(d, creating); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return w2.creditCaseDecide(d, action, p, by); }
    }

    @Component
    public static class CommissionHook implements DocHook {
        private final SdW2Service w2;
        public CommissionHook(SdW2Service w2) { this.w2 = w2; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdW2.COMMISSION_STMT; }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return w2.commissionDecide(d, action, p, by); }
    }

    @Component
    public static class RebateHook implements DocHook {
        private final SdW2Service w2;
        public RebateHook(SdW2Service w2) { this.w2 = w2; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdW2.REBATE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w2.rebateSave(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return "settle".equals(action) ? w2.rebateSettle(d, p, by) : d; }
    }

    @Component
    public static class RealisationHook implements DocHook {
        private final SdW2Service w2;
        public RealisationHook(SdW2Service w2) { this.w2 = w2; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdW2.REALISATION; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w2.realisationSave(d, creating); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return w2.realisationRecord(d, action, p); }
    }

    @Component
    public static class ScheduleHook implements DocHook {
        private final SdW2Service w2;
        public ScheduleHook(SdW2Service w2) { this.w2 = w2; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdW2.SCHEDULE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w2.scheduleSave(d, creating); }
    }
}
