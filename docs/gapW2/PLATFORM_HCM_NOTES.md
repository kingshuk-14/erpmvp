# Wave 2 (PLATFORM + HCM): build notes

Branch `gapW2-platform-hcm` (worktree w59), from main b7971cb. Nothing is pushed. `docs/APPROVALS_REQUIRED.md`, openapi, client and role matrix are untouched (integrator). Approvals raised: `PLATFORM_HCM_APPROVALS.md` (A-2000 to A-2009).
Stand-in suite: see 'Verification state' (baseline main 1402 / 262). All switches default off.

## Built (backend, with tests)

| ID | What | Switch | Where |
|---|---|---|---|
| PLATFORM-096 | Document store: folders (path = number, inherited access permission), documents, versions (never deleted), check-out / check-in; generic file attachments guarded by the owning module (fail closed); size, extension and content-type limits | `documents.dms.enabled`, `documents.upload.scan_required` (A-2000) | documents `DmsService`, `DocumentsController` (`/api/documents`), migration documents V2 |
| PLATFORM-043 / HCM-025 | Read-access log through the document engine (get and list), summary, reviewer sign-off, retention target, heavy-reader flag; HCM reviewer view `/api/hcm/w2/accesslog` | `privacy.readlog.enabled` and its kinds (A-2001) | privacy `ReadLogService`, `ReadAccessSink` hook in `DocEngineImpl` |
| PLATFORM-019 (service accounts) | Client-credentials accounts, hashed secret shown once, short tokens, never ADMIN | `iam.svcaccount.enabled` (A-2002) | iam `ServiceAccountService`, `/api/auth/service-token` |
| PLATFORM-010 | Emergency access: requested, approved by another person, time-boxed permission overlay, activity review by a third person | `iam.firefighter.enabled` (A-2003) | iam `FirefighterService` |
| PLATFORM-112 | Outbound webhooks: HMAC signature, secret by reference, allow-lists, retries with back-off, dead letter, requeue, test | `events.webhooks.enabled` (A-2004) | events `WebhookService`, job `webhook-deliver` |
| PLATFORM-111 | Inbound messages: dedupe by channel and message id, process, reprocess, set aside | `events.inbound.enabled` (A-2005) | events `InboundService` |
| PLATFORM-104 | Paged change feed per record kind for BI (cursor), honours export guards, permissions and masking | `records.feed.enabled` (A-2006) | records `RecordFeedService`, `/api/records/feed/{module}/{kind}` |
| PLATFORM-073 | Retention targets for outbox, webhook deliveries, inbound messages | per-class days (A-2007) | events `EventsRetention` |
| PLATFORM-072 | Legal hold: erasure and retention runs refuse while a hold applies; four-eyes lift | always enforced once a hold exists (A-2008) | privacy `LegalHoldService` |
| HCM-085 | Compa-ratio against pay-grade midpoint (basis points), aggregates per grade; individual rows only with the second switch and all-scope; no salary constants | `hcm.comparatio.enabled`, `hcm.comparatio.individual` | `HcmW2Service.compaRatio`, `/api/hcm/w2/comparatio` |
| HCM-102 | Per-diem and mileage rate tables (reference data, effective-dated) and lookup | `hcm.rates.enabled` | `PERDIEM_RATE`, `MILEAGE_RATE` ref kinds, `/api/hcm/w2/rates/*` |
| HCM-016 / 056 | Files on employee documents and candidates (CVs) through the documents attachments; HR guards by scope | `hcm.attachments.enabled` | `HcmAttachmentGuards` |
| HCM-056 | Candidate duplicates report (same phone or e-mail) and optional warn / block on create | `hcm.candidate.duplicate_mode` (off, warn, block) | `HcmW2Service` |
| HCM-115 | Data subject export (excludes grievances, 360 answers, exit interviews) and erasure after retention, no legal hold, ERASURE request in progress, terminated person | `hcm.dsar.export_enabled`, `hcm.dsar.erase_enabled`, `hcm.dsar.erase_fields` | `/api/hcm/w2/dsar/{employee}/*` |
| HCM-059 | Offer acceptance by one-time link (hash stored, typed name must match, used once) | `hcm.offer.e_acceptance.enabled` (A-2009) | `OfferLinkController` (`/api/public/offers/{token}`), link creation `/api/hcm/w2/offers/{offer}/link` |

Tests: W2DmsTest 7, W2ReadLogTest 5, W2AccessTest 5, W2IntegrationTest 5, W2WebhookHttpTest 1, W2PlatformTest 4, HcmW2Test 6.

## New permissions needing role seeding (not seeded here)
documents.dms.read/write/manage, documents.attachment.use, privacy.readlog.read/review, privacy.legalhold.read/manage, iam.svcaccount.read/manage, iam.firefighter.request/approve/review/read, events webhooks/inbound permissions (EventsW2Permissions), records.feed.read, hcm.comparatio.read, hcm.accesslog.read, hcm.ratelookup.read, hcm.dsar.export, hcm.dsar.erase, hcm.candidateduplicates.read, hcm.offerlink.create, iam.scim.provision, hcm.bankencrypt.run. Approval-link endpoints use the existing workflow.inbox.read; translation endpoints are authenticated-only; translation tables use iam.uitext.read/update and iam.mastertext.read/update (granted to the configuration manager in PermissionSync).

## Migrations used
documents V2 only (documents.record). Other new data uses existing per-module record stores. No change to hcm migrations.

## Built in the second pass (same branch)

| ID | What | Switch (default off) | Where |
|---|---|---|---|
| PLATFORM-125 | Field encryption service: AES-256-GCM, keys named in configuration and read from the secret store at the moment of use, value bound to its field, key rotation, fail closed (feature off, no active key or unreadable key: refuses to store or show). NOT yet applied to any field: a module opts a field in by calling `FieldCipher`; the document engine is not hooked (risky without a data-migration plan) | `secrets.field.enabled`, `secrets.field.keys`, `secrets.field.active_key` | secrets `FieldCipher`, `AesFieldCipher` |
| PLATFORM-022 | Limit on concurrent sessions: a new sign-in ends the oldest beyond the limit | `iam.session.max_concurrent` (0 = none; needs session tracking) | iam `AccessService.onSession` |
| PLATFORM-032 | Fiscal year variants as reference data (first month, regular periods dividing 12, special periods, year number by start or end) and a period lookup; NO posting rule, Finance does not use it yet | none (reference data) | calendar `FISCAL_VARIANT`, `/api/ops/calendars/fiscal/{variant}/period?date=` |
| PLATFORM-075 | DOC_DRAFT importer: any document header as a draft through the engine (kind's create permission; no lines; no rollback) | importer permission | records `DocDraftImporter` |
| PLATFORM-062/105 | Job variants now read by two existing jobs: `batch` for `outbox-dispatch` (1 to 5000) and `webhook-deliver` (1 to 2000); a bad value fails the run. E-mailed reports not built (A-1810) | variant per job | `JobParameters.bounded` |
| HCM-025 | Bank-account reveal (`hcm.empbank.reveal`) is written to the read log | `privacy.readlog.enabled` | `ScopeService.setReadLog` |

Frontend (shared Tile/KpiTile components, existing DataTable/Card; no new styles):
- Admin Console: Documents (folders, upload, check-out, check-in, versions, download), Service accounts, Emergency access, Webhooks, Inbound messages, Legal holds, Read log (`admin/W2Pages.jsx`, `admin/DocumentsPage.jsx`, sections added to `admin/sections.js`, routes in `App.jsx`).
- HCM: Compa-ratio, Per diem and mileage rates, Duplicate candidates, Subject export and erasure, Access log, Offer acceptance link (`modules/hcm/HcmW2Pages.jsx`, nav and routes in `HcmApp.jsx`).
- Public: `/#/offer/:token` (`modules/careers/OfferPage.jsx`), anonymous, never sends the session.
- API client `docs/w2Api.js`; pure helpers `admin/w2Logic.js` with vitest `admin/__tests__/w2Logic.test.js`.
- Playwright suite `frontend/e2e/w2platformpages.e2e.mjs` (11 steps).

Notes for the integrator: `App.jsx`, `admin/sections.js` and `HcmApp.jsx` carry small additive edits (merge hot spots). Service accounts cannot hold a role containing `admin.console.access` (and similar), so the e2e creates a dedicated role.

## Built in the third pass (same branch)

| ID | What | Switch (default off) |
|---|---|---|
| PLATFORM-052 | Approval by one-time signed link (HMAC, expiry, same signed-in approver, one decision, fail closed); Approvals page shows the link notice | `workflow.approval_link.enabled`, `valid_hours`, `secret_ref` (A-2010) |
| PLATFORM-019 | SCIM 2.0 Users endpoint `/api/iam/scim/v2/Users` (list/filter, create, get, patch, delete = deactivate), service-account auth, group-to-role mapping, never ADMIN | `iam.scim.enabled`, `iam.scim.group_roles` (A-2011) |
| PLATFORM-125 applied | Bank account encrypted with FieldCipher, dual read, one-time migration endpoint `/api/hcm/w2/bank/encrypt-existing`, export decrypts | `hcm.bank.encrypt_enabled` (A-2012) |
| PLATFORM-032 | `fi.api.FiscalPeriods` lookup over calendar fiscal variants, fails closed if the variant is absent (no posting rule changed) | `fi.fiscal.variant` (A-2014) |
| PLATFORM-033/094 | HCM leave and working-day counting can use the shared holiday calendar (`HolidayCalendar` in calendar.api) | `hcm.calendar.code` (A-2014) |
| PLATFORM-083/084 | Translation tables as reference data, `/api/me/translations`, bundle with region-over-language precedence and fallback; frontend `i18n.js`, menu labels translated, language list on My preferences | no text ships (A-2013) |
| PLATFORM-085/086/103 (prefs) | Theme, density, landing page added to account preferences, validated; `AccountPrefs` applies them at sign-in | per user (A-2015) |
| a11y | 13 new routes added to the accessibility suite | |

## Not built
- 103 dashboard layout editor UI (preferences are applied; the layout editor was not started), 063 pre-boarding external access, 011, 110 beyond the W1 query endpoint, HCM-040 comp-off expiry enforcement (needs a policy value, would be an approval row), and the remaining wave B2 platform and HCM rows still marked Not started in the register. They were not started for lack of budget, not because they are blocked.
- Waiting on approval or infrastructure: 018 (SAML/LDAP), 058 (print queue), 070 (archiving), 089, 092, A-1200, A-1201, A-1202, A-1203, A-1204, A-1206, A-1209, A-1810, A-1805 rows, and the HCM payroll and statutory rows (HCM-010, 012, 044, 049, 054, 055, 062, 066, 070, 080, 089, 099, 102 per register, 103 to 106, 117).
- HCM-025: reads through the document engine and the bank reveal are logged; other custom HCM reads are not hooked.

## Verification state
- Stand-in suite: 1449 passed, 0 failed, 273 classes (baseline main 1402 / 262). New test classes: W2DmsTest 7, W2ReadLogTest 5, W2AccessTest 5, W2IntegrationTest 5, W2WebhookHttpTest 1, W2PlatformTest 5, W2FieldCipherTest 4, W2DocDraftImporterTest 1, HcmW2Test 9, W2ApprovalLinkTest 1, W2TranslationTest 1; added tests in W1AccessTest (session limit) and W1CalendarTest (fiscal variants).
- PostgreSQL (`db-tests/pg-stores.sh`, DB_SUFFIX=w2d): all 42 existing classes pass, and the new `PostgresW2Test` (8 checks: documents.record DMS folders and versions, check-out, attachments through a guard, legal hold, read log, inbound dedupe, outbox retention purge) passes; it is added to the default class list.
- `db-tests/flyway-all.sh` (DB_SUFFIX=w2c): 30 modules, 103 files, PASS. `tx-mandatory-check.sh`: only the known `WmOpsController.submit`.
- Frontend: vitest 346 passed (44 files); vite build OK; Playwright: w2platformpages 11/11, shell 19/19, a11y 114/114, tiles 6/6 (tiles passed on the harness's automatic retry once).
- Not regenerated (integrator): openapi, API client, role matrix.
