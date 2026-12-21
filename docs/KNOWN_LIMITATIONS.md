# Known limitations (honest list, wave 7)

Read this before promising anything to the pilot team. "Verified" means executed in this repository's test setup; see `STATUS.md` for the method.

## Evidence gaps (most important)
- **The Spring Boot application has never been started, and `mvn verify` has never run here.** The back end is compiled and tested through an stand-in harness (real services, controllers and Jdbc stores; stubbed Spring and a psql-backed JdbcTemplate on real PostgreSQL 16). `docs/MVN_FIRST_RUN.md` lists what to expect on the first real build. Plan time for fixing first-run problems (wiring, Flyway on boot, security configuration).
- Flyway migrations are applied and checked by scripts against PostgreSQL 16, not by Flyway itself.
- The browser tests run against the harness server, not a Spring Boot instance.

## Scope
- Backlog at the time of writing: 97 DONE, 52 IN_PROGRESS, 24 PARKED, 6 TODO (`backlog.csv`).
- **Not built**: India GST e-invoicing, e-way bill, GST returns (FI-008, FI-009, MM-012, MM-013, SD-005, SD-006). Tax is entered, not computed for statutory filing.
- **Payroll**: structure only (HCM-024/025). No payroll run, statutory deductions or payslips. Not needed by the pilot.
- **Extended warehouse management and transportation management** are parked. Production planning (PP) and quality (QM) were un-parked on 2026-12-08 (wave 9b, Chairman's instruction) and are in scope for UAT with stand-in evidence only; plant maintenance, PLM and warehouse management remain parked.
- Reporting is basic: no utilisation/margin analytics beyond the listed reports; no BI connector.
- Mobile support is limited to the documented mobile pages.

## Data migration
- No seeded role holds `migration.import.*` except Administrator; create a role for the migration team. `migration.demo.manage` is reserved and unused.
- Importers calling the document engine run module business-rule hooks at commit, not in the check (see `DATA_MIGRATION_GUIDE.md` section 4).
- No rollback for chart accounts, finance setup, stock and employees.
- The opening-stock importer has no PostgreSQL test (it is covered by the in-memory harness). The employee importer likewise.
- Posted data is immutable; wrong production loads are corrected by reversal, not edit.
- Limits: 20,000 rows / 8 MB per batch.

## Demo data
- Removal is a baseline restore, not a delete (immutable ledger, global number ranges).
- The loader was tested on the in-memory harness only, never on a real Spring Boot instance or PostgreSQL.

## Operations
- `ops/backup.sh` and `ops/restore.sh` are proven on PostgreSQL 16 with local object storage (`ops/restore-drill.sh`). The S3 path (aws CLI) and the GCS path are **untested**; GCS needs `gsutil rsync` by hand. Encryption with gpg is written but untested.
- No WAL archiving / point-in-time recovery in the scripts; use your managed database's PITR or pgBackRest (see `DEPLOYMENT.md`). Recovery point with the scripts alone is the last backup.
- Secrets and keys, and configuration bundles, are not part of the backup script.
- `ops/healthcheck.sh` is a simple probe, not a monitoring system; metrics and logs are described in `DEPLOYMENT.md`.
- Helm, Terraform and Compose files were reviewed but never run in this environment.

## Security
- Pen test, dependency scan on the real build and a third-party review have not been done. Compliance notes are in `docs/compliance/`.
- OIDC integration is untested against a live identity provider.

## What the screens now say (wave 8, WP-16)
- Modules EWM, TM, PM, PLM and WM show "Not part of your pilot - schema retained, no support". The list is the setting `MODULE_PARKED`; removing a module from it removes its banner (presentation only; the module's endpoints are not disabled). PP and QM were taken off the default list on 2026-12-08 (wave 9b); listing them again parks them again.
- An amber state (Not configured, No adapter installed, Not transmitted) always shows its reason and the approval that is missing. E-invoice and e-way bill requests are recorded only; no reference number is ever produced.
- Pay runs cannot be created outside the development profile while only the placeholder payroll engine exists (A-606).
- Career sites, Outbound requests and the supplier portal tile are hidden (`NAV_HIDDEN`, default `/src-portal,/hcm/careersite,/hcm/outbound`) (A-741).

## PP and QM after wave 9b (no longer parked)
- Everything new is behind flags that are off by default (PP: `pp.terminal.enabled`, `pp.reversal.enabled`, `pp.backflush.enabled`, `pp.order.close_enabled`, `pp.mrp.exceptions_enabled`, `pp.mrp.firming_enabled`, `pp.rework.replan_mrp`; QM: `qm.dynmod.enabled`, `qm.decision.auto_ncr`, `qm.spc.ruleset`, ...). Decisions A-900..A-907 and A-920..A-929 are OPEN.
- PP not built: goods-receipt reversal, reversal in TECO, scrap posting or scrap account (A-902), automatic capacity levelling (A-907), offline tablet/PWA, camera/RFID/machine/IoT capture (stubs), notification delivery (A-30). Shop-floor evidence covers keyboard-wedge/handheld scanners only.
- QM not built: manual instrument lockout (A-929), plans by material group, no shipped sample tables (A-921), return-to-vendor movement and credit notes for supplier claims (A-923), warranty accrual (A-928), language-model clustering (A-927, statistical TF-IDF only), real vision provider (A-926), e-signature on certificates (A-925).
- All evidence is stand-in harness evidence; no Maven, Spring, Flyway-on-boot or real browser against a deployed system.

## Gap waves A1 and A2 (2026-12-09)
- These waves (finance and controlling, commercial, people and platform, ledger dimensions, payables, GST, revenue and billing) were built and merged after the last Maven-free evidence set; they are **unproven under real Maven, Spring, Jackson, Flyway and the pgjdbc driver**, like everything else here.
- Every new capability is off by default and several refuse to switch on until a professional sign-off is recorded (`tax.rules_signed`, `fi.revenue.method_signed`, foreign-currency payables). GST rates, codes and rules ship empty.
- GST determination applies only to purchase-order invoices, sales billing and sales credit memos. Vendor invoices without PO, vendor memos, service invoices and memo requests still use typed tax (A-1380, A-1336).
- Not built: cash discount posting, dunning fee and interest postings, labour and WIP into the ledger, year-end by dimension, document splitting, contract allocation and variable consideration, e-invoice, e-way bill and GST returns, report builder, global search, PDF fonts. See `docs/gap/OPEN_APPROVALS_AFTER_A2.csv`.

## Gap waves B1 and B2 (2026-12-10)
- Wave B1 and wave B2 (FI, CO, PS, CRM, SD, MM, SRC) are **unproven under real Maven, Spring, Jackson, Flyway and the pgjdbc driver**, like waves A1 and A2. Every new capability is off by default; the evidence is the stand-in harness, real PostgreSQL steps and Playwright against the harness.
- Printed purchase-order PDF does not show the new order texts, incoterm, place and ship-to (A-1520). The overdue-delivery job `mm-overdue` does nothing until `alphavyne.jobs.mm-overdue.company-code` is set (A-1521). The GST engine is not wired to vendor invoices without a purchase order, vendor credit and debit memos or revenue service invoices (A-1380, A-1522).
- Not built: evaluated receipt settlement, receipts without order, split valuation and special stock (need accounts), auctions (SRC-016), the FI rows that need the chartered accountant's rule (A-1417), the sales organisation structure of SD-010 and the rows that depend on it (A-1436), cheque printing and positive-pay file, reclassification posting for regrouping. Per-row lists: `docs/gapB1/NOTES.md`, `docs/gapB2/NOTES.md`, `docs/gapB2/MMSRC_NOTES.md`.
- Release criteria and authorisation limits are an extra authority check over the platform approval chains, not a chain replacement (A-1501).

## HCM gap waves B1 and B2 (2026-12-10)
- Unproven under real Maven, Spring, Jackson, Flyway and the pgjdbc driver, like the earlier waves. Every new HCM capability is off by default; evidence is the stand-in harness, real PostgreSQL (`PostgresHcmB1Test`) and Playwright against the harness.
- Payroll and statutory work is not built: payroll engine, payslips, statutory deductions and returns, leave encashment, full and final settlement, government identifiers and statutory registers (A-1600, A-1601). Bank accounts are stored without a number-format rule.
- Not built: attachments on the person (HCM-016) and candidate CVs and duplicate detection (HCM-056) (A-1615), read log of sensitive HR data (HCM-025, A-1614), compa-ratio and pay ranges (HCM-085, A-1623), offer e-acceptance (HCM-059), data subject export and erasure actions (A-1605), external candidate access for pre-boarding, mileage and per-diem rates (HCM-102), global mobility, time terminals, job board posting, SCORM hosting and equity (A-1624).
- Workforce projection (HCM-096) is headcount only, no cost. Compensatory-time expiry is recorded, not enforced. Recovery of unreturned assets from a settlement is not built. Rehire links a new record to the earlier stint and applies no service-continuity rule (A-1618).
- The default roles EMPLOYEE and MANAGER gained self-service permissions in `PermissionSync`, but roles that already exist in a database keep what they have: an administrator must add the new codes (the role matrix `docs/ROLE_PERMISSION_MATRIX.md` lists them).

## Gap wave W1: FI, CO, PS, CRM, SD, MM, SRC (2026-12-11)
- Unproven under real Maven, Spring, Jackson, Flyway and the pgjdbc driver. Every new capability is off by default; evidence is the stand-in harness, real PostgreSQL (`PostgresW1FinCoTest`, `PostgresWaveW1Test`, `PostgresW1CommitmentsTest`) and Playwright against the harness.
- Commitments: requisition and order lines count for cost centres and projects only when `mm.w1.line_cost_objects` and the consumer switch are both on. Internal-order commitments (A-1708) and commitments by G/L account (FI-136) are not built. A goods receipt on a cost-object goods line books nothing to the cost object (A-1762). An approved requisition whose cost object was entered while the switch was on cannot be converted after the switch is turned off (the order refuses cost objects).
- Availability (CO-024) is a report with levels, not a posting block; no thresholds ship. Scheduled CO runs never release a costing run; ABC runs are not scheduled.
- Prices: price per N units and graduated scales are rounded to the minor unit (A-1757). Order lines rejected on a foreign-currency order are refused (A-1759). Combined invoices and split criteria are not built (A-1760).
- Authorisation by sales area fails closed: with `sd.auth.enabled` and no rows only holders of `sd.auth.all` (administrator) can work. Territory, automation and incompletion rules ship empty.
- Vendor tax data, material types and alternative units are stored, not validated or used for conversion (A-1766). Open GR/IR is not loaded (A-1765). Supplier surveys are internal entry only; the award optimiser is a greedy proposal (A-1768, A-1769).
- Report schedule mail: recipients and allowed domains are a decision (A-1706). Existing roles in a database keep their permissions; the matrix `docs/ROLE_PERMISSION_MATRIX.md` lists the new codes.

## Gap wave W1: platform (2026-12-11)
- Unproven under real Maven, Spring, Jackson, Flyway and the pgjdbc driver. Every tool is off by default; evidence is the stand-in harness, real PostgreSQL (`PostgresW1Test`: access store, recursive composite roles, settings store, partner change store) and Playwright against the harness (`w1admin`).
- Personal-data detector: it does not name the data A-23 says is never collected (`Wave9PrivacyTest` scans the source for those words), so such fields are not flagged by name; a person can tag one by hand. Decision A-1805.
- Subject erasure covers platform log, refusal and notification rows of a named person only; accounts and posted business documents are never erased. Retention periods (30, 180, 90 days) are placeholders (A-1800, A-1801). No correction or portability flow.
- Server-side sessions fail closed: switching them on signs everyone out once and a local token issued before the switch is refused. No cap on concurrent sessions. Group mapping never maps ADMIN; SCIM is not built.
- Calendar: no holiday content ships; HCM and PP keep their own holiday lists and do not read the shared calendar. Output determination (notify) and job parameter variants exist, but no document module calls the former and no job reads the latter yet. E-mailed reports are not built (A-1810).
- Preferences (language, locale, date format, time zone) are stored per user but not applied across the application; dashboard layouts have a backend only; no translation library; no DMS folders or versions (PLATFORM-096).
- Alerts: business gauges and five Prometheus rules exist, the SIEM feed is a pull endpoint; no delivery channel (A-1209).
- Shared rate limiter applies to limiters built on the common `SlidingWindow` (customer portal); the careers limiter keeps its own copy. It fails closed if the database is unreachable.
- Hourly leave (HCM-037) is single-day, 15-minute steps, charged in half days rounded up; 8 hours per day is a placeholder (A-1806). Headcount cost (HCM-096) uses the planner's own average cost; it never reads salary or payroll (A-1621 open).
- Existing databases keep the roles they have: new permissions are not added to roles that already exist. The `platform.sh` bad-scope-type check changed: since iam V5 any upper-case dimension name is a valid scope type, so the check now uses a malformed name.

## Gap wave W2: FI, CO, PS, CRM, SD, MM, SRC (2026-12-11)
- `PlannedRequirements` (MM-029) still has no implementation and fails closed. File handling for SRC-019/031 and CRM-036 now works on the document store (see the platform wave 2 section) once `documents.dms.enabled` and the module switch are on.
- The service entry booker (PS-051) books at the purchase order price only and is refused when a sheet's price differs, or when `mm.ses.required` sheets are missing.
- Rebate accrual (SD-028) is reported, not posted; settlement creates a draft credit memo.
- Existing databases keep their roles: the new permissions are not added to roles that already exist; an administrator must grant them. Held-back permissions are administrator only.
- No UI pages for supplier e-mail invites, file upload or portal invoice lines (API only).
- `mm.msme.days` ships as 0, so MM-084 overdue tracking returns nothing until it is set. The payment reference in `PayablesApi` is the FI payment entry's reference, or its number when it has none.
- Every W2 switch ships off; none has run under real Spring, Jackson or a deployed stack.

## Gap wave W2: platform and HCM (2026-12-11)
- No malware scanner ships (A-2000): with `documents.upload.scan_required` on (default) every upload is refused, so the document store and the file rows of HCM, CRM and Sourcing do nothing until a scanner is connected or the switch is turned off on purpose.
- Field encryption covers only the HCM bank account. Other personal fields, storage encryption at rest and TLS are not part of it. A lost key cannot be recovered.
- The read-access log covers reads through the document engine and the bank-account reveal; custom controllers are not hooked (HCM-025 partly built). Nothing is logged until `privacy.readlog.kinds` is set.
- Service accounts, SCIM (Users only, no Groups endpoint), emergency access, webhooks, inbound messages, the BI feed and approval by link have only been exercised on the stand-in harness; none has met a real identity provider, mail relay or external host. Approval by link opens only for the same signed-in approver; a decision without a sign-in is not possible.
- No translated text ships (A-2013); preferences (theme, density, landing page, language) apply at sign-in only. No dashboard layout editor. Fiscal year variants are not used by any posting rule.
- Existing databases keep their roles: the new permissions are not added to roles that already exist; an administrator grants them.
- Offer acceptance by link is internal evidence, not a qualified e-signature (A-2009). Comp-off expiry is recorded, not enforced (HCM-040). The payroll, statutory and integration rows of HCM wave B2 stay approval-only or infrastructure-bound (list in the register sheet 'B2 remaining (PLATFORM, HCM)').
- Not built in PLATFORM B2: SAML and LDAP (018), print queue (058), archiving (070), currency conversion rule (089), statutory payroll reports (092).

- Gap wave W3 (16 Dec 2026): everything new is off by default and not proven under Maven or real Spring. Fi V39 posting events have no account mapping, so CO/PS settlement to the ledger, intercompany recharge and WIP postings are refused until the owner maps them. No FI event exists for MM revaluation (A-2231): a standard price change cannot post until `mm.revaluation.event` is defined, and a posted price change cannot be reversed. Capitalisation to a fixed asset directly is refused (settle through an AuC); AuC cost lines carry no ledger dimensions; CO and MM values may differ by at most one minor unit. Not built: true document splitting (FI-008), foreign-currency and index-linked leases, GST on asset sale, bank connectivity and rate feed (FI-099, FI-163), sales-tax engine (FI-130), transfer pricing (CO-032), material ledger (CO-038), special stock and consignment (MM-060), intercompany billing (SD-062), job run-as (PLATFORM-063), virus scan (PLATFORM-097).
- Gap wave W4 (16 Dec 2026): everything new is off by default and not proven under Maven or real Spring. Production planning and quality: availability check at release covers materials only (no capacity or tool check); no scheduled MRP run (no service principal, A-2477); net change planning and special procurement not built (A-2478); the automatic usage decision is a service, job and button and is not wired into saving results; MM's automatic inspection lot does not set the batch. Plant maintenance: no returns of unused parts, permits (WCM), external services, mobile entry or configurable order types; the settlement run uses the existing settlement path and is administrator only until assigned. Product lifecycle: no co-products, CAD, AI extraction, recipes or e-signature; planning reads the lowest un-ranged alternative BOM (A-2581). Warehouse: no wave or two-step picking, handling units, FEFO or batch bin stock (bin stock has no batch), no physical-inventory difference posting, labels are PDF with Code 39 only; opening bin stock load is checked against Materials stock and held back. Commercial: ERS makes drafts only (no self-billing text or GST, A-1506); revaluation proposal is a draft and posting waits for A-2231; text-only item categories, weight-based delivery split, CO-PA ledger and carrier label formats are not built; bid files need a SrcFiles adapter and are not virus scanned; survey and invitation e-mails need a mail provider. The print endpoints (PM, PLM, WM) have no page. PP and QM pages were not covered by new Playwright suites.

