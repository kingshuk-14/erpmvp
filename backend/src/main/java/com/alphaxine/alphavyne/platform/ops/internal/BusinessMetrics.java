package com.alphaxine.alphavyne.platform.ops.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator.Indicator;
import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator.Severity;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Business metrics for Prometheus (PLATFORM-067): the indicators of the System page (outbox backlog, failed mail, locked users, notification backlog, number ranges nearly used up...)
 * and the state of the scheduled jobs as gauges. Needs no external service: the application only publishes values on the management port, whoever scrapes them decides what to alert on
 * (rules: deploy/prometheus/alphavyne-alerts.yml). Off until ops.metrics.business_enabled (the gauges then report NaN). Values come from a cache of at most 30 seconds so that a scrape
 * does not query the database for every gauge; a source that fails reports NaN, never an exception.
 */
@Component
public class BusinessMetrics implements MeterBinder {
    public static final String INDICATOR = "alphavyne.indicator", SEVERITY = "alphavyne.indicator.severity", STATUS = "alphavyne.system.status", FAILED = "alphavyne.jobs.failed",
            STALE = "alphavyne.jobs.stale", CRITICAL = "alphavyne.indicators.critical", WARNING = "alphavyne.indicators.warning";
    static final long TTL_MS = 30_000;
    private final SystemService system;
    private final ConfigApi config;
    private final Clock clock;
    private final Set<String> registered = new HashSet<>();
    private MeterRegistry registry;
    private long loadedAt = Long.MIN_VALUE;
    private List<Indicator> indicators = List.of();
    private double failed = Double.NaN, stale = Double.NaN, status = Double.NaN;

    public BusinessMetrics(SystemService system, ConfigApi config, Clock clock) { this.system = system; this.config = config; this.clock = clock; }

    @Override
    public synchronized void bindTo(MeterRegistry registry) {
        this.registry = registry;
        Gauge.builder(STATUS, () -> value(() -> status)).description("Worst indicator: 0 OK, 1 WARNING, 2 CRITICAL").strongReference(true).register(registry);
        Gauge.builder(FAILED, () -> value(() -> failed)).description("Scheduled jobs whose last run failed").strongReference(true).register(registry);
        Gauge.builder(STALE, () -> value(() -> stale)).description("Scheduled jobs that have not run for a long time").strongReference(true).register(registry);
        Gauge.builder(CRITICAL, () -> value(() -> count(Severity.CRITICAL))).description("Indicators in state CRITICAL").strongReference(true).register(registry);
        Gauge.builder(WARNING, () -> value(() -> count(Severity.WARNING))).description("Indicators in state WARNING").strongReference(true).register(registry);
        try { refresh(true); } catch (RuntimeException ignored) { /* the database may not be ready at start-up; keys are registered on the first scrape that works */ }
    }

    boolean on() { try { return config.bool(OpsConfigKeys.METRICS, "*"); } catch (RuntimeException e) { return false; } }

    private double value(java.util.function.DoubleSupplier s) {
        if (!on()) return Double.NaN;
        try { refresh(false); return s.getAsDouble(); } catch (RuntimeException e) { return Double.NaN; }
    }

    private double count(Severity sv) { return indicators.stream().filter(i -> i.severity() == sv).count(); }

    @SuppressWarnings("unchecked")
    private synchronized void refresh(boolean force) {
        long now = clock.millis();
        if (!force && now - loadedAt < TTL_MS) return;
        Map<String, Object> o = system.overview();
        List<Indicator> list = new ArrayList<>((List<Indicator>) o.get("indicators"));
        List<com.alphaxine.alphavyne.platform.ops.internal.JobMonitorService.JobView> jobs = (List<JobMonitorService.JobView>) o.get("jobs");
        indicators = list; loadedAt = now;
        failed = jobs.stream().filter(j -> "FAILED".equals(j.lastOutcome())).count();
        stale = jobs.stream().filter(JobMonitorService.JobView::stale).count();
        status = Severity.valueOf(String.valueOf(o.get("status"))).ordinal();
        if (registry == null) return;
        for (Indicator i : list) {
            if (i.key().startsWith("ops.job.") || !registered.add(i.key())) continue;   // job states are the fixed gauges above; a key gets its gauge once
            String key = i.key();
            Gauge.builder(INDICATOR, () -> value(() -> indicators.stream().filter(x -> x.key().equals(key)).mapToDouble(x -> x.value()).findFirst().orElse(Double.NaN))).tag("key", key).description(i.label()).strongReference(true).register(registry);
            Gauge.builder(SEVERITY, () -> value(() -> indicators.stream().filter(x -> x.key().equals(key)).mapToDouble(x -> x.severity().ordinal()).findFirst().orElse(Double.NaN))).tag("key", key).description("0 OK, 1 WARNING, 2 CRITICAL").strongReference(true).register(registry);
        }
    }
}
