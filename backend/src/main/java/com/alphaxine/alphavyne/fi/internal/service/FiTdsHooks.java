package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** DocEngine hooks of the TDS documents. */
public final class FiTdsHooks {
    private FiTdsHooks() {}

    /** TDS entries are created by the cash application and the payment run only: a create through the generic API is refused, so no deduction can exist without its posting. */
    @Component
    public static class EntryHook implements DocHook {
        private final TdsReceivableService s;
        public EntryHook(TdsReceivableService s) { this.s = s; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiTds.TDSENTRY; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (creating) throw new PlatformException.Invalid("TDS entries are created by cash application of a receipt and by the payment run only; they cannot be typed in.");
            return d;
        }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) {
            return switch (action) {
                case "certificate" -> d.put("certificateRef", Data.str(p, "certificateRef"));
                case "match26as" -> d.withData(s.confirmMatch(d, Data.str(p, "row"), by));
                default -> d;
            };
        }
    }

    @Component
    public static class WriteoffHook implements DocHook {
        private final TdsWriteoffService s;
        public WriteoffHook(TdsWriteoffService s) { this.s = s; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiTds.TDSWRITEOFF; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return "post".equals(action) ? s.post(d, by) : d; }
    }

    /** Exceptions are raised by the engine; a person only resolves them (with the resolution text). */
    @Component
    public static class ExceptionHook implements DocHook {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiTds.TDSEXC; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (creating) throw new PlatformException.Invalid("TDS exceptions are raised by the system; they cannot be typed in.");
            return d;
        }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) {
            if (!"resolve".equals(action)) return d;
            Map<String, Object> m = new LinkedHashMap<>(d.data());
            m.put("resolution", Data.str(p, "resolution")); m.put("resolvedBy", by.username());
            return d.withData(m);
        }
    }

    /** A challan is typed in (the bank's serial and BSR code, as printed) and deposited; it maps to the entries it discharges and cannot exceed the open payable of its section and quarter. */
    @Component
    public static class ChallanHook implements DocHook {
        private final TdsPayableService s;
        public ChallanHook(TdsPayableService s) { this.s = s; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiTds.TDSCHALLAN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.challanBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return s.challanTransition(d, action, by); }
    }

    /** A vendor credit note linked to the invoice it cancels (A-725): typed by Finance, checked against the accounts-payable items; it only changes the TDS base of that invoice in the payment run. */
    @Component
    public static class CreditLinkHook implements DocHook {
        private final TdsPayableService s;
        public CreditLinkHook(TdsPayableService s) { this.s = s; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiTds.TDSCREDITLINK; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.creditLinkBeforeSave(d, creating); }
    }
}
