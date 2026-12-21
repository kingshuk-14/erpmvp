# Wave 1 (A1 + B1), module PLATFORM: build notes

Branch `gapW1-platform` (worktree w56), from main 5ab9b8e. Status: about 18 commits; see the lists below. Everything not listed under a built section is NOT built.
Nothing is pushed. `docs/APPROVALS_REQUIRED.md`, openapi, client and role matrix are untouched (integrator).

## Built (backend; stand-in suite green, 1308 tests / 236 classes before the last small edit)

| ID | What | Switch (default off) | Where |
|---|---|---|---|
| PLATFORM-065/066/068 | Application log lines, grouped server errors (fingerprint = exception class + first app frame, acknowledge, reopen on a new occurrence) | `ops.log.enabled` | ops `AppLogService`, `OpsController` `/log`, `/errors`, `/errors/{id}/ack` |
| PLATFORM-069 | Refusal (HTTP 403) log with the missing permission | `ops.log.enabled` | `/denials` |
| PLATFORM-070 | Support-reference trace: everything recorded under one request id | `ops.log.enabled` | `/trace/{requestId}` |
| PLATFORM-072 | Slow statement hook on record-store list queries | `ops.slow_query.threshold_ms` (0 = off) | `SlowStatements`, `AppLogService.slow` |
| PLATFORM-067/121 (metrics part only) | Micrometer business gauges (system status, jobs failed/stale, indicators) | `ops.metrics.business_enabled` | `BusinessMetrics`. NO delivery channel (A-1209 open) |
| PLATFORM-122 | Retention run for log, errors, refusals, job runs, read notifications | `privacy.retention.enabled`; per-class days in config | privacy `RetentionService`, `RetentionJob`, `/api/privacy/retention` |
| PLATFORM-124 | Personal-data inventory (tagged / undecided / suspect / stale) | none (read only) | `PrivacyService.inventory`, RefKind PII_FIELD in new schema `privacy` |
| PLATFORM-125 | Subject access report and erasure | erasure: `privacy.subject.erase_enabled` | `/api/privacy/subject`, `/subject/erase` (audited with counts only) |
| PLATFORM-002 | Composite roles (transitive, acyclic, never ADMIN), SoD re-check | none (empty = no change) | iam `AccessService.setIncludes`, migration iam V5 |
| PLATFORM-011 | "Why was I denied": roles that grant / would grant a permission | none | `/api/iam/explain` |
| PLATFORM-013 | Access-review campaigns: snapshot, reviewer is never the subject, confirm/revoke, close with apply | none (a campaign is started by hand) | `/api/iam/recert` |
| PLATFORM-019 | IdP group to role mapping (never ADMIN, never touches unmapped roles) | `iam.group_mapping.enabled` | `/api/iam/group-mapping` |
| PLATFORM-022 | Server-side sessions, idle timeout, revoke, revoke on password reset | `iam.session.tracking_enabled`, `iam.session.idle_minutes` | `/api/iam/sessions`; fail closed (a local token issued before the switch is refused) |
| PLATFORM-023 | Last sign-in, failed sign-ins, locked and inactive users | `iam.activity.inactive_days` | `/api/iam/activity` |
| PLATFORM-003 (part) | Extra scope dimensions an administrator may assign (COST_CENTRE, PROJECT, ...) | `iam.scope_types.extra` | `IamService.checkScopes`. The document-field rule that USES the scope is NOT built |

New permissions: ops.log.read, ops.log.manage, ops.denial.read, privacy.retention.read/run, privacy.subject.read/erase, privacy.inventory.read, privacy.tag.read/update, iam.useractivity.read, iam.explain.read, iam.composite.read/update, iam.groupmap.read/update, iam.recert.read/manage/review, iam.session.read/revoke.

Migrations used: iam V5 (`w1_access_tools`: widens the scope-type check, adds user_activity, app_session, role_include, group_role, recert_campaign, recert_item), privacy V1 (new schema `privacy`, record table). Verified: all migrations apply in runner order (`db-tests/flyway-all.sh`, 29 modules). Registered `privacy` in DatabaseMigrations.MODULES, db-roles.sh, pg-stores.sh and the ModuleBoundaryTest schema map.

Tests added: `gapw1/W1OpsPrivacyTest` (4), `platform/iam/internal/W1AccessTest` (9). Test double `InMemoryAccessStore`, registered in `InMemoryStores` (one line, merge hot spot).

Decision to flag: the personal-data "suspect field" detector does NOT list the words for the data A-23 says are never collected, because `Wave9PrivacyTest` scans the source for them. Fields of that kind are therefore not flagged by name; a person tagging a field in PII_FIELD still can.

## Built in later slices (all behind switches that default off unless noted)

| ID | What | Switch / where |
|---|---|---|
| 006 field masking, 007 own-row scope, 093 field patterns per country, 003 scope-field rule, 038 external numbers, 036 module activation per company, 137 duplicate keys | `RecordRules` SPI (`records.api`) called from `DocEngineImpl`; rules are CONFIGURATION lines (`ConfiguredRecordRules`), nothing ships. Masked fields are restored on update. | `records.*` config keys in `RecordsConfigKeys`; empty = no change |
| 137/138 partner governance | Duplicate check (off/warn/block) and four-eyes change requests on business partners (approver is never the requester, direct PUT refused when on) | `masterdata.duplicates.mode`, `masterdata.change_approval.enabled`; masterdata V3 `partner_change`; `PartnerGovernanceService` |
| 039 | Number-range exhaustion indicator | numbering `NumberingIndicator` |
| 059 | Excel (.xlsx) export, no library (`XlsxOut`), also "Export Excel" in the document list | `format=xlsx` on records export |
| 075 (partly) | Importers for users, number ranges, approval chains, notification templates and rules | `UserImporter`, `NumberRangeImporter`, `ApprovalChainImporter`, `NotifyImporters` |
| 082 | Configuration diff before a transport import | `POST /api/config/transport/diff` |
| 083/085/086/100/103 (partly) | Per-user settings: preferences (language, locale, date format, number grouping, time zone), saved views, dashboard layouts, shared items need `iam.setting.publish` | iam V6 `user_setting`; `/api/me/settings`; UI page `/preferences` (preview only, not applied app-wide) |
| 110 | OData-style list query ($filter, $orderby, $top, $skip, @count) | `GET /api/records/query/{module}/{kind}` |
| 117 | Bell polling (60 s) and a toast on new notifications | frontend ShellBar |
| 121 (feed) | SIEM pull feed of audit events | `GET /api/audit/feed`; no delivery channel (A-1209) |
| 022 | Sign-out endpoint ends the caller's own server-side session | `POST /api/auth/logout` |
| 141 | Installable app manifest with shortcuts (offline for general screens not built) | `public/manifest.webmanifest` |
| Prometheus | Five alert rules for the business gauges (rules only, no delivery) | `deploy/prometheus/alphavyne-alerts.yml` |
| Admin Console UI | `/admin/log`, `/admin/data-protection`, `/admin/access` (shared Tile components only) | `admin/*.jsx`, `w1Logic.js` |
| HCM-037 | Hourly leave: dayPart HOURS with `minutes`, single day, 15 minutes up to less than a day; balance charged in half days rounded up once per status | `hcm.leave.hourly_enabled`, `hcm.leave.hours_per_day` (8, placeholder, A-1806) |
| HCM-096 | Headcount COST projection from the planner's own `avgMonthlyCost` and `costPerHire` on the plan scenario (never reads salary or payroll); adds `cost` and `cumulativeCost` per month | existing `hcm.workforce_forecast.enabled`; A-1621 stays open |

| 130/133 | Shared (database) rate limiter behind the common `SlidingWindow`: one advisory lock per key, window pruning, fail closed if the database is unreachable. Applies to every limiter that uses the common class (customer portal); the careers limiter keeps its own copy in hcm (not changed, other owner) | `ops.ratelimit.shared_enabled`; ops V2 `rate_hit`; `JdbcRateLimitStore` |
| retention of iam data | Targets IAM_SESSION (ended sessions, default 90 days) and IAM_RECERT (closed review campaigns, default 0 = keep: audit evidence) | `iam.session.retention_days`, `iam.recert.retention_days`; run only with `privacy.retention.enabled` |
| 048 | Parallel approval levels: consecutive chain steps with the same `group` are open together; mode ANY (first approval completes the group) or ALL (every level, always by different people) | `workflow.parallel_levels.enabled`; policy A-1809; the chain importer does not take group/mode yet |
| 033/094/119 | New module `calendar` (schema `calendar`, V1): calendars with weekly days off and holidays as reference data, working-day counting, holiday importers (CSV), ICS file per calendar and year; shared `common.calendar.Ics` writer. NO holiday content ships (A-1206). No module uses the calendar yet (HCM and PP keep their own holiday lists) | `/api/ops/calendars/{code}/holidays|working-days|ics` (controller lives in the calendar module); permission `calendar.calendar.use`; named `SharedCalendarService` because pp has a `CalendarService` bean |
| 055 | Output determination: rules per document type, company, country and channel (PRINT, EMAIL, PORTAL) with the most specific rule winning; endpoint `GET /api/notify/output`; importer. No document module calls it yet | notify reference kind OUTPUT_RULE; permission `notify.output.resolve` |
| 062/105 (mechanism) | Saved parameter variants per scheduled job and "run with variant"; the parameters are visible to the job only through `common.jobs.JobParameters` during that run. No existing job reads parameters yet. E-MAILED REPORTS NOT BUILT (needs a decision on recipients and report content, A-1810) | `/api/ops/jobs/{name}/variants`; permission `ops.jobvariant.manage` |
| 075 REF_ANY | One importer for any reference kind (module, kind, code, name=value pairs), needs the kind's own update permission | records `RefAnyImporter` |
| 121 UI | Security events card on the Log and errors page (from the audit feed, iam module, security-relevant actions) | needs `audit.event.read` |

Migrations used: iam V5, V6; privacy V1 (new schema); masterdata V3; ops V2; calendar V1 (new schema, registered in DatabaseMigrations, db-roles.sh, pg-stores.sh and the ModuleBoundaryTest schema map). HCM: none. Verified with `db-tests/flyway-all.sh` (96 files apply in runner order).
Tests added since: `W1AccessTest` (10), `W1SettingsTest` (3), `W1RecordRulesTest` (6), `W1PartnerGovernanceTest` (2), `W1NumberingIndicatorTest`, `W1PrometheusRulesTest`, `W1ImportersTest` (3), `W1XlsxTest`, `W1ConfigDiffTest` (2), `W1AuditFeedTest`, `W1DocQueryTest` (3), `PostgresW1Test` (JdbcAccessStore, recursive composite-role query, settings store, partner change store; in `pg-stores.sh`), HCM steps in `HcmA1ScenarioTest` and `HcmB1Test`, vitest `w1Logic`, `prefsLogic`, `notifyLogic`, Playwright `frontend/e2e/w1admin.e2e.mjs` (10 steps).
Last full stand-in run: 1340 passed, 0 failed, 252 classes (baseline 1295 / 234). Shell, a11y, tiles, p2p Playwright suites green; vitest 328 passed.

## Partly built / known gaps
- 083 UI translation and 084 multi-language master data texts: only the language preference is stored; no translation library.
- 103: dashboard layouts have a backend only; no layout editor in the UI.
- Preferences are not applied app-wide yet.
- `jdbc-typed.sh` not run. `tx-mandatory-check` lists only `WmOpsController.submit -> ScanService.submit` (WM, not mine).
- Setter injection with `@Autowired(required=false)` is NOT wired by the stand-in harness (MiniContext); use constructor injection where a controller needs a collaborator.

## Not built (remaining list, in the order I would take it)
096 DMS folders and versions (documents module only holds the document-flow graph and a blob store; a folder/version model with upload endpoints needs a storage decision); 083/084 UI and master-data translation (language preference only); 103 dashboard layout editor in the UI and applying preferences app-wide; e-mailed reports (062/105); calendar adoption by HCM/PP; group/mode column in the chain importer.
Evidence only (no code): 142 (a11y suite exists), 143 (deliberate difference A-07), 131 (never run), 129.

## Waiting on approval (excluded on purpose)
- A-1200: PLATFORM-077 demo-data removal.
- A-1201: PLATFORM-054, 056 PDF layouts and fonts.
- A-1202: PLATFORM-101, 102, 106 report builder and custom fields (107 custom logic and 108 custom objects are treated the same).
- A-1203: PLATFORM-080 environments and registry.
- A-1204: PLATFORM-098 global search.
- A-1209: the delivery part of PLATFORM-067/121 (alert channel). Gauges are built without a channel.
- A-1206: PLATFORM-094 holiday list content (only the mechanism may be built).
- A-1436 / SD-010: PLATFORM-030.
- Owned by other agents: PLATFORM-029 (purchasing org, MM), 031 (controlling area, CO).
