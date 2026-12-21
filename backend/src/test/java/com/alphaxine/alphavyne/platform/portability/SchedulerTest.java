package com.alphaxine.alphavyne.platform.portability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.app.DatabaseMigrations;
import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.cluster.internal.JobScheduler;
import com.alphaxine.alphavyne.platform.cluster.internal.JobScheduler.Outcome;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryClusterLock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Job scheduling across replicas with a single-JVM lock (the real PostgreSQL advisory-lock test is db-tests/cluster-lock.sh), and the migration modes. */
class SchedulerTest {
    static ScheduledJob job(String name, Runnable r) {
        return new ScheduledJob() { public String name() { return name; } public Duration interval() { return Duration.ofSeconds(1); } public void run() { r.run(); } };
    }

    @Test void onlyOneReplicaRunsAJobAtATime() throws Exception {
        var lock = new InMemoryClusterLock();                       // both replicas share the "database"
        CountDownLatch inside = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger runs = new AtomicInteger();
        ScheduledJob slow = job("slow", () -> { runs.incrementAndGet(); inside.countDown(); try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
        JobScheduler replicaA = new JobScheduler(lock, List.of(slow), false, "slow", List.of()), replicaB = new JobScheduler(lock, List.of(slow), false, "slow", List.of());
        Outcome[] a = new Outcome[1];
        Thread t = new Thread(() -> a[0] = replicaA.tick("slow"));
        t.start();
        assertTrue(inside.await(5, TimeUnit.SECONDS));
        assertEquals(Outcome.SKIPPED_OTHER_REPLICA, replicaB.tick("slow"), "replica B finds the lock taken");
        release.countDown(); t.join();
        assertEquals(Outcome.RAN, a[0]);
        assertEquals(Outcome.RAN, replicaB.tick("slow"), "the lock is free again");
        assertEquals(2, runs.get());
    }

    @Test void aFailingJobIsReportedAndReleasesTheLock() {
        var lock = new InMemoryClusterLock();
        JobScheduler s = new JobScheduler(lock, List.of(job("bad", () -> { throw new IllegalStateException("boom"); }), job("ok", () -> {})), false, "bad,ok", List.of());
        assertEquals(Outcome.FAILED, s.tick("bad"));
        assertEquals(Outcome.FAILED, s.tick("bad"), "not stuck locked");
        assertEquals(Outcome.RAN, s.tick("ok"));
        assertThrows(IllegalArgumentException.class, () -> s.tick("nope"));
        assertEquals(List.of("bad", "ok"), s.jobNames());
    }

    @Test void timerRunsOnlyEnabledNamedJobsAndStopsOnClose() throws Exception {
        AtomicInteger on = new AtomicInteger(), off = new AtomicInteger();
        ScheduledJob fast = new ScheduledJob() { public String name() { return "on"; } public Duration interval() { return Duration.ofMillis(10); } public void run() { on.incrementAndGet(); } };
        ScheduledJob other = new ScheduledJob() { public String name() { return "off"; } public Duration interval() { return Duration.ofMillis(10); } public void run() { off.incrementAndGet(); } };
        JobScheduler disabled = new JobScheduler(new InMemoryClusterLock(), List.of(fast), false, "on", List.of());
        disabled.run(null);
        Thread.sleep(1300);
        assertEquals(0, on.get(), "alphavyne.jobs.enabled=false: no timer");
        JobScheduler s = new JobScheduler(new InMemoryClusterLock(), List.of(fast, other), true, " on ", List.of());
        s.run(null);
        long end = System.currentTimeMillis() + 8000;
        while (on.get() == 0 && System.currentTimeMillis() < end) Thread.sleep(50);
        s.close();
        int n = on.get();
        assertTrue(n >= 1, "the listed job ran on the timer");
        assertEquals(0, off.get(), "a job not listed in alphavyne.jobs.names never runs");
        Thread.sleep(1200);
        assertEquals(n, on.get(), "no run after close");
    }

    @Test void aListedJobWithAStartupProblemStopsTheSchedulerAndAnUnlistedOneDoesNot() {
        ScheduledJob bad = new ScheduledJob() { public String name() { return "bad"; } public Duration interval() { return Duration.ofSeconds(1); } public void run() { }
            public String startupProblem() { return "not scoped"; } };
        IllegalStateException e = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> new JobScheduler(new InMemoryClusterLock(), List.of(bad), true, "bad", List.of()).run(null));
        assertTrue(e.getMessage().contains("bad") && e.getMessage().contains("not scoped"), e.getMessage());
        new JobScheduler(new InMemoryClusterLock(), List.of(bad), true, "outbox-dispatch", List.of()).run(null);   // not listed: fine
        new JobScheduler(new InMemoryClusterLock(), List.of(bad), false, "bad", List.of()).run(null);              // jobs disabled: nothing is scheduled
    }

    /** WP-12 item 7: only outbox-dispatch is on by default; the three optional sourcing/materials jobs are off and mm-reorder has no scope by default. */
    @Test void onlyTheOutboxJobIsOnByDefault() throws Exception {
        String yml = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/application.yml"));
        assertTrue(yml.contains("names: ${JOBS_NAMES:outbox-dispatch} "), "default job list");
        for (String optional : List.of("src-risk-refresh", "src-scorecards", "mm-reorder")) assertTrue(!yml.contains("${JOBS_NAMES:outbox-dispatch," + optional), optional);
        assertTrue(yml.contains("plant: ${MM_REORDER_PLANT:}") && yml.contains("company-code: ${MM_REORDER_COMPANY_CODE:}"), "no default scope for mm-reorder");
        for (String f : List.of("docker-compose.onprem.yml", "deploy/helm/alphavyne/values.yaml")) {
            String t = java.nio.file.Files.readString(java.nio.file.Path.of("..", f));
            assertTrue(!t.matches("(?s).*JOBS_NAMES:-[^}]*(src-risk-refresh|src-scorecards|mm-reorder).*"), f);
            assertTrue(!t.matches("(?s).*names: \"[^\"]*(src-risk-refresh|src-scorecards|mm-reorder)[^\"]*\".*"), f + " enables an optional job");
        }
    }

    @Test void migrationModes() {
        assertEquals(DatabaseMigrations.Mode.ON_START, DatabaseMigrations.Mode.parse(""));
        assertEquals(DatabaseMigrations.Mode.ON_START, DatabaseMigrations.Mode.parse("on-start"));
        assertEquals(DatabaseMigrations.Mode.SKIP, DatabaseMigrations.Mode.parse(" SKIP "));
        assertEquals(DatabaseMigrations.Mode.ONLY, DatabaseMigrations.Mode.parse("only"));
        assertThrows(IllegalArgumentException.class, () -> DatabaseMigrations.Mode.parse("sometimes"));
    }
}
