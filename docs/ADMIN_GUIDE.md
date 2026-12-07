# Administrator guide

For the person who runs AlphaVyne for the pilot (Alphaxine: a SAP / IT consulting services firm, no payroll, no GST e-invoicing). Deployment, configuration variables and hardening are in `DEPLOYMENT.md`; this guide covers what an administrator does in the product and with the scripts in `ops/`.

## 1. Admin Console
Open `/admin` (permission `admin.console.access`). Sections:

| Section | Use it to |
|---|---|
| Organisation | Company codes, plants, cost centres, org units (also loadable by CSV, see `DATA_MIGRATION_GUIDE.md`) |
| Users & roles | Create users, assign roles and org scopes (company code / plant), switch users off, reset passwords |
| Number ranges | Document number ranges per kind (ranges are global, a used number is never reused) |
| Master data | Business partners, materials, reference lists |
| Finance setup | Company code finance setup, fiscal years and periods, exchange rates |
| Account determination | Which account each posting event uses (for example the inventory-adjustment GAIN account) |
| Module configuration, Config items | Per-module switches and tables |
| Approval chains | Maker-checker chains per document kind (purchase order, vendor invoice and others) |
| Separation of duties | Rules that stop one person doing two conflicting steps |
| Security policy | Password rules, MFA, session limits |
| AI settings | Optional assistant features; off unless configured |
| Audit log | Search who did what (every write is audited); `BATCH_*` events are data migration |
| CSV import (older) | Simple master-data CSV load; prefer **Data migration** for the pilot |
| Data migration | Staged, validated, auditable loads with rollback where possible |

## 2. Roles for a services firm
Shipped roles are listed with every permission in `ROLE_PERMISSION_MATRIX.md` (regenerate it after changes with `node ops/permission-matrix.mjs`; it is generated from the permission providers, so it cannot drift from the code). Suggested mapping for Alphaxine:

| People | Roles | Scope |
|---|---|---|
| Finance lead / controller | the finance roles in the matrix, plus period-close | company code |
| Project managers | project-system and timesheet-approval roles | company code |
| Sales / account managers | CRM and sales roles | company code |
| Purchasing | MM purchasing role; **not** the invoice-posting role | company code |
| HR (no payroll) | HCM roles for employee records, leave, recruiting | company code |
| Approvers (second pair of eyes) | APPROVER | company code |
| Data-migration team (temporary) | a custom role with the `migration.import.*` rights and only the importers they need | remove after cut-over |
| Auditor | AUDITOR (read, audit log, `migration.import.read`) | all |

Rules of thumb: give the smallest role that works; every approval chain needs at least two different people; the administrator account is for administration, not daily work; switch accounts off instead of deleting (history keeps the user). Turn on MFA for every user with finance, HR or admin rights (Security policy).

## 3. Month-to-month routine
- Daily: `ops/healthcheck.sh` from the scheduler (exit 0 OK, 1 WARNING, 2 CRITICAL). Look at failed outbox events in Admin Console > System if the probe warns.
- Daily: `ops/backup.sh` (see `PILOT_RUNBOOK.md` section 5).
- Weekly: Audit log review for permission and role changes; stuck approvals (Approval chains).
- Monthly close: finance lead closes fiscal periods (Finance > Periods); reconcile AR/AP control accounts with the open-item lists (Finance > Reconciliation).
- Quarterly: restore test (`ops/restore-drill.sh` on a scratch server, or `ops/restore.sh` into a scratch database) and record the elapsed time as the measured RTO; recertify roles.

## 4. Things that cannot be undone
- Posted accounting documents are immutable (database triggers). Correct by reversal.
- Used document numbers are never reused.
- Fiscal periods, once closed and followed by further closes, are not reopened casually; follow the finance lead's procedure.
- The restore script drops a database only with `--replace` and `AV_CONFIRM_REPLACE=yes`.

## 5. Configuration transport
Signed configuration bundles (Admin Console, needs `CONFIG_TRANSPORT_KEY`) move setup between a sandbox and production. Export one after each configuration change and keep it with the backups; they are not covered by `ops/backup.sh`.

## 6. Support information to collect
Application version, the request id shown in an error message, the audit log entry, `ops/healthcheck.sh` output, and (for data problems) the migration batch number with its error report. Never send real personal data in a ticket.
