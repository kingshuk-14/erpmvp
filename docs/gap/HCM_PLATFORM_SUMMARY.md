# HCM and platform gap analysis: AlphaVyne against SAP

Repo read: /home/claude/work/alphavyne-erp, main bd4eee8, read-only. Date 2026-12-09. Rows: 127 HCM (/home/claude/work/gap-analysis/HCM_GAPS.csv) and 143 platform (/home/claude/work/gap-analysis/PLATFORM_GAPS.csv).
Customer assumed: Indian IT-services company, about 200 users, projects, sales, procurement, HR without payroll (Kolkata, single legal entity).

## How to read this
- Status is PRESENT, PARTIAL or MISSING after reading code, migrations, config keys, endpoints and screens. PRESENT always names a path, endpoint or key.
- Every PRESENT row carries one more caveat: the repo's own STATUS.md and KNOWN_LIMITATIONS.md say the Spring Boot application has never been started and `mvn verify` has never run. All evidence is code reading plus the stand-in harness, so PRESENT means built, not production-proven.
- Effort: S up to 1 day of agent work, M up to 1 week, L more. needs_approval = YES when statutory, external service, hard to reverse, new dependency or personal data.
- SAP references come from SAP product knowledge (transaction codes, SuccessFactors modules). I fetched or searched four official SAP pages; only these were confirmed and each is cited in the row notes: Emergency Access firefighter IDs (help.sap.com saphelp_grcac10 page), SAP Information Lifecycle Management product page (retention management and archiving; the page does not mention legal hold or personal-data blocking), the SuccessFactors Time Tracking technical page (it lists clock in/clock out integration only), and the S/4HANA Migration Cockpit (located by search, content not fetched). Employee Central and SuccessFactors suite pages could not be fetched (not on the session allowlist), so those SAP capability lists are not web-verified.
- Rows overlap on purpose where two views matter (for example approval delegation appears under HCM, user management and workflow).

## HCM: counts per area
| Area | PRESENT | PARTIAL | MISSING | Total |
|---|---:|---:|---:|---:|
| Core HR (Employee Central) | 6 | 10 | 13 | 29 |
| Organisational Management | 3 | 2 | 2 | 7 |
| Time Management & Leave | 4 | 2 | 7 | 13 |
| Time Tracking & Attendance | 3 | 1 | 5 | 9 |
| Recruiting | 3 | 5 | 2 | 10 |
| Onboarding | 1 | 2 | 1 | 4 |
| Offboarding | 0 | 0 | 5 | 5 |
| Performance & Goals | 4 | 0 | 3 | 7 |
| Learning | 2 | 1 | 3 | 6 |
| Compensation | 2 | 2 | 1 | 5 |
| Succession & Development | 2 | 0 | 1 | 3 |
| Workforce Analytics | 2 | 1 | 2 | 5 |
| Benefits | 0 | 0 | 2 | 2 |
| Travel & Expense | 0 | 0 | 3 | 3 |
| Payroll (deferred) | 0 | 1 | 3 | 4 |
| HR Self-service | 2 | 2 | 3 | 7 |
| Compliance & Privacy (HR) | 0 | 2 | 3 | 5 |
| HR Configuration | 3 | 0 | 0 | 3 |
| **All** | **37** | **31** | **59** | **127** |

Gaps (PARTIAL + MISSING) by impact and phase: HIGH 17, MEDIUM 34, LOW 39; Pilot 22, Phase 2 33, Phase 3 35; 45 need an approval.

## Platform: counts per area
| Area | PRESENT | PARTIAL | MISSING | Total |
|---|---:|---:|---:|---:|
| Authorisation | 6 | 5 | 4 | 15 |
| User Management & SSO | 4 | 3 | 4 | 11 |
| Organisational Structure | 5 | 3 | 3 | 11 |
| Number Range Management | 1 | 0 | 2 | 3 |
| Document & Change History | 4 | 0 | 1 | 5 |
| Workflow & Approvals | 3 | 0 | 6 | 9 |
| Output Management & Forms | 0 | 1 | 3 | 4 |
| Spool & Print | 0 | 1 | 1 | 2 |
| Background Jobs | 1 | 2 | 2 | 5 |
| Application Logging & Monitoring | 0 | 1 | 4 | 5 |
| Archiving & Data Retention | 0 | 1 | 3 | 4 |
| Data Migration | 2 | 2 | 0 | 4 |
| Configuration Transport & Change Mgmt | 2 | 2 | 1 | 5 |
| Multi-language | 0 | 1 | 3 | 4 |
| Multi-currency | 2 | 1 | 0 | 3 |
| Localisation | 1 | 2 | 2 | 5 |
| Attachments & DMS | 0 | 1 | 2 | 3 |
| Search | 1 | 1 | 1 | 3 |
| Reporting Framework | 0 | 2 | 3 | 5 |
| Extensibility | 2 | 3 | 4 | 9 |
| Email & Notifications | 1 | 1 | 3 | 5 |
| Audit & Compliance | 2 | 4 | 2 | 8 |
| Backup & Restore | 0 | 2 | 0 | 2 |
| Performance & Scaling | 1 | 3 | 1 | 5 |
| Master Data (common) | 2 | 0 | 2 | 4 |
| Platform Shell | 1 | 3 | 0 | 4 |
| **All** | **41** | **45** | **57** | **143** |

Gaps (PARTIAL + MISSING) by impact and phase: HIGH 29, MEDIUM 43, LOW 30; Pilot 35, Phase 2 40, Phase 3 27; 30 need an approval.

## Top 25 HCM gaps for the pilot customer
Ranked by what hurts a 200-person IT-services firm in the first months. Row names are the sap_capability text in HCM_GAPS.csv.
1. Opening leave balances and manual adjustments (MISSING, M). Balances and carry-over are computed only from leave requests (hcm/internal/service/PeopleService.java usage and carriedUsable), so at cut-over every employee gets a fresh entitlement and wrong carry-over. Cut-over blocker.
2. Half-day leave (MISSING, M). Leave is whole working days (`workingDays`), days is a long.
3. Billable and activity-type tagging on timesheets (MISSING, M). Activity is free text PJ-nnn/WBS (A-761); no billable flag, so utilisation and billing split cannot be derived from HR time.
4. Timesheet approval by project manager (MISSING, M). Only the reporting-line manager or HR decides; PS only reads approved hours (ps/internal/web/PsController.java line 83).
5. Missing-timesheet report and reminders (MISSING, S).
6. Utilisation, bench and time-evaluation reporting (MISSING, M). Only GET /api/hcm/labour-hours exists.
7. Approval delegation when the approver is away (MISSING, M). Shared with platform workflow.
8. Employee letters from templates: appointment, increment, experience, relieving (MISSING, M, YES). Only the offer letter PDF exists.
9. Resignation, notice period and last-working-day approval (MISSING, M). Only an HR terminate action exists.
10. Exit checklist and clearance (MISSING, M). Reuse the onboarding task engine.
11. Probation and confirmation tracking (MISSING, S).
12. Searchable skills and certification register (PARTIAL, M). Needed to staff projects.
13. Ad hoc HR reports and CSV/XLSX export (MISSING, M). Same root cause as the platform export gap.
14. Expense claims with project and cost-centre coding (MISSING, L, YES, Phase 2). Nothing exists anywhere in backend or frontend; needs employee bank details and FI posting.
15. Importers beyond the employee master: leave balances, holidays, job history (PARTIAL, M). HOLIDAYS.md confirms the holiday importer is a follow-up.
16. E-mail notification of leave and timesheet decisions (MISSING, S). Mail channel exists but is off and not wired to leave.
17. Personal-data retention enforcement for applicants and ex-employees (PARTIAL, M, YES). Policy values only, no purge job.
18. Employee master completeness: DOB, nationality, marital status, addresses (PARTIAL, M, YES). Subject to A-23.
19. Notice period and employment terms on the employee (MISSING, S).
20. Statutory and special leave types and the customer's leave policy (MISSING as shipped, S, YES). Configuration is possible; policy must be supplied (A-21, A-742).
21. Seeding the West Bengal holiday list (owner task; no importer).
22. Approval workflow on job change, termination and salary change (MISSING, S). DocHook.routeThroughApproval exists.
23. Matrix or dotted-line reporting (MISSING, M).
24. Employee document upload and storage (PARTIAL, M, YES). Only a storage reference is kept.
25. Attendance regularisation, work-from-home and on-duty markers (MISSING, M).

## Top 15 platform gaps for production readiness
1. Build and boot never verified: `mvn verify`, Spring start-up, Flyway on boot, Spring Security wiring (A-11, A-60, KNOWN_LIMITATIONS). CI defines the jobs (.github/workflows/ci.yml) but no green run is recorded. Treat as the gate for everything else.
2. OIDC single sign-on untested against a live identity provider (A-242). Local login is single replica and not for the internet (WP-12).
3. No penetration test, dependency scan on the real build, or third-party review (KNOWN_LIMITATIONS).
4. Backup and restore: S3/GCS/gpg paths untested, no WAL/PITR in scripts, secrets and config bundles outside the backup, no restore drill on a real deployment (ops/backup.sh header, DEPLOYMENT.md).
5. No load or performance evidence against the 2-second screen target; the JSONB record store has only kind/company/status/partner/date indexes.
6. Configuration transport covers config items only (not reference data, approval chains, number ranges, determination rules) and has no UI (ConfigService lines 142-185).
7. Observability: no request correlation id (ADMIN_GUIDE tells support to quote one that is never generated), no application log viewer, no job or outbox monitoring screen (frontend/src/admin/sections.js has none).
8. Generic attachments and malware scanning missing, so no contract, receipt or approval evidence can be kept on a document.
9. Notification framework missing (events, templates, in-app bell); the e-mail channel is built but disabled and only exercised against a fake SMTP server.
10. Workflow gaps: no approver determination from the organisation (manager of requester), no escalation or reminders, no delegation.
11. Output archive: issued invoice and PO PDFs are re-rendered, not stored; the customer's copy cannot be reproduced exactly after a template change. No customer-editable form templates.
12. Privacy operations for DPDP: retention values with no purge job, no data-subject request tooling, no read-access log for sensitive data.
13. Data migration importer coverage: no open POs, sales orders, projects/WBS, assets (A-810), leave balances or users.
14. Daily-use basics: no export to Excel/CSV on generic lists, no global search, no saved views, no report builder.
15. Administrator recovery and emergency access: lockout of the only admin has no recovery path (A-740) and there is no firefighter-style access; ADMIN holds every permission.

## Deliberate differences from SAP (decisions that explain a gap)
References are section headings in docs/DECISIONS.md unless marked ARCH (docs/ARCHITECTURE.md) or A-nnn (docs/APPROVALS_REQUIRED.md).
- Modular monolith with one schema per module instead of independent services (ARCH section 1; DECISIONS "Per-module Flyway, schema per module").
- Generic JSONB record engine instead of per-object tables (DECISIONS "Generic record engine, workflow, outbox, SoD"). This is why custom fields are possible in principle but have no UI, and why field-level security is absent.
- Permissions are code, synchronised into the database; roles are flat permission sets; org scope is company code and plant only; org permissions are coarse (DECISIONS "Permissions are code", "Coarse org.unit.* permissions", A-08). Explains no composite roles and no authorisation-object fields.
- Principal rebuilt from the database on every request instead of trusting token claims (DECISIONS "Principal rebuilt from the database on every request"). Gives instant revocation, costs performance.
- Spring Security resource server replaced the hand-written JWT code (DECISIONS "2026-11-25 A-01 implemented"); MFA mandatory by default (DECISIONS "2026-11-26 A-09 MFA implemented", A-61, A-820).
- SoD enforcement off by default, ADMIN exempt and reported (DECISIONS "Generic record engine, workflow, outbox, SoD").
- Transactional outbox and in-process subscribers instead of IDoc/ALE (same entry; DECISIONS "Wave 3 platform/deploy"). Webhooks and Kafka are optional later increments (ARCH section 1).
- Jobs are code-defined, opt-in by name, run through a PostgreSQL advisory lock instead of SM36 scheduling (DECISIONS "Wave 3 platform/deploy", A-244).
- Credentials are references to a secret store, never values (DECISIONS "Wave 3 platform/deploy", A-241).
- FI keeps its own per-company number counters and hash chain inside fi; the platform number ranges are global (DECISIONS "Phase 1 decisions (FI core)" item 1). Posted ledger data is immutable and corrected by reversal; this is why there is no archiving or deletion (item 7, ADMIN_GUIDE section 4).
- Money in INR paise, HALF_UP rounding with the residual on the largest line (DECISIONS "Phase 1 decisions" item 4, A-02).
- Configuration transport is a signed bundle of config items that imports as drafts, not an STMS-style object transport (ARCH section 6; ConfigService).
- Tax engine is a jurisdiction-neutral structure with no rates seeded (DECISIONS "2026-12-02 Wave 7 (tax structure)", A-04, A-700); TDS behind default-off switches (DECISIONS "Wave 8 WP-02/WP-03").
- AI is default-deny with data classes and per-provider approval (DECISIONS "2026-11-26 A-10 multi-provider AI, default-deny", A-62).
- Front end stays JavaScript, with a generated client (DECISIONS "Frontend stays JavaScript"; A-07).
- Deployment guards: local accounts refused above one replica or on the internet; two database roles; password floors (DECISIONS "2026-12-08 WP-12").
- HCM: payroll is structure only and pay runs are refused outside the dev profile (A-20, A-606; DECISIONS "2026-11-27 Wave 5 (HCM, CRM, SD completion)").
- HCM: no government identifiers, disability, religion or caste fields; gender only in restricted analytics (A-23; docs/PRIVACY_RETENTION.md).
- HCM: one company-wide holiday calendar, pro-rata and carry-over lapse conventions (A-742; DECISIONS "WP-11" entry of 2026-12-08).
- HCM: labour cost for projects is timesheet hours times grade cost rates, not payroll; grade is plain text (DECISIONS "2026-12-07 Wave 8 WP-04 grade cost rates", A-760, A-761).
- HCM: approvals through the generic chains with one HR approver role, rules limited to three conditions (A-345 changed answer; DECISIONS "Wave 8 closure rows" HCM-003 entry and Wave 5 rule grammar entry).
- HCM: external hand-offs (job boards, e-mail, access control, provisioning) are recorded, not transmitted, until a provider is approved (DECISIONS "2026-11-27 Wave 5" outbound seam; A-22, A-600 to A-609). Offer acceptance is click-to-sign, not a qualified e-signature (A-602).
- HCM: career site, outbound requests and supplier portal hidden in the pilot (A-741, DECISIONS WP-16).
- Self-service on mobile means responsive web, no native app (A-344).

## Things worth knowing before using these files
- Two documentation mismatches found: ADMIN_GUIDE.md and DEPLOYMENT.md refer to an Admin Console "System" section and a request id in errors that do not exist in code.
- backlog.csv marks HCM-001, 004, 007, 012, 013, 014, 015, 017, 018, 019, 020, 022, 023, 026, 029 DONE. This analysis agrees on function but still lists SAP-parity gaps inside those areas (for example no half-day leave inside DONE HCM-022).
- No repo file was modified. Only the three files in /home/claude/work/gap-analysis/ were written; the generator scripts and row sources live in /tmp/gapgen.
