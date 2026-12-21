package com.alphaxine.alphavyne.platform.ops.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.cluster.api.JobControl;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.jobs.JobParameters;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Saved parameter sets (variants) of scheduled jobs (PLATFORM-062/105). A variant is only used when an administrator runs the job with it; the timer never uses one. */
@Service
public class JobVariantService {
    public static final String VARIANT = "JOBVARIANT";
    private static final java.util.regex.Pattern NAME = java.util.regex.Pattern.compile("[A-Za-z0-9_-]{1,40}");
    private final RecordStores stores;
    private final JobControl control;
    private final AuditLog audit;
    private final Clock clock;

    public JobVariantService(RecordStores stores, JobControl control, AuditLog audit, Clock clock) { this.stores = stores; this.control = control; this.audit = audit; this.clock = clock; }

    private RecordStore store() { return stores.of("ops"); }

    private static String number(String job, String name) { return job + "/" + name; }

    private void requireJob(String job) {
        if (control.jobs().stream().noneMatch(j -> j.name().equals(job))) throw new PlatformException.NotFound("No scheduled job named " + job + ".");
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> variants(String job) {
        requireJob(job);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(VARIANT).data("job", job).limit(500))) out.add(Data.mapOf("name", Data.str(d.data(), "name"), "params", d.data().get("params"), "updatedBy", d.updatedBy()));
        return out;
    }

    @Transactional
    public Map<String, Object> save(String job, String name, Map<String, String> params, Principal by) {
        requireJob(job);
        if (name == null || !NAME.matcher(name).matches()) throw new PlatformException.Invalid("A variant name is 1 to 40 letters, digits, - or _.");
        Map<String, String> clean = new LinkedHashMap<>();
        if (params != null) {
            if (params.size() > 20) throw new PlatformException.Invalid("At most 20 parameters per variant.");
            for (Map.Entry<String, String> e : params.entrySet()) {
                if (e.getKey() == null || !e.getKey().matches("[A-Za-z][A-Za-z0-9_.]{0,39}")) throw new PlatformException.Invalid("Parameter names are 1 to 40 letters, digits, . or _, starting with a letter.");
                if (e.getValue() != null && e.getValue().length() > 200) throw new PlatformException.Invalid("A parameter value is at most 200 characters.");
                clean.put(e.getKey(), e.getValue() == null ? "" : e.getValue());
            }
        }
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        Map<String, Object> data = Data.mapOf("job", job, "name", name, "params", clean);
        Doc cur = store().findForUpdate(VARIANT, number(job, name)).orElse(null);
        if (cur == null) store().insert(new Doc(0, VARIANT, number(job, name), null, "ACTIVE", null, null, null, 0, data, by.username(), at, by.username(), at, 0));
        else if (!store().update(new Doc(cur.id(), VARIANT, cur.number(), null, "ACTIVE", null, null, null, 0, data, cur.createdBy(), cur.createdAt(), by.username(), at, cur.version()))) throw new PlatformException.Conflict("Changed by someone else; reload.");
        audit.record(AuditEvent.of(by.username(), "ops", "JOB_VARIANT_SAVED", "job_variant", number(job, name)).withAfter(data));
        return data;
    }

    @Transactional
    public void delete(String job, String name, Principal by) {
        Doc cur = store().findForUpdate(VARIANT, number(job, name)).orElseThrow(() -> new PlatformException.NotFound("No variant " + name + " for job " + job + "."));
        store().update(new Doc(cur.id(), VARIANT, cur.number(), null, "INACTIVE", null, null, null, 0, cur.data(), cur.createdBy(), cur.createdAt(), by.username(), Instant.now(clock).truncatedTo(ChronoUnit.MICROS), cur.version()));
        audit.record(AuditEvent.of(by.username(), "ops", "JOB_VARIANT_REMOVED", "job_variant", number(job, name)));
    }

    /** Runs the job now with the saved parameters visible to it through {@link JobParameters}; they are cleared afterwards whatever happens. */
    @SuppressWarnings("unchecked")
    public String runWith(String job, String name, Principal by) {
        requireJob(job);
        Doc v = store().find(VARIANT, number(job, name)).filter(d -> "ACTIVE".equals(d.status())).orElseThrow(() -> new PlatformException.NotFound("No variant " + name + " for job " + job + "."));
        Map<String, String> params = new LinkedHashMap<>();
        ((Map<String, Object>) v.data().getOrDefault("params", Map.of())).forEach((k, x) -> params.put(k, String.valueOf(x)));
        audit.record(AuditEvent.of(by.username(), "ops", "JOB_RUN_NOW", "job", job).withDetail("variant " + name));
        JobParameters.set(params);
        try { return control.runNow(job); } finally { JobParameters.clear(); }
    }
}
