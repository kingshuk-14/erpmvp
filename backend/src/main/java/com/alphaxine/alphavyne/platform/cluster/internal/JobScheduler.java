package com.alphaxine.alphavyne.platform.cluster.internal;

import com.alphaxine.alphavyne.platform.cluster.api.ClusterLock;
import com.alphaxine.alphavyne.platform.cluster.api.JobControl;
import com.alphaxine.alphavyne.platform.cluster.api.JobRunListener;
import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Runs {@link ScheduledJob}s on a timer in every replica; {@link ClusterLock} makes sure only one replica executes a given job at a time.
 * Off unless alphavyne.jobs.enabled=true (the harness and tests call {@link #tick} directly). Stops on shutdown (AutoCloseable).
 */
@Component
@Order(100)
public class JobScheduler implements ApplicationRunner, AutoCloseable, JobControl {
    private static final Logger log = LoggerFactory.getLogger(JobScheduler.class);
    public enum Outcome { RAN, SKIPPED_OTHER_REPLICA, FAILED, NOT_ENABLED }

    private final ClusterLock lock;
    private final Map<String, ScheduledJob> jobs = new LinkedHashMap<>();
    private final boolean enabled;
    private final Set<String> names;
    private final List<JobRunListener> listeners;
    private ScheduledExecutorService pool;

    public JobScheduler(ClusterLock lock, List<ScheduledJob> all, @Value("${alphavyne.jobs.enabled:false}") boolean enabled,
                        @Value("${alphavyne.jobs.names:outbox-dispatch}") String names, List<JobRunListener> listeners) {
        this.lock = lock; this.enabled = enabled; this.listeners = listeners;
        for (ScheduledJob j : all) jobs.put(j.name(), j);
        this.names = Arrays.stream(names.split(",")).map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    }

    public List<String> jobNames() { return new ArrayList<>(jobs.keySet()); }

    /** Runs one job now through the cluster lock (also what the timer does). */
    public Outcome tick(String name) { return tick(name, false); }

    Outcome tick(String name, boolean manual) {
        ScheduledJob j = jobs.get(name);
        if (j == null) throw new IllegalArgumentException("No such job: " + name);
        Instant start = Instant.now();
        Outcome out;
        String error = null;
        try { out = lock.runExclusive(name, j::run) ? Outcome.RAN : Outcome.SKIPPED_OTHER_REPLICA; }
        catch (RuntimeException e) { log.error("Job {} failed: {}", name, e.toString()); out = Outcome.FAILED; error = e.toString(); }
        for (JobRunListener l : listeners) {
            try { l.finished(name, out.name(), manual, start, Instant.now(), error); }
            catch (RuntimeException e) { log.warn("Job run listener failed for {}: {}", name, e.toString()); }
        }
        return out;
    }

    @Override public List<JobInfo> jobs() {
        List<JobInfo> out = new ArrayList<>();
        for (ScheduledJob j : jobs.values()) out.add(new JobInfo(j.name(), j.interval().toSeconds(), enabled && names.contains(j.name())));
        return out;
    }

    @Override public String runNow(String name) { return tick(name, true).name(); }

    @Override
    public synchronized void run(ApplicationArguments args) {
        if (!enabled || pool != null) return;
        for (ScheduledJob j : jobs.values()) {
            String problem = names.contains(j.name()) ? j.startupProblem() : null;
            if (problem != null) throw new IllegalStateException("Refusing to schedule job '" + j.name() + "': " + problem);
        }
        pool = Executors.newScheduledThreadPool(Math.max(1, Math.min(4, jobs.size())), r -> { Thread t = new Thread(r, "avb-job"); t.setDaemon(true); return t; });
        for (ScheduledJob j : jobs.values()) {
            if (!names.contains(j.name())) continue;
            long ms = Math.max(1000, j.interval().toMillis());
            long jitter = (long) (Math.random() * Math.min(ms, 5000));
            pool.scheduleWithFixedDelay(() -> tick(j.name()), ms + jitter, ms, TimeUnit.MILLISECONDS);
            log.info("Job {} scheduled every {} ms", j.name(), ms);
        }
    }

    @Override
    public synchronized void close() {
        if (pool != null) { pool.shutdown(); try { pool.awaitTermination(20, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } pool = null; }
    }
}
