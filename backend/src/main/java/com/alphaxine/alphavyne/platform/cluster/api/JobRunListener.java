package com.alphaxine.alphavyne.platform.cluster.api;

import java.time.Instant;

/** Told by the scheduler after every attempt to run a job on this replica (outside the job's own transaction). Must not throw. */
public interface JobRunListener {
    /** @param outcome RAN, SKIPPED_OTHER_REPLICA or FAILED; @param manual true if somebody pressed "run now"; @param error the failure text, or null */
    void finished(String job, String outcome, boolean manual, Instant startedAt, Instant endedAt, String error);
}
