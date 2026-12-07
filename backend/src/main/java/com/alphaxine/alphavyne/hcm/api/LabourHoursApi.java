package com.alphaxine.alphavyne.hcm.api;

import java.time.LocalDate;
import java.util.List;

/**
 * Published read-only hand-off of worked time to project (PS) and production (PP) labour. Only hours of APPROVED timesheets are returned, with the activity the person
 * recorded (a WBS element, order or task code). It carries no pay rate, cost or personal data beyond the employee number. Consuming it in PS/PP is a decision of those modules (A-345, A-604).
 */
public interface LabourHoursApi {
    /** @param activityPrefix lines whose activity equals it or starts with it (blank = every activity); dates inclusive. */
    List<Entry> approvedHours(String activityPrefix, LocalDate from, LocalDate to);

    /** @param hoursMilli hours times 1000. */
    record Entry(String employee, LocalDate date, String activity, long hoursMilli, String timesheet) {}
}
