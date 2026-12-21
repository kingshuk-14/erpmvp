package com.alphaxine.alphavyne.platform.privacy.api;

/**
 * Keys of the personal-data retention schedule (A-23, A-226, A-802; Legal SME 2026-12-08; table in docs/PRIVACY_RETENTION.md). These are POLICY values (HR and Legal own the numbers),
 * kept as configuration, never as constants in code. Where a job already enforces a class the job reads the key; where none exists yet the key is the recorded policy only (the
 * document says which). The mail body keeps its own operative key, mail.body_retention_days (30), so the schedule has a single source for it.
 */
public final class PrivacyRetention {
    public static final String APPLICANT_UNSUCCESSFUL_MONTHS = "privacy.retention.applicant_unsuccessful_months";
    public static final String EMPLOYEE_RECORD_YEARS_AFTER_EXIT = "privacy.retention.employee_record_years_after_exit";
    public static final String PORTAL_ACTIVITY_AUDIT_MONTHS = "privacy.retention.portal_activity_audit_months";
    public static final String DATA_PRINCIPAL_RESPONSE_DAYS = "privacy.request.response_days";
    /** The operative key of the mail delivery log body (platform.mail): 30 days. */
    public static final String MAIL_BODY_DAYS = "mail.body_retention_days";

    /** Master switch of the retention run (platform.privacy.RetentionService): off, the run only counts what is due and deletes nothing. */
    public static final String RETENTION_ENABLED = "privacy.retention.enabled";
    /** Days a READ in-app notification is kept (platform.notify); 0 = for ever. */
    public static final String NOTIFICATION_DAYS = "privacy.retention.notification_days";
    /** Data-subject tools (export of what the platform holds about a person; erasure of platform logs): off by default, see A-1807. */
    public static final String SUBJECT_ERASE_ENABLED = "privacy.subject.erase_enabled";

    private PrivacyRetention() {}
}
