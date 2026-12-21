# Pilot runbook: Alphaxine (services firm, Kolkata)

Scope of the pilot: finance, projects and timesheets, CRM and sales billing, procurement, HR without payroll. Out of scope: payroll, GST e-invoicing, manufacturing. Companion documents: `ADMIN_GUIDE.md`, `DATA_MIGRATION_GUIDE.md`, `QUICK_START.md`, `KNOWN_LIMITATIONS.md`, `DEPLOYMENT.md`.

Roles in this runbook: **Owner** (programme lead), **Admin** (platform administrator), **Finance lead**, **Migration team**.

## 1. Go-live checklist
Do not go live until every line is ticked and dated.

Platform
- [ ] First real build done (`MVN_FIRST_RUN.md`): `mvn verify` green, application starts, Flyway ran on a scratch database.
- [ ] Production secrets set from a secret store: `JWT_SECRET`, `MFA_ENCRYPTION_KEY`, `CONFIG_TRANSPORT_KEY`, `BOOTSTRAP_ADMIN_PASSWORD` (changed at first login). Copies stored in a sealed place separate from backups.
- [ ] TLS, hardening checklist of `DEPLOYMENT.md` section 11 done; MFA enforced for admin, finance, HR.
- [ ] Monitoring: `ops/healthcheck.sh` scheduled, alert on exit 1 and 2 reaches a person.
- [ ] Backup scheduled and **one restore test passed in the last 7 days**, elapsed time written down.
- [ ] **Restore tested before go-live (A-09).** The RPO 24 h / RTO 8 h targets are conditional on this: until a restore from a real backup has been timed and signed off by the IT/Infra lead, the targets are not promised.
- [ ] Two administrators exist, each with MFA; the MFA recovery codes are held offline by two different people. Fallback is a DBA password reset under change control (ticket plus a second approver, audited). There is no break-glass account.
- [ ] Secrets, TLS and encryption at rest confirmed as in section 10.
- [ ] Customer portal stays off until Infra confirms the WAF in writing (section 11).
Business
- [ ] Company code, fiscal years, periods back to the oldest open item, chart of accounts, exchange rates, number ranges, account determination approved by the Finance lead.
- [ ] Users created, roles and scopes reviewed against `ROLE_PERMISSION_MATRIX.md`; approval chains have two distinct people; separation-of-duty rules reviewed.
- [ ] Dress rehearsal of the cut-over (section 3) on a sandbox with a copy of real structure and **fictional or consented data**, reconciliation passed.
- [ ] Users trained with `QUICK_START.md`; a named support person per module.
- [ ] `KNOWN_LIMITATIONS.md` read by the Owner and the Finance lead; workarounds for GST invoicing and payroll agreed in writing.
- [ ] Rollback decision point and owner agreed (section 3, step 10).

## 2. Environments
Sandbox (rehearsals, training, demo data) and production, separate databases and separate secrets. Never load the demo data (`DEMO_DATA.md`) into production.

## 3. Cut-over (go-live weekend)
Timeline assumes a month-end cut: legacy books closed, opening balances as at the last day of the closed month.

**Go-live gate bootstrap (A-812, before the first start).** Outside the dev profile the application refuses to start while `fi.migration.go_live_gate` is off for any company code, and the Admin Console cannot be reached before the first start. After the migration job has run and before the application pods start, the DBA writes the configuration row once, under change control (scope `*` covers every company code; the statement was applied against the migrated `config` schema on PostgreSQL 16):

```sql
INSERT INTO config.config_item (key, scope, version, status, value, comment, created_by, created_at, activated_by, activated_at)
VALUES ('fi.migration.go_live_gate', '*', 1, 'ACTIVE', 'true'::jsonb, 'A-812 go-live gate on before the first start', '<dba login>', now(), '<dba login>', now());
```

With the gate on, no posting is accepted in a company code until its opening-balance reconciliation is signed off (MIGRATION and OPENING documents are exempt). This includes a test company code: the smoke test of step 8 can post only after that company's reconciliation is signed, or must be done on the sandbox. Decision for the owner, see STATUS.md open items.

1. T-7d: freeze master-data changes in the legacy system; final extract rules agreed.
2. T-1d: confirm backups run; take a manual backup of the empty production database (`ops/backup.sh`); this is the clean baseline for rollback.
3. T0, legacy close: finance lead signs the legacy trial balance, open AR/AP lists, and stock list (if any). Freeze them as CSV files; record checksums (`sha256sum`).
4. Load in the order of `DATA_MIGRATION_GUIDE.md` section 2: organisation and cost centres, finance setup, partners, chart, opening balances, open items, employees. Each file: check, fix, commit; keep the batch numbers.
5. Reconcile: trial balance equals the legacy trial balance; AR/AP control accounts equal the open-item lists; migration clearing account is zero; employee count equals HR's list. Finance lead signs the reconciliation sheet.
6. Take a backup labelled "post-load" (`ops/backup.sh`) and copy it off the server.
7. Revoke the migration role; delete the loaded CSV files from working folders.
8. Smoke test with real users: post and reverse a test journal in a **test company code** (not the live one), raise a timesheet, a purchase order with approval, a lead.
9. Open to users. Hypercare for two weeks: daily 15-minute stand-up, issue list, daily backup check.
10. **Rollback decision**: until the first real business transaction is posted, rollback is cheap: restore the baseline backup of step 2 (`AV_CONFIRM_REPLACE=yes ops/restore.sh --from <baseline> --target-db <db> --replace`) and reload. After real postings exist, do not restore over the database; correct by reversal and fix forward.

## 4. Daily and weekly operations
| When | Who | What |
|---|---|---|
| Daily | Admin | Check the `healthcheck.sh` alert history, backup success, failed outbox events |
| Daily (hypercare) | Finance lead | Review postings of the day, open approvals |
| Weekly | Admin | Audit log review, user changes, disk growth |
| Monthly | Finance lead | Close the period, reconcile AR/AP |
| Quarterly | Admin | Restore test, role recertification, dependency updates |

## 5. Backup and restore with the ops scripts
Back up (nightly, from a host that reaches PostgreSQL and the object store):
```
PGHOST=... PGUSER=... PGPASSWORD=... PGDATABASE=alphavyne \
STORAGE_BACKEND=local STORAGE_LOCAL_DIR=/srv/alphavyne/objects \
BACKUP_DIR=/var/backups/alphavyne BACKUP_KEEP=14 ops/backup.sh
```
Each backup directory holds `db.dump`, the object archive, `SHA256SUMS`, a manifest, per-table row counts and the ledger head of every company code. Copy the directory off the machine (another site or bucket); a backup on the same disk is not a backup.

Restore (into a **new** database; this is also the restore test):
```
ops/restore.sh --from /var/backups/alphavyne/av-<timestamp> --target-db alphavyne_restore --objects-to /tmp/objects_restore
```
It verifies the checksums, restores, compares every table's row count and each company's ledger chain head with the manifest, checks the immutability triggers exist, and restores objects. A damaged backup is refused. To replace the live database (disaster only, back end stopped): add `--replace` and `AV_CONFIRM_REPLACE=yes`.

Restore test, quarterly: run `ops/restore.sh` into a scratch database, start the back end against it with `MIGRATIONS_MODE=skip`, sign in, run the ledger integrity check, open a document with an attachment, note the elapsed time. The full scripted drill on a throw-away PostgreSQL is `ops/restore-drill.sh` (verified on PostgreSQL 16.15).

Not in the script: secrets and keys, configuration bundle export, WAL/PITR, GCS and S3 untested (see `KNOWN_LIMITATIONS.md`). Recovery point is therefore the last nightly backup unless the managed database offers PITR; agree that with the Owner (suggested pilot target: RPO 24 h, RTO to be measured in the first restore test).

## 6. Upgrade
Follows `DEPLOYMENT.md` section 9. In short: read the release notes and migrations; take a backup (`ops/backup.sh`) and verify it with a restore into a scratch database; upgrade in a sandbox first; deploy; smoke test (readiness, sign-in, a reversible test posting in the test company code); keep the pre-upgrade backup until the next period close. If a migration was not expand-only, rolling back the application needs the restore.

## 7. Monitoring
`ops/healthcheck.sh` checks readiness (`HEALTH_URL`), database, newest backup age (default 26 h), disk space, data-migration batches stuck in COMMITTING, failed outbox events. Example cron:
```
*/5 * * * * HEALTH_URL=http://backend:8081/actuator/health/readiness PGDATABASE=alphavyne BACKUP_DIR=/var/backups/alphavyne /opt/alphavyne/ops/healthcheck.sh || /opt/alphavyne/notify.sh
```
Application metrics and JSON logs: `DEPLOYMENT.md` section 4.

## 8. Incident basics
| Symptom | First action |
|---|---|
| Users cannot sign in | Readiness probe; database reachable; identity provider; MFA key unchanged |
| Posting fails with "period" | Fiscal period not open or missing (Finance > Periods) |
| A document waits for approval | Chain needs a second user with the right role and scope |
| Imbalance or hash-chain alert | Stop postings, take a backup, do not edit rows, escalate |
| Disk full | Free space, check backup directory and object store growth |
| Data loaded wrongly | `DATA_MIGRATION_GUIDE.md` section 5 |

## 9. Sign-off
| Item | Name | Date |
|---|---|---|
| Reconciliation signed | Finance lead | |
| Restore test passed (RTO recorded) | Admin | |
| Go-live approved | Owner | |

## 10. Secrets, TLS and encryption (A-09, A-740)
- Secrets: AWS Secrets Manager (`ap-south-1`) in the cloud; on premises `systemd-creds`, readable by root only. No secret in an image, in the repository or in a values file. Owner: the IT/Infra lead (`<IT/Infra lead name>`).
- TLS: 1.2 is the floor, 1.3 preferred, set at the TLS terminator (ingress-nginx ConfigMap `ssl-protocols: "TLSv1.2 TLSv1.3"`, or the load balancer policy; verify on the real host with an external scanner). HSTS is sent on the public host: the front-end nginx adds `Strict-Transport-Security` when the terminator sends `X-Forwarded-Proto: https` (checked by `deploy/lint/nginx-edge-check.sh`). Confirm the header in a browser after go-live.
- Encryption at rest: SSE-KMS with a customer-managed key for S3 and EBS/RDS storage; MinIO server-side encryption on premises.
- Admin access: two administrators with MFA at go-live, recovery codes offline with different people; DBA reset under change control as the fallback. No break-glass account.
- RPO 24 h, RTO 8 h, conditional on a restore tested before go-live (checklist, section 1).

## 11. Customer portal: caveats and allow-list (A-821, A-822)
- Rate limits are per process, so the effective limit multiplies with the number of replicas. The WAF carries the authoritative limit.
- The external session cap is 30 minutes.
- Set `sd.portal.trust_proxy=true` only where the WAF/CDN sets `X-Forwarded-For` and strips client-supplied values; otherwise leave it false.
- The portal stays off (`sd.portal.enabled=false`) until Infra confirms the WAF in writing.
- Allow-list (`sd.portal.allowed_customers`, empty by default): start with two customer accounts chosen from the top ten by revenue, each with a named relationship owner (`<relationship owner>`). The Head of Delivery approves every addition (four-eyes on each addition). Configuration four-eyes is global only (`alphavyne.config.four-eyes` / `CONFIG_FOUR_EYES`), not per key: turning it on applies to all configuration changes, so decide that for the whole system.
- First logins of portal accounts force a password change before anything else is reachable (A-820).

## Platform wave 1 additions (before enabling any of them)
- After the upgrade run the migration job once (`MIGRATIONS_MODE=only`), then re-run `deploy/postgres/roles.sql` as the bootstrap user so that the runtime user holds the grants on the new `privacy` and `calendar` schemas (`db-roles.sh` proves this on a scratch database). Without it the first call to `/api/privacy/...` or `/api/ops/calendars/...` fails with a permission error from PostgreSQL.
- Existing roles keep their permissions; grant the new platform permissions deliberately (see ADMIN_GUIDE 5b). Switch on one tool at a time, starting with `ops.log.enabled`. `iam.session.tracking_enabled` signs everyone out once: choose the time (A-1802). Do not enable `privacy.subject.erase_enabled` or `privacy.retention.enabled` before A-1800 and A-1801 are answered.

## Platform wave 2 additions (before enabling any of them)
- Nothing from this wave is needed for the pilot; all switches are off. Before turning on the document store, decide on the malware scanner (A-2000) and on the object store backup (DEPLOYMENT section 7 and 14). Before field encryption: name the key owner, store the key in the secret store, take a database backup, switch on `hcm.bank.encrypt_enabled`, run the one-time migration, then check one employee's bank details in the HCM page.
- Grant the held-back permissions (SCIM, bank encryption migration, legal hold, service accounts, emergency access, webhooks) to a named person for the task only; existing databases keep their roles.
- Webhooks and SCIM: test against a sandbox endpoint first; the first real call is the test of the signature and of the allow-list.
