package com.alphaxine.alphavyne.platform.ops.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class OpsConfigKeys implements ConfigKeyProvider {
    public static final String STALE_INTERVALS = "ops.jobs.stale_after_intervals", LOG_ENABLED = "ops.log.enabled", LOG_DAYS = "ops.log.retention_days", DENIAL_DAYS = "ops.denial.retention_days",
            JOBRUN_DAYS = "ops.jobrun.retention_days", METRICS = "ops.metrics.business_enabled", SLOW_MS = "ops.slow_query.threshold_ms", RATE_SHARED = "ops.ratelimit.shared_enabled";

    @Override public List<ConfigKeySpec> keys() {
        return List.of(new ConfigKeySpec(STALE_INTERVALS, ValueType.NUMBER, "System page: a job that the timer runs on this installation is shown as STALE when it has not run for this many of its own intervals (0 = never flag). A flag for the operator, it changes no behaviour", 5L),
                new ConfigKeySpec(LOG_ENABLED, ValueType.BOOLEAN, "Application log (Admin Console > System > Log): keep log lines, grouped server errors (HTTP 500) and refusals (HTTP 403) in the database for the administrator. Off: nothing is recorded and every module behaves as before", false),
                new ConfigKeySpec(LOG_DAYS, ValueType.NUMBER, "Retention of application log lines and grouped errors in days (0 = keep for ever). Only the retention run deletes, and only when privacy.retention.enabled is on", 30L),
                new ConfigKeySpec(DENIAL_DAYS, ValueType.NUMBER, "Retention of recorded refusals (who was denied which permission) in days (0 = keep for ever)", 30L),
                new ConfigKeySpec(JOBRUN_DAYS, ValueType.NUMBER, "Retention of the job history (failed and manual runs) in days (0 = keep for ever)", 180L),
                new ConfigKeySpec(METRICS, ValueType.BOOLEAN, "Publish the health indicators of the System page as Prometheus gauges (alphavyne.indicator, alphavyne.indicators, alphavyne.jobs.*) on the management port. Off: the gauges report NaN", false),
                new ConfigKeySpec(SLOW_MS, ValueType.NUMBER, "Record a database read that takes at least this many milliseconds in the application log as a slow statement (0 = off; needs ops.log.enabled). The statement text, never its parameters", 0L),
                new ConfigKeySpec(RATE_SHARED, ValueType.BOOLEAN, "Count the hits of the public-endpoint rate limits (customer portal and others that use the common limiter) in the database so that the limit holds across several nodes. Off: each node counts for itself. If the database cannot be reached the hit is refused (fail closed)", false));
    }
}
