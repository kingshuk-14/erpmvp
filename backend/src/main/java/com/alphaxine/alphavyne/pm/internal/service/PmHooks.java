package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import java.util.Map;
import org.springframework.stereotype.Component;

public final class PmHooks {
    private PmHooks() {}

    @Component
    public static class EquipmentHook implements DocHook {
        private final MaintenanceService s;
        private final DigitalTwinService twins;
        private PmW4Service w4;
        public EquipmentHook(MaintenanceService s, DigitalTwinService twins) { this.s = s; this.twins = twins; }
        /** Wave W4 rules (extended master data, installation history); optional. */
        @org.springframework.beans.factory.annotation.Autowired(required = false)
        public void setW4(PmW4Service w4) { this.w4 = w4; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.EQUIPMENT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { twins.validateTwinId(d.number(), Data.str(d.data(), "twinId")); Doc x = s.equipmentBeforeSave(d); return w4 == null ? x : w4.equipmentSave(x); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return w4 != null && ("install".equals(a) || "dismantle".equals(a)) ? w4.equipmentTransition(d, a, p) : s.equipmentTransition(d, a, p); }
        @Override public boolean visible(Doc d, Principal by) { return true; }
    }

    @Component
    public static class PlanHook implements DocHook {
        private final MaintenanceService s;
        private PmW4Service w4;
        public PlanHook(MaintenanceService s) { this.s = s; }
        @org.springframework.beans.factory.annotation.Autowired(required = false)
        public void setW4(PmW4Service w4) { this.w4 = w4; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.PLAN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { Doc x = s.planBeforeSave(d); return w4 == null ? x : w4.planSave(x); }
        @Override public boolean visible(Doc d, Principal by) { return w4 == null || w4.visible(d, by); }
    }

    @Component
    public static class NotificationHook implements DocHook {
        private final MaintenanceService s;
        private PmW4Service w4;
        public NotificationHook(MaintenanceService s) { this.s = s; }
        @org.springframework.beans.factory.annotation.Autowired(required = false)
        public void setW4(PmW4Service w4) { this.w4 = w4; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.NOTIFICATION; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { Doc x = s.notificationBeforeSave(d); return w4 == null ? x : w4.notificationSave(x, creating); }
        @Override public boolean visible(Doc d, Principal by) { return w4 == null || w4.visible(d, by); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if (w4 != null) { Doc x = w4.notificationTransition(d, a, p); if (x != null) return x.put(a + "By", by.username()); }
            Doc out = d;
            for (var e : p.entrySet()) if (e.getValue() != null) out = out.put(e.getKey(), e.getValue());
            return out.put(a + "By", by.username());
        }
    }

    @Component
    public static class StatInspectionHook implements DocHook {
        private final ComplianceService s;
        public StatInspectionHook(ComplianceService s) { this.s = s; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.STATINSPECTION; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
    }

    @Component
    public static class OrderHook implements DocHook {
        private final MaintenanceService s;
        private PmW4Service w4;
        public OrderHook(MaintenanceService s) { this.s = s; }
        @org.springframework.beans.factory.annotation.Autowired(required = false)
        public void setW4(PmW4Service w4) { this.w4 = w4; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.ORDER; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { Doc x = w4 == null ? d : w4.orderSave(d, creating); return s.orderBeforeSave(x, creating); }
        @Override public boolean visible(Doc d, Principal by) { return w4 == null || w4.visible(d, by); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return w4 == null ? s.orderTransition(d, a, p, by.username()) : w4.orderTransition(d, a, p, by.username(), (act, pp) -> s.orderTransition(d, act, pp, by.username())); }
    }

    @Component
    public static class SensorProfileHook implements DocHook {
        private final PredictiveService s;
        public SensorProfileHook(PredictiveService s) { this.s = s; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.SENSORPROFILE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.profileBeforeSave(d); }
    }

    /** Readings arrive only through the ingestion endpoint, which evaluates the rules; the document API refuses to create them. */
    @Component
    public static class SensorReadingHook implements DocHook {
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.SENSORREADING; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Sensor readings are pushed through the ingestion endpoint (POST /api/pm/sensors/readings), not entered as documents."); }
    }

    @Component
    public static class FuncLocHook implements DocHook {
        private final FunctionalLocationService s;
        public FuncLocHook(FunctionalLocationService s) { this.s = s; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.FUNCLOC; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
    }

    @Component
    public static class StrategyHook implements DocHook {
        private final PmPlanning s;
        public StrategyHook(PmPlanning s) { this.s = s; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.STRATEGY; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.strategyBeforeSave(d); }
    }

    /** Daily aggregates are written by the roll-up run only. */
    @Component
    public static class SensorAggHook implements DocHook {
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.SENSORAGG; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Daily aggregates are written by the sensor roll-up run, not entered by hand."); }
    }

    @Component
    public static class TaskListHook implements DocHook {
        private final PmW4Service s;
        public TaskListHook(PmW4Service s) { this.s = s; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return com.alphaxine.alphavyne.pm.api.PmW4.TASKLIST; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.taskListSave(d); }
    }

    @Component
    public static class EquipBomHook implements DocHook {
        private final PmW4Service s;
        public EquipBomHook(PmW4Service s) { this.s = s; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return com.alphaxine.alphavyne.pm.api.PmW4.EQUIPBOM; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.equipBomSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.equipBomTransition(d, a); }
    }

    @Component
    public static class MeasPointHook implements DocHook {
        private final PmW4Service s;
        public MeasPointHook(PmW4Service s) { this.s = s; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return com.alphaxine.alphavyne.pm.api.PmW4.MEASPOINT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.measPointSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.measPointTransition(d, a, p); }
    }

    @Component
    public static class MeasDocHook implements DocHook {
        private final PmW4Service s;
        public MeasDocHook(PmW4Service s) { this.s = s; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return com.alphaxine.alphavyne.pm.api.PmW4.MEASDOC; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.measDocSave(d, by); }
    }
}
