package com.alphaxine.alphavyne.platform.ops.internal;

import com.alphaxine.alphavyne.platform.cluster.api.JobRunListener;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Receives every job attempt from the scheduler (PLATFORM-061, 064). One state row per job (last run, last success, counts) and a history row only for a FAILED run or a run started
 * by a person, so the table grows with problems, not with the clock. SKIPPED_OTHER_REPLICA is not recorded (the replica that ran the job records it).
 * Separate from {@link JobMonitorService}, which needs the scheduler itself (a bean cycle otherwise).
 */
@Service
public class JobRunRecorder implements JobRunListener {
    public static final String STATE = "JOBSTAT", RUN = "JOBRUN";
    private final RecordStores stores;

    public JobRunRecorder(RecordStores stores) { this.stores = stores; }

    private RecordStore store() { return stores.of("ops"); }

    @Override
    @Transactional
    public void finished(String job, String outcome, boolean manual, Instant startedAt, Instant endedAt, String error) {
        if ("SKIPPED_OTHER_REPLICA".equals(outcome) && !manual) return;
        Instant at = endedAt.truncatedTo(ChronoUnit.MICROS);
        Doc cur = store().getOrCreateForUpdate(new Doc(0, STATE, job, null, "ACTIVE", null, null, null, 0, Data.mapOf("runs", 0L, "failures", 0L), "system", at, "system", at, 0));
        Map<String, Object> d = new LinkedHashMap<>(cur.data());
        boolean failed = "FAILED".equals(outcome);
        if ("RAN".equals(outcome) || failed) d.put("runs", Data.lng(d, "runs") + 1);
        if (failed) d.put("failures", Data.lng(d, "failures") + 1);
        if ("RAN".equals(outcome)) { d.put("lastSuccessAt", endedAt.toString()); d.remove("lastError"); }
        if (failed) d.put("lastError", clip(error));
        d.put("lastRunAt", endedAt.toString()); d.put("lastOutcome", outcome); d.put("lastDurationMs", Duration.between(startedAt, endedAt).toMillis());
        store().update(new Doc(cur.id(), STATE, job, null, "ACTIVE", null, null, null, 0, d, cur.createdBy(), cur.createdAt(), "system", at, cur.version()));
        if (failed || manual) {
            Map<String, Object> r = Data.mapOf("job", job, "outcome", outcome, "manual", manual, "startedAt", startedAt.toString(), "endedAt", endedAt.toString(), "durationMs", Duration.between(startedAt, endedAt).toMillis());
            if (error != null) r.put("error", clip(error));
            store().insert(new Doc(0, RUN, UUID.randomUUID().toString(), null, outcome, null, null, null, 0, r, "system", at, "system", at, 0));
        }
    }

    private static String clip(String s) { return s == null ? "" : s.length() > 500 ? s.substring(0, 500) : s; }
}
