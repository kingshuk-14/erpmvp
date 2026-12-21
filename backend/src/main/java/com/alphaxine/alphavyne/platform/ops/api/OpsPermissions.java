package com.alphaxine.alphavyne.platform.ops.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class OpsPermissions implements PermissionProvider {
    public static final String JOB_READ = "ops.job.read", JOB_RUN = "ops.job.run", SYSTEM_READ = "ops.system.read",
            LOG_READ = "ops.log.read", LOG_MANAGE = "ops.log.manage", DENIAL_READ = "ops.denial.read", JOB_VARIANT = "ops.jobvariant.manage";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(JOB_VARIANT, "Save and remove parameter variants of scheduled jobs and run a job with one (also needs ops.job.run to run)"), new PermissionDef(JOB_READ, "View scheduled jobs: last run, outcome, failures"),
                new PermissionDef(JOB_RUN, "Run a scheduled job now"),
                new PermissionDef(SYSTEM_READ, "View the System page: version, health indicators, job and outbox status"),
                new PermissionDef(LOG_READ, "Read the application log and the grouped server errors in the Admin Console, and look up a request by its support reference"),
                new PermissionDef(LOG_MANAGE, "Acknowledge a grouped server error and run the log retention"),
                new PermissionDef(DENIAL_READ, "See the recent refusals (missing permission or scope) of every user: why was somebody denied"));
    }
}
