package com.alphaxine.alphavyne.platform.cluster.api;

import java.util.List;

/** What the Admin Console may do with the scheduled jobs: see them and run one now (through the same cluster lock as the timer). */
public interface JobControl {
    /** @param scheduled true if the timer runs it on this installation (alphavyne.jobs.enabled and the name listed in alphavyne.jobs.names) */
    record JobInfo(String name, long intervalSeconds, boolean scheduled) {}

    List<JobInfo> jobs();

    /** Runs the job now on this replica; returns RAN, SKIPPED_OTHER_REPLICA or FAILED. Throws IllegalArgumentException for an unknown name. */
    String runNow(String name);
}
