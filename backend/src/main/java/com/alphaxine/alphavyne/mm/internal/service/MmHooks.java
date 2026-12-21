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
        private MmW2Service w2;
        public SetupHook(StockService s) { this.s = s; }
        @org.springframework.beans.factory.annotation.Autowired(required = false)
        public void setW2(MmW2Service w2) { this.w2 = w2; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmDocTypes.MATPLANT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { Doc out = s.beforeSaveSetup(d); return w2 == null ? out : w2.matplantCheck(out); }
    }

    @Component
    public static class PrHook implements DocHook {
        private final PurchaseRules s;
        private final MmB2Rules b2;
        private final MmW1Service w1;
        public PrHook(PurchaseRules s) { this(s, null, null); }
        public PrHook(PurchaseRules s, MmB2Rules b2) { this(s, b2, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public PrHook(PurchaseRules s, MmB2Rules b2, MmW1Service w1) { this.s = s; this.b2 = b2; this.w1 = w1; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmDocTypes.PR; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            Doc out = s.beforeSavePr(d);
            if (b2 != null) { var e = b2.checkPr(out); if (!e.isEmpty()) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid(e); }
            if (w1 != null) { var e = w1.checkPr(out); if (!e.isEmpty()) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid(e); }
            return out;
        }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if (b2 != null && "approve".equals(a)) b2.checkAuthority(d, "PR", by);
            return d;
        }
    }

    @Component
    public static class PoHook implements DocHook {
        private final PurchaseRules s;
        private final java.util.List<com.alphaxine.alphavyne.mm.api.PoReleaseGuard> guards;
        private final MmB2Rules b2;
        private final MmW1Service w1;
        public PoHook(PurchaseRules s) { this(s, java.util.List.of(), null, null); }
        public PoHook(PurchaseRules s, java.util.List<com.alphaxine.alphavyne.mm.api.PoReleaseGuard> guards) { this(s, guards, null, null); }
        public PoHook(PurchaseRules s, java.util.List<com.alphaxine.alphavyne.mm.api.PoReleaseGuard> guards, MmB2Rules b2) { this(s, guards, b2, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public PoHook(PurchaseRules s, java.util.List<com.alphaxine.alphavyne.mm.api.PoReleaseGuard> guards, MmB2Rules b2, MmW1Service w1) { this.s = s; this.guards = guards; this.b2 = b2; this.w1 = w1; }
        private MmW2Service w2;

        /** Wave W2 order-unit conversion (MM-004); optional so that older constructions keep working. */
        @org.springframework.beans.factory.annotation.Autowired(required = false)
        public void setW2(MmW2Service w2) { this.w2 = w2; }
        private MmW3Service w3;

        /** Wave W3 outline agreement check (MM-037); optional so that older constructions keep working. */
        @org.springframework.beans.factory.annotation.Autowired(required = false)
        public void setW3(MmW3Service w3) { this.w3 = w3; }

        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmDocTypes.PO; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            Doc out = s.beforeSavePo(d, by);
            if (w2 != null) out = w2.poSave(out);
            if (w3 != null) { var oe = w3.checkPo(out); if (!oe.isEmpty()) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid(oe); }
            if (w1 != null) { var e = w1.checkPo(out); if (!e.isEmpty()) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid(e); }
            if (b2 == null) return out;
            out = b2.withTexts(out);
            var e = b2.checkPo(out);
            if (!e.isEmpty()) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid(e);
            return out;
        }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            Doc out = s.onPoTransition(d, a);
            if (!"release".equals(a)) return out;
            if (b2 != null) b2.checkAuthority(out, "PO", by);
            out = s.stampRelease(out, by);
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
        private final MmW1Service w1;
        public IvHook(InvoiceService s) { this(s, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public IvHook(InvoiceService s, MmW1Service w1) { this.s = s; this.w1 = w1; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmDocTypes.IV; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            Doc out = s.beforeSave(d);
            if (w1 != null) { var e = w1.checkInvoice(out); if (!e.isEmpty()) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid(e); }
            return out;
        }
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

    @Component
    public static class PoChangeHook implements DocHook {
        private final PoChangeService s;
        public PoChangeHook(PoChangeService s) { this.s = s; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return com.alphaxine.alphavyne.mm.api.MmA1Types.POCHANGE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, by); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by); }
        @Override public boolean routeThroughApproval(Doc d, String action, Principal by) { return s.needsApproval(d, action); }
    }

    @Component
    public static class B2DocHook implements DocHook {
        private final MmB2Docs s;
        public B2DocHook(MmB2Docs s) { this.s = s; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return "*"; }
        @Override public boolean handles(String k) { return k.equals(com.alphaxine.alphavyne.mm.api.MmB2Types.INVPLAN) || k.equals(com.alphaxine.alphavyne.mm.api.MmB2Types.POCONF) || k.equals(com.alphaxine.alphavyne.mm.api.MmB2Types.SES); }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            return switch (d.kind()) { case com.alphaxine.alphavyne.mm.api.MmB2Types.INVPLAN -> s.savePlan(d); case com.alphaxine.alphavyne.mm.api.MmB2Types.POCONF -> s.saveConfirmation(d); case com.alphaxine.alphavyne.mm.api.MmB2Types.SES -> s.saveEntry(d); default -> d; };
        }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            return switch (d.kind()) { case com.alphaxine.alphavyne.mm.api.MmB2Types.INVPLAN -> s.actPlan(d, a); case com.alphaxine.alphavyne.mm.api.MmB2Types.POCONF -> "confirm".equals(a) ? s.confirm(d, by) : d; case com.alphaxine.alphavyne.mm.api.MmB2Types.SES -> s.actEntry(d, a, p, by); default -> d; };
        }
    }
}
