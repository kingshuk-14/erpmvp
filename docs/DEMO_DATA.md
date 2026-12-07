# Pilot demo data set (fictional SAP / IT consulting firm)

"Demo Consulting Pvt Ltd (fictional)", company code `DM01`, office `DM10`, INR. Every name, number and e-mail address is invented (`*.example` domains). Meant for training and a rehearsal of the cut-over in a **sandbox**, never in production.

## Load
```
export AV_ADMIN_PASSWORD='...'            # an Administrator
export AV_DEMO_APPROVER_PASSWORD='...'    # password for the user demo.approver that the loader creates (role APPROVER, scoped to DM01)
node ops/demo/demo-data.mjs load   --base https://sandbox.example.internal
node ops/demo/demo-data.mjs status --base https://sandbox.example.internal
```
Needs Node 18+ and a back end reachable at `--base`. The loader works through the public REST API like a person would: it uses the **data-migration importers** for organisation, finance setup, chart account, partners, materials, opening balances, open items and employees, then creates real documents. It is repeatable: importers skip what they already imported, the document part is skipped once the marker purchase order exists. The second person is needed because nobody approves their own order or invoice (maker-checker).

Contents: 1 company code with fiscal year from 2026-04-01; 4 partners (2 clients, 2 vendors); 2 purchasable items; opening bank balance and one opening AR invoice; 6 employees (one contractor) with a reporting line; 3 laptops ordered, received and invoiced; a cloud licence order; a sales lead converted to an opportunity and a won renewal; a fixed-price project with WBS, a cost booking, progress, a milestone billing plan with the first milestone achieved and invoiced; an approved timesheet; a submitted leave request. `status` prints counts and checks that the demo ledger balances.

Tested: `ops/demo/test-demo.sh` loads it twice into the in-memory dev harness (real controllers and services) and asserts the result. Not tested here: against a real Spring Boot instance or PostgreSQL (the back end was never started under Spring in this environment).

## Remove
There is **no supported "delete the demo rows"**: posted accounting documents are immutable and number ranges are global. The supported way back is the baseline restore:
1. Before the first load take a backup of the sandbox database: `PGDATABASE=... BACKUP_DIR=... ops/backup.sh` (keep the directory it prints).
2. Load. Use. Then stop the back end and run `AV_CONFIRM_REPLACE=yes ops/demo/remove-demo.sh --baseline <backup dir> --database <name>` (drops and restores the database: everything created after the baseline is lost).
3. Deactivate `demo.approver` if you restore nothing (Users & roles).
The mechanism (baseline restore leaves no ledger entries and no import batches) is proven on PostgreSQL 16 by `ops/restore-drill.sh` step 7; the demo content itself was not loaded into PostgreSQL in that drill.
`migration.demo.manage` exists in the catalogue for a future in-app loader; no screen or endpoint uses it yet.
