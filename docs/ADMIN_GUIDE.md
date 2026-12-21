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
- Daily: `ops/healthcheck.sh` from the scheduler (exit 0 OK, 1 WARNING, 2 CRITICAL). If the probe warns, open Admin Console > System (permission `ops.system.read`): it lists the health indicators (outbox backlog and dead events, mail channel, notifications) with the worst first, and the scheduled jobs with their last outcome, failures and a run-now button (`ops.job.run`, audited). A job that the timer runs on this installation shows STALE when it has not run for `ops.jobs.stale_after_intervals` of its own intervals (default 5).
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

## 5a. E-mail channel (WP-08, off by default)
Admin Console > Configuration items, keys `mail.*`: `mail.enabled` (false), transport (`SMTP` or `HTTP` relay), host, port, TLS mode (`STARTTLS`, `IMPLICIT`; `NONE` only for a loopback host), user name, and the password as a secret reference (`mail.smtp.password_ref`, for example `env:MAIL_SMTP_PASSWORD`; a literal password is refused). One sender identity per kind (`mail.sender.purchase_order`, `.offer`, `.hr_notice`, `.alert`) and an optional reply-to; a kind without a sender identity is refused. `mail.internal_domains` lists your own domains: alerts and HR hand-offs (`mail.alert.recipients`, `mail.handoff.*_to`) go only to those. `mail.daily_cap` (500) and `mail.body_retention_days` (30).
Admin Console > Mail delivery log shows every message (sent, failed, suppressed) with the reason, lets you retry a failure and send a test message. A failed message never marks its document as sent. Nothing is sent to a supplier or candidate unless a person presses send on the document. See DECISIONS 2026-12-08 (WP-08) and approvals A-800 to A-803.

## 5b. Platform tools (gap wave W1 platform, every switch off by default)
Admin Console pages `/admin/log` (application log, grouped server errors with acknowledge, refusals, trace by support reference, security events), `/admin/data-protection` (personal-data inventory, retention preview and run, subject access report and erasure) and `/admin/access` (composite roles, "why was I denied", access-review campaigns, IdP group mapping, sessions, user activity). Each tool needs its own permission; the risky ones (`privacy.subject.read`, `privacy.subject.erase`, `privacy.retention.run`, `privacy.tag.update`, `ops.log.manage`, `iam.composite.update`, `iam.groupmap.update`, `iam.recert.manage`, `iam.session.revoke`, `iam.setting.publish`, `masterdata.change.approve`) are held by ADMIN only until an administrator grants them (`PermissionSync.W1P_HELD_BACK`); the read side goes to the configuration manager, the second pair of eyes (`masterdata.change.approve`, `iam.recert.review`) to the approver and manager roles, the shared calendar (`calendar.calendar.use`) to every employee. Roles that already exist in a database keep their permissions: grant the new codes by hand (the matrix `docs/ROLE_PERMISSION_MATRIX.md` lists them).
Switches (Admin Console > Configuration items): `ops.log.enabled`, `ops.slow_query.threshold_ms`, `ops.metrics.business_enabled`, `ops.ratelimit.shared_enabled`, `privacy.retention.enabled` (with per-class days), `privacy.subject.erase_enabled`, `iam.session.tracking_enabled` (signs every user out once when switched on), `iam.session.idle_minutes`, `iam.group_mapping.enabled`, `iam.activity.inactive_days`, `iam.scope_types.extra`, `masterdata.duplicates.mode`, `masterdata.change_approval.enabled`, `workflow.parallel_levels.enabled`, `hcm.leave.hourly_enabled`, `hcm.leave.hours_per_day`, and the `records.*` rule lines. Open decisions: A-1800..A-1812 in `docs/APPROVALS_REQUIRED.md`.

## 5c. Platform wave 2 (documents, access tools, integration, encryption, translations; every switch off by default)
Admin Console pages (new sections): Documents, Service accounts, Emergency access, Webhooks, Inbound messages, Legal holds, Read log. Everything below is a configuration item (Admin Console > Configuration items); nothing is on until you turn it on. The matching permissions are administrator only; grant them deliberately (roles `iam.scim.provision`, `hcm.bankencrypt.run`, `documents.dms.manage`, `privacy.legalhold.manage`, `iam.svcaccount.manage`, `events.webhook.manage` and the others in `PermissionSync.W2P_HELD_BACK`). Existing databases keep their roles, so grant them to a role by hand.
- **Documents** (`documents.dms.enabled`): folders (the folder path is its number; a folder may demand an extra permission), documents with versions that are never deleted, check-out and check-in. Limits: `documents.dms.max_bytes`, `blocked_extensions`, `allowed_content_types`, `max_versions`. Uploads need a malware scanner: with `documents.upload.scan_required` (default true) and no scanner installed every upload is refused; setting it to false is a decision (A-2000). The same store keeps files on HR documents and candidates (`hcm.attachments.enabled`) and on CRM and Sourcing documents (`crm.files.enabled` with `crm.files.max_bytes` and `crm.files.content_types`; `src.files.enabled` with `src.files.max_bytes` and `src.files.content_types`).
- **Service accounts** (`iam.svcaccount.enabled`): create one, copy the secret when it is shown (it is never shown again), exchange it for a short token at `/api/auth/service-token`. A service account never holds ADMIN or a role with the admin console permission.
- **SCIM** (`iam.scim.enabled`): the endpoint is `/api/iam/scim/v2/Users`. The identity provider authenticates as a service account whose role holds `iam.scim.provision`. `iam.scim.group_roles` maps group names to roles (empty: new users get no roles; ADMIN can never be mapped); a delete only deactivates. Test with your own identity provider before relying on it (A-2011).
- **Emergency access** (`iam.firefighter.enabled`, `iam.firefighter.roles`, `iam.firefighter.max_minutes`): a person requests a role for a limited time with a reason, a different person approves, a third person reviews the activity afterwards.
- **Webhooks** (`events.webhooks.enabled`): nothing is sent until `events.webhooks.topics_allowed` and `events.webhooks.allowed_hosts` list what may leave; https only. The signing secret is a secret reference, never typed in. Failed deliveries are retried with back-off, then set aside as dead letters (requeue on the page). **Inbound messages** (`events.inbound.enabled`, `events.inbound.channels`): duplicates are dropped by channel and message id; failures can be reprocessed or set aside.
- **Legal hold**: a person with `privacy.legalhold.manage` places a hold on a subject or record; lifting needs a second person. While a hold applies, the erasure and retention runs refuse. **Read log** (`privacy.readlog.enabled`, `privacy.readlog.kinds`, `privacy.readlog.retention_days`): who read which sensitive record; a reviewer signs off; heavy readers are flagged.
- **Field encryption key handling** (`secrets.field.enabled`, `secrets.field.keys`, `secrets.field.active_key`): each key is a line `id=SECRET_REFERENCE` (for example `k1=aws-sm:alphavyne/field-k1`); the key itself (32 random bytes, base64) lives only in the secret store and is read when needed. To rotate: add a new key line, set it as active, then run the migration again. Never delete an old key while rows written with it exist; a lost key makes those values unreadable and nothing can recover them. Back the keys up with the other keys (DEPLOYMENT section 13). The only field encrypted today is the HCM bank account: turn on `hcm.bank.encrypt_enabled` (saving is refused while no key works), then run the one-time migration `POST /api/hcm/w2/bank/encrypt-existing` (permission `hcm.bankencrypt.run`); until it has run, plain and encrypted values are both readable.
- **Translations** (`iam.uitext.*`, `iam.mastertext.*` for the configuration manager): Admin Console > Reference data > Screen texts (`UI_TEXT`: key, language, text) and Master data texts (`MASTER_TEXT`). Language codes are `en`, `hi`, `bn` or with a region (`hi-IN`); the region text wins over the language text, and a missing text shows the English original. The menu key is the route, for example `nav:/hcm/employee`. No text ships: someone has to supply and review the languages (A-2013). Each user picks the language, theme, density and landing page under My preferences; they apply at sign-in.
- **Fiscal variants and shared calendar for Finance and HCM** (`fi.fiscal.variant`, `hcm.calendar.code`): leave empty to keep today's behaviour; a name that does not exist is refused, not ignored (A-2014).
- **Approval by link** (`workflow.approval_link.enabled`, `workflow.approval_link.valid_hours`, `workflow.approval_link.secret_ref`): the link only opens for the same signed-in approver; with no signing secret it refuses. **Offer acceptance by link** (`hcm.offer.e_acceptance.enabled`): internal evidence, not a qualified e-signature (A-2009).

## 6. Support information to collect
Application version, the reference shown at the end of an error message ("Reference for support: ...": the request id; every response also carries it in the `X-Request-Id` header, error bodies carry it as `requestId`, and every log line of that request starts with it in brackets, so support can find the exact request), the audit log entry, `ops/healthcheck.sh` output, and (for data problems) the migration batch number with its error report. Never send real personal data in a ticket.
