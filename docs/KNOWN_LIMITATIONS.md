# Known limitations (honest list, wave 7)

Read this before promising anything to the pilot team. "Verified" means executed in this repository's test setup; see `STATUS.md` for the method.

## Verification gaps (most important)
- **The Spring Boot application has never been started, and `mvn verify` has never run here.** The back end is compiled and tested through an offline stub harness (real services, controllers and Jdbc stores; stubbed Spring and a psql-backed JdbcTemplate on real PostgreSQL 16). `docs/MVN_FIRST_RUN.md` lists what to expect on the first real build. Plan time for fixing first-run problems (wiring, Flyway on boot, security configuration).
- Flyway migrations are applied and checked by scripts against PostgreSQL 16, not by Flyway itself.
- The browser tests run against the harness server, not a Spring Boot instance.

## Scope
- Backlog at the time of writing: 97 DONE, 52 IN_PROGRESS, 24 PARKED, 6 TODO (`backlog.csv`).
- **Not built**: India GST e-invoicing, e-way bill, GST returns (FI-008, FI-009, MM-012, MM-013, SD-005, SD-006). Tax is entered, not computed for statutory filing.
- **Payroll**: structure only (HCM-024/025). No payroll run, statutory deductions or payslips. Not needed by the pilot.
- **Extended warehouse management and transportation management** are parked. Manufacturing, quality, plant maintenance and PLM exist but are not part of the services pilot.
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
- Modules EWM, TM, PP, QM, PM, PLM and WM show "Not part of your pilot - schema retained, no support". The list is the setting `MODULE_PARKED`; removing a module from it removes its banner (presentation only; the module's endpoints are not disabled).
- An amber state (Not configured, No adapter installed, Not transmitted) always shows its reason and the approval that is missing. E-invoice and e-way bill requests are recorded only; no reference number is ever produced.
- Pay runs cannot be created outside the development profile while only the placeholder payroll engine exists (A-606).
- Career sites and Outbound requests are hidden from the HCM menu (`NAV_HIDDEN`); the supplier portal tile is still shown (A-741).
