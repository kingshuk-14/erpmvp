package com.alphaxine.alphavyne.platform.ops.internal;

import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator;
import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator.Indicator;
import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator.Severity;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** The System page (ADMIN_GUIDE, DEPLOYMENT): application version, whether jobs are enabled, health indicators from every module and the job table. */
@Service
public class SystemService {
    private final List<SystemIndicator> sources;
    private final JobMonitorService jobs;
    private final boolean jobsEnabled;
    private final String jobNames;

    public SystemService(List<SystemIndicator> sources, JobMonitorService jobs, @Value("${alphavyne.jobs.enabled:false}") boolean jobsEnabled, @Value("${alphavyne.jobs.names:outbox-dispatch}") String jobNames) {
        this.sources = sources; this.jobs = jobs; this.jobsEnabled = jobsEnabled; this.jobNames = jobNames;
    }

    public Map<String, Object> overview() {
        List<Indicator> all = new ArrayList<>();
        for (SystemIndicator s : sources) {
            try { all.addAll(s.indicators()); }
            catch (RuntimeException e) { all.add(new Indicator(s.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT), "Indicator source " + s.getClass().getSimpleName() + " failed", -1, Severity.WARNING, "See the log; the failure text is not shown here.")); }
        }
        List<JobMonitorService.JobView> js = jobs.jobs();
        for (JobMonitorService.JobView j : js) {
            if (j.stale()) all.add(new Indicator("ops.job.stale." + j.name(), "Job " + j.name() + " has not run for a long time", 1, Severity.WARNING, "Check that the replica is up and alphavyne.jobs.names lists the job."));
            if ("FAILED".equals(j.lastOutcome())) all.add(new Indicator("ops.job.failed." + j.name(), "Job " + j.name() + " failed on its last run", 1, Severity.CRITICAL, j.lastError() == null ? "" : j.lastError()));
        }
        Severity worst = Severity.OK;
        for (Indicator i : all) if (i.severity().ordinal() > worst.ordinal()) worst = i.severity();
        Map<String, Object> out = new LinkedHashMap<>();
        String v = SystemService.class.getPackage() == null ? null : SystemService.class.getPackage().getImplementationVersion();
        out.put("version", v == null ? "dev" : v);
        out.put("jobsEnabled", jobsEnabled);
        out.put("jobNames", jobNames);
        out.put("status", worst.name());
        out.put("indicators", all);
        out.put("jobs", js);
        return out;
    }
}
