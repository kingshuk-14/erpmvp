package com.alphaxine.alphavyne.platform.common.privacy;

import java.time.Instant;

/**
 * Something the retention run may purge once it is older than its retention period (log lines, delivered notifications, job history...). A module contributes one bean per kind of data
 * it owns; the retention service (platform.privacy) lists them, counts what is due and, when switched on, purges. A target never touches business documents or the audit trail.
 */
public interface RetentionTarget {
    /** Stable code, upper case, e.g. OPS_APPLOG. */
    String code();

    String description();

    /** The configuration key (NUMBER, days) that holds the retention period; 0 or less means "keep for ever" (nothing is purged). */
    String configKey();

    /** How many rows are older than the cutoff (at least; counting may stop at a cap). */
    long eligible(Instant cutoff);

    /** Deletes the rows older than the cutoff; returns how many. */
    long purge(Instant cutoff);
}
