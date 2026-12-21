# Personal data retention and the career-site wording pack (A-802, A-23, A-226)

Retention table from the signed SME schedule (section 4). The values are configuration (`privacy.*`), not constants in code. **No purge job exists yet**: today these are policy values and documented rules; deleting data is a manual, audited step until a job is built.

| Data class | Retention | Basis | Who may read | Note | Config key |
|---|---|---|---|---|---|
| Unsuccessful job applicant | 12 months | Consent + notice | HR recruiting only | Then delete; no talent pool without fresh consent | `privacy.retention.applicant_unsuccessful_months` = 12 |
| Employee records | Exit + 7 years | Statutory record-keeping | HR + AUDITOR | Wage, PF, gratuity, income-tax | `privacy.retention.employee_record_years_after_exit` = 7 |
| Mail delivery log (body) | 30 days | Delivery and dispute | ADMIN, AUDITOR, DPO | Metadata stays with the document | `mail.body_retention_days` = 30 |
| Portal activity | Session + 12 months audit | Legitimate use | ADMIN, AUDITOR | Document reads logged | `privacy.retention.portal_activity_audit_months` = 12 |
| Sensitive fields | Not collected / suppressed | DPDP minimisation | Suppressed below 10 | No Aadhaar, no disability, no religion | `hcm.analytics.min_group_size` = 10 |

Requests from data subjects: response within `privacy.request.response_days` (30). The DPO role is read-only (mail log, audit events). A test lints that no Aadhaar, disability, religion or caste field exists in source or migrations.

## Career site (A-226): stays unpublished
The public career site is hidden from navigation (`NAV_HIDDEN`) and must not be exposed until a WAF is in place and the wording pack below is approved. Wording-pack checklist (text written by or for the Legal reviewer, not by engineering):
- [ ] Privacy notice shown before the form is submitted.
- [ ] Purposes stated: assessing the application and contacting the applicant, nothing else.
- [ ] Retention stated: 12 months for unsuccessful applicants, then deletion.
- [ ] Grievance officer named by role, with a contact mailbox (`<grievance-officer-mailbox>`; person to be filled in by the company).
- [ ] No transfer of data outside India is stated, and it is true for the chosen storage and mail provider.
- [ ] A separate consent sentence with its own tick box, not bundled with the terms.
- [ ] Legal review recorded (who, when) before the site is switched on.
