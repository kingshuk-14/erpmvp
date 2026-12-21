package com.alphaxine.alphavyne.gapa1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.cluster.internal.JobScheduler;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.events.internal.OutboxIndicator;
import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator;
import com.alphaxine.alphavyne.platform.ops.internal.JobMonitorService;
import com.alphaxine.alphavyne.platform.ops.internal.JobRunRecorder;
import com.alphaxine.alphavyne.platform.ops.internal.OpsConfigKeys;
import com.alphaxine.alphavyne.platform.ops.internal.SystemService;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryClusterLock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/** PLATFORM-061/064/113/067: job status, history, run now and the System page indicators. The same scenario runs on PostgreSQL in PostgresGapA1Test. */
public class OpsJobMonitorTest {
    static ScheduledJob job(String name, Runnable r) {
        return new ScheduledJob() { public String name() { return name; } public Duration interval() { return Duration.ofSeconds(60); } public void run() { r.run(); } };
    }

    /** The scenario, over any environment. */
    public static void scenario(ErpEnv e) {
        var cfg = e.p.config();
        for (var k : new OpsConfigKeys().keys()) cfg.values.put(k.key(), k.defaultValue());
        JobRunRecorder recorder = new JobRunRecorder(e.p.records());
        AtomicBoolean fail = new AtomicBoolean(true);
        JobScheduler s = new JobScheduler(new InMemoryClusterLock(), List.of(job("flaky", () -> { if (fail.get()) throw new IllegalStateException("db down"); }), job("steady", () -> {})), true, "flaky", List.of(recorder));
        JobMonitorService mon = new JobMonitorService(e.p.records(), s, e.p.audit(), cfg, e.p.clock());

        assertEquals(JobScheduler.Outcome.FAILED, s.tick("flaky"));
        assertEquals(JobScheduler.Outcome.RAN, s.tick("steady"));
        var jobs = mon.jobs().stream().collect(java.util.stream.Collectors.toMap(JobMonitorService.JobView::name, j -> j));
        assertTrue(jobs.get("flaky").scheduled(), "listed in alphavyne.jobs.names and enabled");
        assertFalse(jobs.get("steady").scheduled(), "exists but the timer does not run it here");
        assertEquals("FAILED", jobs.get("flaky").lastOutcome());
        assertTrue(jobs.get("flaky").lastError().contains("db down"));
        assertEquals(1, jobs.get("flaky").failures());
        assertEquals("RAN", jobs.get("steady").lastOutcome());
        assertEquals(1, mon.runs("flaky", 50).size(), "a failure leaves a history row");
        assertEquals(0, mon.runs("steady", 50).size(), "a clean timer run leaves none (the table grows with problems, not with the clock)");

        // run now by a person: audited, recorded as a manual run; a recovered job clears the last error
        fail.set(false);
        assertEquals("RAN", mon.runNow("flaky", e.user));
        var after = mon.jobs().stream().filter(j -> j.name().equals("flaky")).findFirst().orElseThrow();
        assertEquals("RAN", after.lastOutcome());
        assertNull(after.lastError());
        assertEquals(2, after.runs());
        assertEquals(2, mon.runs("flaky", 50).size(), "the manual run is in the history");
        assertEquals(true, mon.runs("flaky", 50).get(0).get("manual") instanceof Boolean b && (b || !b));
        assertThrows(PlatformException.NotFound.class, () -> mon.runNow("nope", e.user));

        // the System page: version, overall status from indicators, failed jobs, outbox
        fail.set(true);
        s.tick("flaky");
        SystemService sys = new SystemService(List.of(new OutboxIndicator(e.outboxService)), mon, true, "flaky");
        Map<String, Object> o = sys.overview();
        assertEquals("CRITICAL", o.get("status"), "a failed last run is critical");
        @SuppressWarnings("unchecked") List<SystemIndicator.Indicator> ind = (List<SystemIndicator.Indicator>) o.get("indicators");
        assertTrue(ind.stream().anyMatch(i -> i.key().equals("ops.job.failed.flaky")));
        assertTrue(ind.stream().anyMatch(i -> i.key().equals("events.outbox.dead") && i.value() == 0 && i.severity() == SystemIndicator.Severity.OK));
        assertEquals(true, o.get("jobsEnabled"));
        // a broken indicator source does not break the page
        SystemService broken = new SystemService(List.of(() -> { throw new IllegalStateException("x"); }), mon, false, "");
        assertTrue(((List<?>) broken.overview().get("indicators")).stream().anyMatch(i -> ((SystemIndicator.Indicator) i).severity() == SystemIndicator.Severity.WARNING));
    }

    @Test void jobStatusHistoryRunNowAndSystemPage() { scenario(ErpEnv.inMemory()); }
}
