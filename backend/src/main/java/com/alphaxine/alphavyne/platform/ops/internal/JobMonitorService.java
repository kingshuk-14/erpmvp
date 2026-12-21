package com.alphaxine.alphavyne.platform.ops.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.cluster.api.JobControl;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Job monitoring view (PLATFORM-061, 064): the scheduled jobs with their recorded state and history; "run now" goes through the same cluster lock as the timer. */
@Service
public class JobMonitorService {
    private static final String STATE = JobRunRecorder.STATE, RUN = JobRunRecorder.RUN;
    private final RecordStores stores;
    private final JobControl control;
    private final AuditLog audit;
    private final ConfigApi config;
    private final Clock clock;

    public JobMonitorService(RecordStores stores, JobControl control, AuditLog audit, ConfigApi config, Clock clock) {
        this.stores = stores; this.control = control; this.audit = audit; this.config = config; this.clock = clock;
    }

    private RecordStore store() { return stores.of("ops"); }


    public record JobView(String name, long intervalSeconds, boolean scheduled, String lastRunAt, String lastOutcome, String lastError, String lastSuccessAt, long runs, long failures, boolean stale) {}

    @Transactional(readOnly = true)
    public List<JobView> jobs() {
        long factor = config.number(OpsConfigKeys.STALE_INTERVALS, null);
        Instant now = Instant.now(clock);
        List<JobView> out = new ArrayList<>();
        for (JobControl.JobInfo j : control.jobs()) {
            Map<String, Object> d = store().find(STATE, j.name()).map(Doc::data).orElse(Map.of());
            String last = Data.str(d, "lastRunAt");
            boolean stale = j.scheduled() && factor > 0 && (last == null ? false : Duration.between(Instant.parse(last), now).getSeconds() > j.intervalSeconds() * factor);
            out.add(new JobView(j.name(), j.intervalSeconds(), j.scheduled(), last, Data.str(d, "lastOutcome"), Data.str(d, "lastError"), Data.str(d, "lastSuccessAt"), Data.lng(d, "runs"), Data.lng(d, "failures"), stale));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> runs(String job, int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(RUN).limit(Math.max(1, Math.min(limit, 500))))) {
            if (job == null || job.isBlank() || job.equals(Data.str(d.data(), "job"))) out.add(d.data());
        }
        return out;
    }

    /** A person starts a job now. The run itself is recorded by the scheduler callback; this adds the audit entry. */
    public String runNow(String name, Principal by) {
        if (control.jobs().stream().noneMatch(j -> j.name().equals(name))) throw new PlatformException.NotFound("No scheduled job named " + name + ".");
        audit.record(AuditEvent.of(by.username(), "ops", "JOB_RUN_NOW", "job", name));
        return control.runNow(name);
    }
}
