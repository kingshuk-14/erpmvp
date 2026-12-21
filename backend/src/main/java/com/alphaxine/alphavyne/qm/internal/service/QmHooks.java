package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

public final class QmHooks {
    private QmHooks() {}

    @Component
    public static class PlanHook implements DocHook {
        private final QualityService s;
        public PlanHook(QualityService s) { this.s = s; }
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.PLAN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.planBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "activate".equals(a) ? s.activatePlan(d, by.username()) : d; }
    }

    @Component
    public static class LotHook implements DocHook {
        private final QualityService s;
        private final CalibrationService calibration;
        public LotHook(QualityService s, CalibrationService calibration) { this.s = s; this.calibration = calibration; }
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.LOT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.lotBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if ("record".equals(a) && Data.str(p, "instrument") != null) calibration.requireUsable(Data.str(p, "instrument"));
            return s.lotTransition(d, a, p, by.username());
        }
    }

    @Component
    public static class CalHook implements DocHook {
        private final CalibrationService s;
        public CalHook(CalibrationService s) { this.s = s; }
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.CALREC; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return creating ? s.beforeSave(d, by.username()) : d; }
    }

    @Component
    public static class CertHook implements DocHook {
        private final CertificateService s;
        public CertHook(CertificateService s) { this.s = s; }
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.CERT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            Map<String, Object> m = new LinkedHashMap<>(d.data());
            m.put("reason", Data.str(p, "reason")); m.put("revokedBy", by.username());
            return d.withData(m);
        }
    }

    @Component
    public static class SpcParamHook implements DocHook {
        private final SpcService s;
        public SpcParamHook(SpcService s) { this.s = s; }
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.SPCPARAM; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.paramBeforeSave(d); }
    }

    @Component
    public static class SpcSampleHook implements DocHook {
        private final SpcService s;
        public SpcSampleHook(SpcService s) { this.s = s; }
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.SPCSAMPLE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.sampleBeforeSave(d); }
    }

    @Component
    public static class NcrHook implements DocHook {
        private final QmW4Service w4;
        public NcrHook() { this.w4 = null; }
        @org.springframework.beans.factory.annotation.Autowired
        public NcrHook(QmW4Service w4) { this.w4 = w4; }
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.NCR; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w4 == null ? d : w4.ncrBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if (w4 != null && "close".equals(a)) w4.ncrCloseCheck(d);
            Map<String, Object> m = new LinkedHashMap<>(d.data());
            for (var e : p.entrySet()) if (e.getValue() != null) m.put(e.getKey(), e.getValue());
            m.put(a + "By", by.username());
            return d.withData(m);
        }
    }

    @Component
    public static class WarrantyHook implements DocHook {
        private final WarrantyService s;
        public WarrantyHook(WarrantyService s) { this.s = s; }
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.WARRANTY; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, p, by.username()); }
    }

    @Component
    public static class VisionHook implements DocHook {
        private final VisionService s;
        public VisionHook(VisionService s) { this.s = s; }
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.VISIONRESULT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d, by.username(), creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onReview(d, p, by.username()); }
    }

    /** Gap wave 4: defects recorded against an inspection lot (qm.defect.enabled). */
    @Component
    public static class DefectHook implements DocHook {
        private final QmW4Service s;
        public DefectHook(QmW4Service s) { this.s = s; }
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.DEFECT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.defectBeforeSave(d, by.username(), creating); }
    }

    /** Gap wave 4: items of a non-conformance report (qm.ncr.items_enabled). */
    @Component
    public static class NcrItemHook implements DocHook {
        private final QmW4Service s;
        public NcrItemHook(QmW4Service s) { this.s = s; }
        @Override public String module() { return "qm"; }
        @Override public String kind() { return QmDocTypes.NCRITEM; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.itemBeforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            Map<String, Object> m = new LinkedHashMap<>(d.data());
            for (var e : p.entrySet()) if (e.getValue() != null) m.put(e.getKey(), e.getValue());
            m.put(a + "By", by.username());
            return d.withData(m);
        }
    }
}
