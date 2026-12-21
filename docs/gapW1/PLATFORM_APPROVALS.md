# Wave 1 PLATFORM: approvals raised (A-1800..A-1849)

| ID | Question | Built behind | Default |
|---|---|---|---|
| A-1800 | May the subject-erasure endpoint (PLATFORM-125) delete log, denial and notification rows of a named person? Accounts and posted business documents are never erased (legal retention). | `privacy.subject.erase_enabled` | off |
| A-1801 | Retention periods: 30 days for log/errors/refusals, 180 days for job runs, 90 days for read notifications are placeholders, not legal advice. Who confirms the real periods? | `privacy.retention.enabled` | off |
| A-1802 | Server-side sessions (PLATFORM-022): switching them on signs every user out once. Approve the date and the idle timeout. | `iam.session.tracking_enabled` | off |
| A-1803 | IdP group mapping (PLATFORM-019): which IdP group names map to which roles (customer input). ADMIN can never be mapped. | `iam.group_mapping.enabled` | off |
| A-1804 | Scope dimensions beyond company code and plant (PLATFORM-003): which ones does the customer need, and which document fields do they limit? | `iam.scope_types.extra` | empty |
| A-1805 | PrivacyService personal-data detector (PLATFORM-124) vs the Wave9PrivacyTest A-23 source scan. Decide: (a) allow-list the detector source in the scan so it may name the data A-23 says are never collected, or (b) keep the detector name-blind (current state; a person can still tag such a field in PII_FIELD by hand). The scan is NOT worked around. | detector word list | name-blind |
| A-1806 | Hourly leave (HCM-037): hours per working day (placeholder 8) and whether hourly leave may be used for each leave type; charged in half days rounded up once per status. | `hcm.leave.hourly_enabled` | off |
| A-1807 | Record rules (006/007/093/036/038/137): who owns the configuration lines (masked fields, own-row scope, country patterns, module activation per company)? Nothing ships. | `records.*` config | empty |
| A-1808 | Business-partner governance (137/138): which partner kinds and fields need four-eyes approval, and is duplicate mode warn or block? | `masterdata.change_approval.enabled`, `masterdata.duplicates.mode` | off |
| A-1809 | Parallel approval levels (PLATFORM-048): any-of / all-of policy per level, not built until approved. | none | not built |
| A-1810 | E-mailed scheduled reports (PLATFORM-062/105): who may be a recipient (internal addresses only?), which reports may leave the system by e-mail, and whether the file may contain personal data. Not built until decided. | none | not built |
| A-1811 | Shared rate limiter (PLATFORM-130/133): the limits themselves (hits per window) stay with each limiter's owner; approve switching the database counter on for multi-node installations. | `ops.ratelimit.shared_enabled` | off |
| A-1812 | Shared calendar (PLATFORM-033/094): which calendars and which holidays the customer uses (customer input, nothing ships), and whether HCM and PP should read from it instead of their own lists. | none (reference data) | empty |
