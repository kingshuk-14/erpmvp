package com.alphaxine.alphavyne.pm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import com.alphaxine.alphavyne.pm.api.PmPermissions;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

@Configuration
public class PmModuleConfig {
    @Bean
    public ModuleDescriptor pmModuleTile() {
        return new ModuleDescriptor("pm", "Plant Maintenance (PM)", "Equipment hierarchy, preventive plans, breakdown notifications, maintenance orders with spares and labour, calibration, statutory inspections, reliability, cost per equipment", "/pm", PmPermissions.MODULE_ACCESS, 100);
    }

    @Component
    public static class Keys implements ConfigKeyProvider {
        public static final String AUTO_RESERVE = "pm.reservation.auto", CAL_WARN = "pm.calibration.warn_days", MTTR_BASIS = "pm.mttr.basis", CANDIDATE_FAILURES = "pm.reliability.candidate_failures", REQUIRE_CHECKLIST = "pm.order.require_checklist", REQUIRE_SIGNOFF = "pm.order.require_signoff", TWIN_PROVIDER = "pm.twin.provider", TWIN_STALE_HOURS = "pm.twin.stale_hours", SPARES_HORIZON_DAYS = "pm.spares.horizon_days", PREDICTIVE_PROVIDER = "pm.predictive.provider", PREDICTIVE_USE_MODEL = "pm.predictive.use_model", PREDICTIVE_ALERT_BP = "pm.predictive.probability_alert_bp", USAGE_WINDOW_DAYS = "pm.usage.window_days", SKIP_WEEKENDS = "pm.schedule.skip_weekends", SCHEDULE_HORIZON_DAYS = "pm.schedule.horizon_days", AUTO_ORDER = "pm.predictive.auto_order", AUTO_ORDER_LEVELS = "pm.predictive.auto_order_levels", ROLLUP_AFTER_DAYS = "pm.sensor.rollup_after_days";

        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(AUTO_RESERVE, ValueType.BOOLEAN, "Maintenance order: releasing an order reserves its spare parts in Materials (stock not already earmarked for other cost objects; any shortfall is shown on the order). Off = a planner reserves by hand", false),
                    new ConfigKeySpec(CAL_WARN, ValueType.NUMBER, "Calibration: an instrument is reported as due soon this many days before its due date", 14L),
                    new ConfigKeySpec(MTTR_BASIS, ValueType.STRING, "Reliability: repair time is ELAPSED (notification to completion) or LABOUR (confirmed minutes)", "ELAPSED"),
                    new ConfigKeySpec(CANDIDATE_FAILURES, ValueType.NUMBER, "Reliability: equipment with at least this many failures in the period is listed as a candidate for predictive maintenance", 3L),
                    new ConfigKeySpec(REQUIRE_CHECKLIST, ValueType.BOOLEAN, "Maintenance order: every checklist step must be ticked before the order can be completed", true),
                    new ConfigKeySpec(REQUIRE_SIGNOFF, ValueType.BOOLEAN, "Maintenance order: the work must be signed off before the order can be completed", false),
                    new ConfigKeySpec(PREDICTIVE_PROVIDER, ValueType.STRING, "Predictive maintenance: provider id of the failure-prediction model (STUB = built-in heuristic, not a trained model)", "STUB"),
                    new ConfigKeySpec(TWIN_PROVIDER, ValueType.STRING, "Digital twin: provider id (LOCAL = state built from the sensor readings held here; an external twin platform needs an adapter and approval A-321)", "LOCAL"),
                    new ConfigKeySpec(TWIN_STALE_HOURS, ValueType.NUMBER, "Digital twin: a twin whose newest reading is older than this many hours is stale", 24L),
                    new ConfigKeySpec(SPARES_HORIZON_DAYS, ValueType.NUMBER, "Spares: calendar-based maintenance plans falling due within this many days count towards the spare-parts requirement", 30L),
                    new ConfigKeySpec(PREDICTIVE_USE_MODEL, ValueType.BOOLEAN, "Predictive maintenance: score sensor series with the prediction provider (threshold and trend rules always run)", true),
                    new ConfigKeySpec(PREDICTIVE_ALERT_BP, ValueType.NUMBER, "Predictive maintenance: raise an alert when the provider's failure probability is at or above this, in basis points", 7000L),
                    new ConfigKeySpec(USAGE_WINDOW_DAYS, ValueType.NUMBER, "Preventive maintenance: the equipment's meter readings of this many days back give its usage rate, which forecasts when a meter-based plan falls due", 90L),
                    new ConfigKeySpec(SKIP_WEEKENDS, ValueType.BOOLEAN, "Preventive maintenance: a due date falling on Saturday or Sunday is planned for the next Monday", false),
                    new ConfigKeySpec(SCHEDULE_HORIZON_DAYS, ValueType.NUMBER, "Preventive maintenance: generating due orders also takes plans that fall due within this many days (calendar plans by date, meter plans by the usage forecast); 0 = only what is due now", 0L),
                    new ConfigKeySpec(AUTO_ORDER, ValueType.BOOLEAN, "Predictive maintenance: an alert raised by sensor ingestion at one of the levels below also opens a maintenance order, which a planner releases (off: the notification waits for a person)", false),
                    new ConfigKeySpec(AUTO_ORDER_LEVELS, ValueType.STRING_LIST, "Predictive maintenance: alert levels that open an order automatically (ALARM, WARN, TREND, PREDICTED)", List.of("ALARM")),
                    new ConfigKeySpec(ROLLUP_AFTER_DAYS, ValueType.NUMBER, "Sensor readings: readings older than this many days are rolled up into daily aggregates (lowest, highest, average, count) by the roll-up run; raw readings are kept", 30L));
        }
    }
}
