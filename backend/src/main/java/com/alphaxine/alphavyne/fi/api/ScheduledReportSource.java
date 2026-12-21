package com.alphaxine.alphavyne.fi.api;

import java.time.YearMonth;

/**
 * A report that can be downloaded as CSV and distributed on a schedule (FI-140, CO-064). Finance owns the schedule and the e-mail; each module contributes the reports it owns (Controlling implements this
 * for its cost-centre and order reports, so Finance never depends on Controlling). Read-only: a source posts and changes nothing. Amounts are integer minor units.
 */
public interface ScheduledReportSource {
    record Output(String fileName, String contentType, byte[] content) {}

    /** Stable id used in the schedule reference data, for example TRIAL_BALANCE. */
    String id();

    String title();

    /** The report for the company and the calendar month (the month that has ended for a scheduled run). */
    Output render(String companyCode, YearMonth period);
}
