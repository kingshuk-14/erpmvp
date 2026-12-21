package com.alphaxine.alphavyne.platform.privacy.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyRetention;
import java.util.List;
import org.springframework.stereotype.Component;

/** The data-class retention schedule as configuration (A-23, A-226, A-802): defaults are the schedule signed off by the Legal SME on 2026-12-08. Changing one needs a written purpose (docs/PRIVACY_RETENTION.md). */
@Component
public class PrivacyConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(PrivacyRetention.APPLICANT_UNSUCCESSFUL_MONTHS, ValueType.NUMBER, "Retention: months an unsuccessful job applicant's data is kept after the decision, then deleted (no talent pool without fresh consent). Policy value; no purge job runs yet, see docs/PRIVACY_RETENTION.md", 12L),
                new ConfigKeySpec(PrivacyRetention.EMPLOYEE_RECORD_YEARS_AFTER_EXIT, ValueType.NUMBER, "Retention: years employee records (wage, PF, gratuity, income-tax) are kept after the employee leaves. Policy value; nothing purges employee records", 7L),
                new ConfigKeySpec(PrivacyRetention.PORTAL_ACTIVITY_AUDIT_MONTHS, ValueType.NUMBER, "Retention: months the audit trail of portal activity (document reads) is kept after the session. Policy value; the audit trail is never purged by the application", 12L),
                new ConfigKeySpec(PrivacyRetention.DATA_PRINCIPAL_RESPONSE_DAYS, ValueType.NUMBER, "Data-principal requests (access, correction, erasure) are answered within this many days. Policy value for the register; nothing enforces it in code", 30L),
                new ConfigKeySpec(com.alphaxine.alphavyne.platform.privacy.api.PrivacyTypes.CONSENTS_ENABLED, ValueType.BOOLEAN, "Consent records (PLATFORM-122): who agreed to which purpose under which notice version, with withdrawal. Off: the kind is closed (A-2286)", false),
                new ConfigKeySpec(com.alphaxine.alphavyne.platform.privacy.api.PrivacyTypes.REQUESTS_ENABLED, ValueType.BOOLEAN, "Data subject request log with due dates and an overdue list (PLATFORM-123). Off: the kind is closed (A-2286)", false),
                new ConfigKeySpec(com.alphaxine.alphavyne.platform.audit.api.AuditRetentionKey.DAYS, ValueType.NUMBER, "Retention of the audit trail in days (PLATFORM-073). 0 = keep for ever (default; the period is a decision, A-2287). The retention run (privacy.retention.enabled) removes older events through a database function that refuses anything younger than 90 days, whatever is configured here, so a value from 1 to 89 removes nothing. A legal hold on everyone stops it", 0L),
                new ConfigKeySpec(com.alphaxine.alphavyne.platform.privacy.api.OpsDrillTypes.DRILLS_ENABLED, ValueType.BOOLEAN, "Restore and recovery drill log (PLATFORM-128, 129): record drills and sign them off. Off: the kind is closed (A-2288)", false),
                new ConfigKeySpec(com.alphaxine.alphavyne.platform.privacy.api.OpsDrillTypes.DRILL_MAX_AGE, ValueType.NUMBER, "System page: warn when the last signed-off passing backup-restore drill is older than this many days, or there is none (0 = never warn; the interval is a decision, A-2288)", 0L),
                new ConfigKeySpec(PrivacyRetention.RETENTION_ENABLED, ValueType.BOOLEAN, "Retention run (Admin Console > Data retention, job privacy-retention): off = the run only counts what is due and deletes nothing. On = it deletes log-type data of the platform that is older than its retention period (application log, refusals, job history, read notifications). Never touches business documents, configuration or the audit trail", false),
                new ConfigKeySpec(PrivacyRetention.NOTIFICATION_DAYS, ValueType.NUMBER, "Retention of READ in-app notifications in days (0 = keep for ever); unread ones are never purged", 90L),
                new ConfigKeySpec(PrivacyRetention.SUBJECT_ERASE_ENABLED, ValueType.BOOLEAN, "Data-subject tool: allow the erasure of what the platform logs hold about one person (notifications, application log, refusals). Off by default (A-1807); the export (access request) is always available to the DPO role", false));
    }
}
