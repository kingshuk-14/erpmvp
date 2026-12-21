# Disaster recovery runbook and drill log (PLATFORM-129)

Scope: loss of the database, the object store or the whole region. Complements `docs/DEPLOYMENT.md` section 8 (backup, restore, DR) and the scripts `ops/backup.sh`, `ops/restore.sh`, `ops/restore-drill.sh`. The RPO and RTO are targets the business confirms (proposed in A-247: RPO 24 h, RTO 8 h); nothing here promises them.

## 1. Roles
| Role | Does |
|---|---|
| Incident lead | Declares the disaster, decides restore point, owns the clock and the log |
| Database owner | Restores or promotes the database, runs the checks in section 3 |
| Platform owner | Object store, secrets, deployment (`helm upgrade`, `MIGRATIONS_MODE=skip`) |
| Business owner | Accepts the restore point (what was lost), approves the go-live of the recovered system |

## 2. Decision path
1. Is the application down only (database healthy)? Redeploy the last good image, do not restore.
2. Is data damaged (bad import, deleted rows)? Restore to a scratch instance at the last good point, extract the rows, repair forward. Posted financial data is never edited: reverse and re-post.
3. Is the database lost? Promote the replica or restore the latest backup (point in time if available). Note the recovery point and tell the business owner what time window of entries must be re-keyed.
4. Is the region lost? Follow `docs/DEPLOYMENT.md` section 9 (DR region), then section 3 below.

## 3. After any restore (must all pass before users are let in)
- Start the back end with `MIGRATIONS_MODE=skip` against the restored database; `/actuator/health/readiness` is UP.
- Sign in; Admin Console > System shows no CRITICAL indicator (outbox backlog drains, dead events are reviewed).
- Ledger integrity check (hash chain) is green.
- Open a document that has an attachment (object store reachable).
- Numbering: the next document number of each range is higher than the highest issued one (the restore point may be older than numbers already handed out on paper: ask the business owner).
- Re-enable jobs (`alphavyne.jobs.enabled`) last, so no job runs on a half-checked system. The outbox redelivers at least once; subscribers are idempotent.

## 4. Quarterly drill
Run `ops/restore-drill.sh` against a restored copy of production-size data (a small demo set measures only the script). Record the result below and the measured RTO. A drill that is not recorded did not happen.

| Date | Who | Data size | Restore point age | Database restored in | Whole recovery (start of drill to checks green) | Checks | Findings and actions |
|---|---|---|---|---|---|---|---|
| (first real drill: owner to fill in) | | | | | | | |

## 5. Evidence status
The scripts ran on a stand-in host with a small demo data set (see DEPLOYMENT.md section 8). No drill has run on a real deployment; the table above is deliberately empty.
