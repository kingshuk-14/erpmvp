# Wave 3 PLATFORM and HCM leftovers: notes

Branch `gapW3-platform-hcm-left`. Approval rows A-2280 to A-2289 are in `PLATFORM_HCM_APPROVALS.md`. All new features are behind switches that default off.

## Built
| Area | Rows | What |
|---|---|---|
| HCM | HCM-040, 063, 062, 017/071, 114, 041, 025, 011, 001 | Comp-off expiry job (dry-run variant), pre-boarding link and public page, nurturing campaigns with opt-out and public opt-out page, HR letters PDF (served from the archive when it is on), retention report, special-leave rules, read logging, country-field rules and gaps report, master completeness report |
| HCM importers | candidate, employee skill | `hcm.candidate.import`, `hcm.empskill.import` |
| Platform | PLATFORM-075 (part) | Approval-chain importer group and ANY/ALL mode columns |
| Platform | query `$expand` | max 3 fields, 200 targets, read as the caller |
| Platform | PLATFORM-062/105 (part) | Job variants: retention `target` (also AUDIT_EVENT), escalation `max`, HCM `dry_run`, `max_messages`. E-mailed and user-scheduled reports are not built (A-1810) |
| Audit | PLATFORM-073, viewers | Filters (action prefix, from, to), paging, CSV export (formula-neutralised, audited), security summary page, retention target with 90-day floor |
| IAM | PLATFORM-139 | Administrator count and MFA indicator (A-740: second administrator, no break-glass account) |
| Privacy | PLATFORM-122/123 | CONSENT and PRIVACYREQ kinds (HTTP: `/api/privacy/docs/{kind}`), PURPOSE and NOTICE refs, overdue list and page |
| Drill log | PLATFORM-128/129 | DRILL kind (module `ops`, served by `/api/privacy/docs/DRILL`, code in `platform.privacy` because `platform.ops` cannot depend on records) and system-page indicator |
| Documents | PLATFORM-057 | `OutputArchiveApi` / `OutputArchive`: append-only archive of issued output on the content-addressed blob store, hash re-checked on read, admin page; wired for HR letters; invoices and POs are for the FI/SD/MM owners to call `archive()` |
| Calendar | PLATFORM-119 | Shared `Ics.events` (multi-day and timed events); course-session invitation and own approved leave as .ics; page `/hcm/calendarfiles` |
| UI | PLATFORM-103 | Dashboard layout editor (Arrange: show/hide, up/down, save for me, save for everybody with `iam.setting.publish`, reset) |
| UI | PLATFORM-100 | Saved views for every titled DataTable: sort, filters, hidden columns, page size (Views popover; lazy loaded) |
| UI | PLATFORM-142 | Route-change announcement through a polite live region; a11y suite covers all new routes (142 passes in light and dark) |

## Migrations
hcm V4 (indexes), audit V2 (`audit.purge_before`, guarded delete), `deploy/postgres/roles.sql` (EXECUTE on the purge function for the runtime role). No new schema.

## New permissions needing role seeding (integrator)
hcm.compoff.expire, hcm.preboardlink.manage, hcm.nurturecampreport.read, hcm.countrydata.report, hcm.letter.generate, hcm.retentionreport.read, hcm.w3jobs.run, hcm.employeemaster.gaps, hcm.candidate.import, hcm.empskill.import, hcm.nurturecamp.* (read/create/update/approve/run), hcm.hrletter.* (incl. issue), audit.event.export, audit.security.read, privacy.request.report, privacy.docs.access, privacy.consent.* (incl. withdraw), privacy.privacyreq.* (incl. handle), privacy.purpose.*, privacy.notice.*, ops.drill.* (read/create/update/signoff), documents.archive.read. Existing permissions reused by new endpoints: hcm.session.read, hcm.self.read.

## New switches (all default off)
hcm.compoff.expiry_enforce, hcm.preboarding.link_enabled, hcm.nurture.campaigns_enabled, hcm.countrydata.report_enabled, hcm.letters.enabled, hcm.master.completeness_enabled, hcm.retention.report_enabled, hcm.leave.special_types_enabled, privacy.consent.enabled, privacy.requests.enabled, ops.drill.enabled, documents.archive.enabled. Values with a default of "none": audit.retention_days (unset), ops.drill.max_age_days (0), iam.admins.minimum (2).

## Not built (and why)
| Row | Reason |
|---|---|
| PLATFORM-018 SAML/LDAP, 058 print queue, 070 archiving of old data | Infrastructure (task rule) |
| PLATFORM-054/056/055, 098, 080/079, 077, 094, 003, 032, 083-086 | Open approvals A-1201, A-1204, A-1203, A-1200, A-1206/A-1812/A-2014, A-1804/A-1807, A-2013/A-2015 |
| PLATFORM-067, 121 alert delivery; 062, 105 e-mailed and scheduled reports | A-1209, A-1810 open |
| PLATFORM-101, 102, 106, 107, 108 | A-1202 open (report/query builder, custom fields, hooks, objects); saved views (100) is built |
| PLATFORM-053 workflow designer | A-1809 open |
| PLATFORM-063 job run-as | Needs a design decision first: A-2291 |
| PLATFORM-097 virus scan | A-2000 (scanner product) |
| PLATFORM-017 OIDC live test, 126 pen test and dependency scan, 131 load test, 130 scaling, 143 TypeScript client, 141 offline | Need a real IdP, external testers, a real deployment, or are not wanted yet; nothing to build without them |
| PLATFORM-125 more encryption | A-2012 (key owner, rotation) |
| PLATFORM-089, 092; PLATFORM-029/030/031 | Not started rows that need statutory constants or belong to other module owners |
| HCM-010, 012, 044, 049, 054, 055, 066, 070, 080, 089, 099, 103-106, 117 | Payroll, statutory or external service rows (A-1600, A-1601, A-1624) |

## Verification
- Stand-in suite: 1544 passed, 0 failed, 291 classes (baseline 1527/289). New test classes: HcmW3Test (10), W3PlatformTest (8).
- PostgreSQL: PostgresW3Test passes (audit purge function and guard, typed filters, hcm V4 indexes, archive on real record tables); db-roles.sh passes with new checks (the runtime role cannot delete audit rows, even with the purge flag set; it can call `audit.purge_before` only above the 90-day floor); flyway-all (30 modules, 112 files) and jdbc-typed (0 failed) pass; tx-mandatory-check shows only the known WmOpsController.submit.
- Frontend: vitest 365 passed (48 files plus); vite build clean; Playwright w3platformpages 9 passed, a11y 150 (all new routes, light and dark), shell 19, tiles 6, dashboards 8; every other suite re-run after the DataTable change: all pass except `finance` (one step, "vendor open items: state does not leak", fails identically on main 88c412e) and `ai` (flaky: passed on retry).
