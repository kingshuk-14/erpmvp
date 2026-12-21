package com.alphaxine.alphavyne.platform.ops.internal;

import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.common.privacy.KindRetention;
import org.springframework.stereotype.Component;

/** What the retention run (platform.privacy) may purge in the ops tables: log lines, grouped errors, refusals and job history. Never the audit trail. */
public final class OpsRetention {
    private OpsRetention() {}

    @Component public static class AppLogs extends KindRetention {
        public AppLogs(RecordStores s) { super(s, AppLogService.MODULE, AppLogService.APPLOG, null); }
        @Override public String code() { return "OPS_APPLOG"; }
        @Override public String description() { return "Application log lines"; }
        @Override public String configKey() { return OpsConfigKeys.LOG_DAYS; }
    }

    @Component public static class ErrorGroups extends KindRetention {
        public ErrorGroups(RecordStores s) { super(s, AppLogService.MODULE, AppLogService.ERRGROUP, null); }
        @Override public String code() { return "OPS_ERRGROUP"; }
        @Override public String description() { return "Grouped server errors (by first occurrence)"; }
        @Override public String configKey() { return OpsConfigKeys.LOG_DAYS; }
    }

    @Component public static class Denials extends KindRetention {
        public Denials(RecordStores s) { super(s, AppLogService.MODULE, AppLogService.DENIAL, null); }
        @Override public String code() { return "OPS_DENIAL"; }
        @Override public String description() { return "Recorded refusals (user, missing permission)"; }
        @Override public String configKey() { return OpsConfigKeys.DENIAL_DAYS; }
    }

    @Component public static class JobRuns extends KindRetention {
        public JobRuns(RecordStores s) { super(s, AppLogService.MODULE, JobRunRecorder.RUN, null); }
        @Override public String code() { return "OPS_JOBRUN"; }
        @Override public String description() { return "Job history (failed and manual runs)"; }
        @Override public String configKey() { return OpsConfigKeys.JOBRUN_DAYS; }
    }
}
