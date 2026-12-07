package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

/** The DocEngine hooks of the materials-management document types; the rules live in the services. */
public final class MmHooks {
    private MmHooks() {}

    @Component
    public static class SetupHook implements DocHook {
        private final StockService s;
        public SetupHook(StockService s) { this.s = s; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmDocTypes.MATPLANT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSaveSetup(d); }
    }

    @Component
    public static class PrHook implements DocHook {
        private final PurchaseRules s;
        public PrHook(PurchaseRules s) { this.s = s; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmDocTypes.PR; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSavePr(d); }
    }

    @Component
    public static class PoHook implements DocHook {
        private final PurchaseRules s;
        private final java.util.List<com.alphaxine.alphavyne.mm.api.PoReleaseGuard> guards;
        public PoHook(PurchaseRules s) { this(s, java.util.List.of()); }
        @org.springframework.beans.factory.annotation.Autowired
        public PoHook(PurchaseRules s, java.util.List<com.alphaxine.alphavyne.mm.api.PoReleaseGuard> guards) { this.s = s; this.guards = guards; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmDocTypes.PO; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSavePo(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            Doc out = s.onPoTransition(d, a);
            if (!"release".equals(a)) return out;
            java.util.List<String> warnings = new java.util.ArrayList<>();
            for (com.alphaxine.alphavyne.mm.api.PoReleaseGuard g : guards) warnings.addAll(g.check(out));
            if (warnings.isEmpty()) return out;
            Map<String, Object> m = new java.util.LinkedHashMap<>(out.data());
            m.put("vendorWarnings", warnings);
            return out.withData(m);
        }
    }

    @Component
    public static class GrHook implements DocHook {
        private final ReceivingService s;
        public GrHook(ReceivingService s) { this.s = s; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmDocTypes.GR; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }

    @Component
    public static class IvHook implements DocHook {
        private final InvoiceService s;
        public IvHook(InvoiceService s) { this.s = s; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmDocTypes.IV; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
    }

    @Component
    public static class MoveHook implements DocHook {
        private final MovementService s;
        public MoveHook(MovementService s) { this.s = s; }
        public MovementService service() { return s; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmDocTypes.MOVE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, by); }
    }

    @Component
    public static class StoHook implements DocHook {
        private final TransferOrderService s;
        public StoHook(TransferOrderService s) { this.s = s; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmDocTypes.STO; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, by); }
    }

    @Component
    public static class ResvHook implements DocHook {
        private final ReservationService s;
        public ResvHook(ReservationService s) { this.s = s; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmDocTypes.RESV; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
    }
}
