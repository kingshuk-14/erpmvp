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
        public EquipmentHook(MaintenanceService s, DigitalTwinService twins) { this.s = s; this.twins = twins; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.EQUIPMENT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { twins.validateTwinId(d.number(), Data.str(d.data(), "twinId")); return s.equipmentBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.equipmentTransition(d, a, p); }
    }

    @Component
    public static class PlanHook implements DocHook {
        private final MaintenanceService s;
        public PlanHook(MaintenanceService s) { this.s = s; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.PLAN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.planBeforeSave(d); }
    }

    @Component
    public static class NotificationHook implements DocHook {
        private final MaintenanceService s;
        public NotificationHook(MaintenanceService s) { this.s = s; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.NOTIFICATION; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.notificationBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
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
        public OrderHook(MaintenanceService s) { this.s = s; }
        @Override public String module() { return "pm"; }
        @Override public String kind() { return PmDocTypes.ORDER; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.orderBeforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.orderTransition(d, a, p, by.username()); }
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
}
