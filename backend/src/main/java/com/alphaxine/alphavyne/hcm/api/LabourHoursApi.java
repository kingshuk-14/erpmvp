package com.alphaxine.alphavyne.hcm.api;

import java.time.LocalDate;
import java.util.List;

/**
 * Published read-only hand-off of worked time to project (PS) and production (PP) labour. Only hours of APPROVED timesheets are returned, with the activity the person
 * recorded (a WBS element, order or task code). It carries no pay rate, cost or personal data beyond the employee number and the grade (the key of the cost rate). Consuming it in PS/PP is a decision of those modules (A-345, A-604).
 */
public interface LabourHoursApi {
    /** @param activityPrefix lines whose activity equals it or starts with it (blank = every activity); dates inclusive. */
    List<Entry> approvedHours(String activityPrefix, LocalDate from, LocalDate to);

    /**
     * @param hoursMilli hours times 1000.
     * @param grade the employee grade stamped on the timesheet when it was approved (blank for a sheet approved before grades were required: the consumer reports such hours as unrated and never guesses a grade).
     *              A grade is a key into the cost rates, not a pay rate.
     * @param billable (A-1301, HCM-047) the billable flag of the timesheet line; null when the line carries none (a consumer never treats null as billable).
     */
    record Entry(String employee, LocalDate date, String activity, long hoursMilli, String timesheet, String grade, Boolean billable) {
        public Entry(String employee, LocalDate date, String activity, long hoursMilli, String timesheet, String grade) { this(employee, date, activity, hoursMilli, timesheet, grade, null); }

        public Entry(String employee, LocalDate date, String activity, long hoursMilli, String timesheet) { this(employee, date, activity, hoursMilli, timesheet, null, null); }
    }
}
