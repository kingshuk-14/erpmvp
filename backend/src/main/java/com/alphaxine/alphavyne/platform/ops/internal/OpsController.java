package com.alphaxine.alphavyne.platform.ops.internal;

import com.alphaxine.alphavyne.platform.ops.api.OpsPermissions;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin Console > System: health indicators, scheduled jobs (status, history, run now). */
@RestController
@RequestMapping("/api/ops")
public class OpsController {
    private final SystemService system;
    private final JobMonitorService jobs;
    private final AppLogService log;
    private final JobVariantService variants;

    public OpsController(SystemService system, JobMonitorService jobs, AppLogService log, JobVariantService variants) { this.system = system; this.jobs = jobs; this.log = log; this.variants = variants; }

    public record VariantBody(Map<String, String> params) {}

    /** PLATFORM-062/105: saved parameter sets of a job. */
    @GetMapping("/jobs/{name}/variants")
    @RequirePermission(OpsPermissions.JOB_READ)
    public List<Map<String, Object>> variants(@PathVariable("name") String name) { return variants.variants(name); }

    @org.springframework.web.bind.annotation.PutMapping("/jobs/{name}/variants/{variant}")
    @RequirePermission(OpsPermissions.JOB_VARIANT)
    public Map<String, Object> saveVariant(@PathVariable("name") String name, @PathVariable("variant") String variant, @org.springframework.web.bind.annotation.RequestBody VariantBody body) {
        return variants.save(name, variant, body == null ? null : body.params(), CurrentUser.require());
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/jobs/{name}/variants/{variant}")
    @RequirePermission(OpsPermissions.JOB_VARIANT)
    public Map<String, Object> removeVariant(@PathVariable("name") String name, @PathVariable("variant") String variant) { variants.delete(name, variant, CurrentUser.require()); return Map.of("removed", variant); }

    @PostMapping("/jobs/{name}/variants/{variant}/run")
    @RequirePermission(OpsPermissions.JOB_RUN)
    public Map<String, Object> runVariant(@PathVariable("name") String name, @PathVariable("variant") String variant) { return Map.of("job", name, "variant", variant, "outcome", variants.runWith(name, variant, CurrentUser.require())); }

    /** Application log lines (PLATFORM-065), newest first; empty while ops.log.enabled is off. */
    @GetMapping("/log")
    @RequirePermission(OpsPermissions.LOG_READ)
    public Map<String, Object> log(@RequestParam(name = "level", required = false) String level, @RequestParam(name = "source", required = false) String source,
                                   @RequestParam(name = "q", required = false) String q, @RequestParam(name = "limit", required = false) Integer limit) {
        return Map.of("enabled", log.enabled(), "entries", log.entries(level, source, q, limit == null ? 200 : limit));
    }

    /** Server errors grouped by where they happened (PLATFORM-068). */
    @GetMapping("/errors")
    @RequirePermission(OpsPermissions.LOG_READ)
    public List<AppLogService.Group> errors(@RequestParam(name = "open", required = false) Boolean open) { return log.groups(Boolean.TRUE.equals(open)); }

    @PostMapping("/errors/{id}/ack")
    @RequirePermission(OpsPermissions.LOG_MANAGE)
    public Map<String, Object> ack(@PathVariable("id") String id) { log.acknowledge(id, CurrentUser.require()); return Map.of("acknowledged", id); }

    /** Everything recorded under a support reference (the id shown with an error). */
    @GetMapping("/trace/{requestId}")
    @RequirePermission(OpsPermissions.LOG_READ)
    public Map<String, Object> trace(@PathVariable("requestId") String requestId) { return log.trace(requestId); }

    /** Recent refusals (PLATFORM-011): who was denied which permission, to answer "why was I denied". */
    @GetMapping("/denials")
    @RequirePermission(OpsPermissions.DENIAL_READ)
    public List<AppLogService.Denial> denials(@RequestParam(name = "user", required = false) String user, @RequestParam(name = "limit", required = false) Integer limit) { return log.denials(user, limit == null ? 200 : limit); }

    @GetMapping("/system")
    @RequirePermission(OpsPermissions.SYSTEM_READ)
    public Map<String, Object> system() { return system.overview(); }

    @GetMapping("/jobs")
    @RequirePermission(OpsPermissions.JOB_READ)
    public List<JobMonitorService.JobView> jobs() { return jobs.jobs(); }

    @GetMapping("/jobs/runs")
    @RequirePermission(OpsPermissions.JOB_READ)
    public List<Map<String, Object>> runs(@RequestParam(name = "job", required = false) String job) { return jobs.runs(job, 200); }

    @PostMapping("/jobs/{name}/run")
    @RequirePermission(OpsPermissions.JOB_RUN)
    public Map<String, Object> run(@PathVariable("name") String name) { return Map.of("job", name, "outcome", jobs.runNow(name, CurrentUser.require())); }
}
