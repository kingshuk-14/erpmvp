package com.alphaxine.alphavyne.pp.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class PpConfigKeys implements ConfigKeyProvider {
    public static final String DEFAULT_HOURS = "pp.sched.default_hours_per_day", QUEUE_DAYS = "pp.sched.queue_days", SATURDAY_WORKING = "pp.sched.saturday_working", MRP_HORIZON_DAYS = "pp.mrp.horizon_days";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(DEFAULT_HOURS, ValueType.NUMBER, "Scheduling: hours per working day of a work centre that has none set (0 = 8)", 8L),
                new ConfigKeySpec(QUEUE_DAYS, ValueType.NUMBER, "Scheduling: working days of queue and transport between two operations", 0L),
                new ConfigKeySpec(SATURDAY_WORKING, ValueType.BOOLEAN, "Scheduling: Saturday is a working day (Sunday never is; holidays are reference data)", false),
                new ConfigKeySpec(MRP_HORIZON_DAYS, ValueType.NUMBER, "MRP: planning horizon in calendar days; demand needed later than this is left for a later run (0 = no limit)", 0L));
    }
}
