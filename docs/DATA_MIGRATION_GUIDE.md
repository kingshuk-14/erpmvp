# Data migration guide (pilot cut-over)

For the person who moves a customer's opening data into AlphaVyne. The first pilot customer is a services firm (consulting, projects, timesheets, sales, procurement, HR without payroll); the examples reflect that, but the framework is generic.

## 1. How it works
Admin Console, section **Data migration** (needs `migration.import.read` plus the importer's own permission). For every file:

1. Pick the importer. Download its **template** (header row, optionally one example row). Fill it with your legacy data.
2. Upload the file (or paste it). Map your column names to the importer's columns (the page suggests a mapping by name or label).
3. **Check** the file. This is a dry run: nothing is written. Every row is reported valid, invalid (with the reason), or *already imported*. Download the **error report** (CSV), fix the file, upload again, discard the old batch.
4. **Commit** only when there are no invalid rows (a batch with an invalid row is never committed). The result file lists the number each row received.
5. **Roll back** where the importer allows it (table below).

Rules that hold for every importer:
- Files are CSV, UTF-8, comma or semicolon separated, at most 20,000 rows and 8 MB per batch; dates are `YYYY-MM-DD`; amounts are in **major units** (`1234.56`) and are converted by the currency's decimals.
- **Idempotent re-runs.** Each importer has *key columns* (shown on the page). A row whose key was committed earlier is skipped (or reported as an error if you choose "report it as an error"). Uploading the same file twice never creates anything twice. A rolled-back batch frees its keys.
- **Legacy ids.** Business partners, materials and employees carry a `legacyId`. Later files (open items, valuation setup, employees' managers) may refer to the legacy id instead of the new number.
- Every stage, commit, rollback and discard is audited (Admin Console, Audit log: `BATCH_*` events).
- Commit modes: *all rows in one transaction* (default; a failure leaves nothing behind) or *chunks* (large files; a failure keeps the chunks already committed and the batch becomes PARTIAL, the reason is shown; re-commit continues). Importers that post balanced documents (opening balances, open items, stock) are always one transaction.
- The importers call the same services as the screens, so number ranges, org-scope checks, field rules and audit apply. The person importing needs the importer's permission **and** the create permission of what it creates (for example `hcm.employee.create` for employees).
- CSV downloads neutralise spreadsheet formulas (a cell starting with `=`, `+`, `-`, `@` is prefixed with `'`).

## 2. Load order
| # | Importer (code) | Module | Key columns | Permission | Rollback |
|---|---|---|---|---|---|
| 10 | Organisation units (`ORG_UNIT`) | org | type, parent, code | `org.unit.import` | switches units off |
| 12 | Cost centres (`COST_CENTRE`) | org | companyCode, code | `org.unit.import` | switches off |
| 15 | Finance setup of company codes (`FI_COMPANY`) | fi | companyCode | `fi.company.import` | none (a ledger exists from then on) |
| 20 | Business partners (`BUSINESS_PARTNER`) | masterdata | legacyId | `masterdata.import.run` | switches partners off |
| 30 | Materials (`MATERIAL`) | masterdata | legacyId | `masterdata.import.run` | switches off |
| 35 | Material valuation setup per plant (`MATERIAL_PLANT`) | mm | material, plant | `mm.material_plant.import` | none |
| 40 | Chart of accounts (`GL_ACCOUNT`) | fi | code | `fi.account.import` | none (accounts are never deleted) |
| 46 | TDS code, TAN and PAN of vendors and customers (`TDS_PARTY`) | fi | key | `fi.tdsparty.import` | switches assignments off |
| 70 | Opening balances (`OPENING_BALANCE`) | fi | companyCode, postingDate, account | `fi.opening_balance.import` | reverses the documents |
| 75 | Open items AP / AR (`OPEN_ITEM`) | fi | companyCode, kind, partner, documentNo | `fi.open_item.import` | reverses the documents |
| 80 | Opening stock (`STOCK_OPENING`) | mm | material, plant, storageLocation, batch | `mm.stock_opening.import` | none |
| 90 | Employees (`EMPLOYEE`) | hcm | legacyId | `hcm.employee.import` | none (use Terminate) |

A services firm usually skips `MATERIAL_PLANT` and `STOCK_OPENING` unless it stocks hardware.

## 3. Finance cut-over in detail
1. **Fiscal periods.** `FI_COMPANY` creates the fiscal periods from `firstFiscalYear`. Create them back to the **oldest open item** you will import: an open item is posted on its original document date so ageing is preserved, and posting needs an existing, open period.
2. **Chart.** Load additional accounts with `GL_ACCOUNT` (6 digits, first digit 1-5, under an existing group account, with an Ind AS and a US GAAP reporting line). Create one **migration clearing account** (for example `329900`, equity, "Data migration clearing").
3. **Opening balances** (`OPENING_BALANCE`): the legacy trial balance, one balanced document of type MIGRATION (numbers `MG...`; earlier loads keep type OPENING, `OB...`) per company code and date. Debits must equal credits per company code and date; the ledger's own dry run reports the imbalance on the rows. **AR and AP control accounts are refused**: their balances arrive as open items so the sub-ledger and the ledger agree. Put the total of the open items on the clearing account in this file, with the opposite sign of what the open items import will use, so the clearing account nets to zero.
4. **Open items** (`OPEN_ITEM`): one row per open invoice (positive) or credit memo/advance (negative). Offset lines go to the clearing account. After both loads: the AR/AP control accounts equal the sum of the open items, the clearing account is zero, and the trial balance equals the legacy trial balance. Reconcile and have the finance lead sign the result (see the runbook).
5. **Opening stock** (`STOCK_OPENING`, only if you hold stock) posts through the normal stock movement. The ledger side is the inventory-adjustment posting rule: its **GAIN** account receives the other side of the value. Point that account at the migration clearing account for the load (Account determination), then restore it. Each company/plant/location/date becomes one posted `INITIAL_STOCK` movement.
6. Tax is entered, not calculated, and there is no GST e-invoicing or return filing (see `KNOWN_LIMITATIONS.md`): carry tax balances in the opening trial balance on the tax accounts.

### 3a. Extract specifications (what the legacy export must contain)
Every importer serves its own template (**Download template**, with or without an example row). The legacy side must deliver:
| Extract | Load with | Notes |
|---|---|---|
| Customers with GSTIN | `BUSINESS_PARTNER` | optional columns `gstin` (shape and check character verified, stored as the tax id when `taxId` is empty) and `pan` (shape, and consistency with the PAN inside the GSTIN) |
| Vendors with TAN and TDS code | `BUSINESS_PARTNER` then `TDS_PARTY` | the partner master has no TDS fields; `TDS_PARTY` takes party (number or legacy id), PAYABLE/RECEIVABLE, TDS code (the signed table must be loaded first, `TDSCODE`), validity, TAN, PAN, PAN furnished |
| Employees with grade | `EMPLOYEE` | `grade` is an optional column |
| Chart-of-accounts mapping | `GL_ACCOUNT`, and the `account` column of the reconciliation trial balance | legacy account to new account; several legacy accounts may map to one new account |
| Trial balance | `OPENING_BALANCE` (and the reconciliation) | debit and credit columns are unsigned: a negative number is rejected with the reason |
| Open AR / AP items | `OPEN_ITEM` | |
| Fixed assets with acquisition date, cost, accumulated depreciation, WDV | reconciliation only | no asset importer (approval A-810): the opening asset balances are loaded with `OPENING_BALANCE` and the register is reconciled against them |
| Open purchase orders, projects | not loadable | approval A-811: create them in the modules |
Reject files: the error report of every batch lists each rejected row with its reasons (GSTIN, PAN, TAN, date range 1990 to 2100, currency code, sign, amounts, references). Identifier checks are shape checks only; no state or entity list is applied and registration is not verified.

### 3b. Reconciliation and controller sign-off (Admin Console > Migration reconciliation)
After the loads, run the reconciliation with the cut-over date and the legacy files (templates are on the page). It compares, with no tolerance, in minor units:
1. the legacy trial balance with the ledger balance of every account at the cut-over date, with the difference per account and a status (OK, DIFFERENCE, NOT_IN_LEGACY, UNKNOWN_ACCOUNT, NOT_ASSIGNED);
2. AR and AP: legacy total, ledger control accounts and sub-ledger open items (two differences are checked: ledger minus legacy and ledger minus sub-ledger);
3. the legacy asset register with the ledger asset accounts (cost accounts debit, accumulated depreciation credit) and, when assets exist in the fixed-asset register, with that register.
Rows that cannot be read go to a reject list with reasons and count as differences. The run is an immutable snapshot with a SHA-256 hash. The controller (permission `fi.migration_recon.signoff`, never your own run) signs the exact report by its hash; a run with differences needs a written explanation of at least 10 characters. A newer sign-off supersedes the older. The sign-off is audited and readable at `GET /api/fi/migration-recon/current?company=`. Nothing in the system blocks go-live without it: that gate is a business rule for the cut-over checklist.

## 4. What the dry run does not catch
- Importers that create documents through the document engine (`MATERIAL_PLANT`, `STOCK_OPENING`, `EMPLOYEE`) validate field types, required fields, enum values, master-data references, org scope and permissions in the check. **Business-rule hooks of the module run at commit, not in the check** (for example the default price control, the manager-loop rule of HR, the cost-centre test of an employee beyond the importer's own check). A hook failure aborts that transaction (nothing of it survives) and the batch shows the reason; fix the file and commit again.
- Fiscal period state and exchange-rate availability are checked in the dry run for the finance importers (they use the ledger's own dry run). Other users posting in the meantime can still change that between check and commit; the commit checks again.

## 5. Mistakes and how to correct them
| Situation | Action |
|---|---|
| Invalid rows in the check | Download the error report, fix the file, upload again, discard the old batch |
| Wrong data committed, importer supports rollback | **Roll back this batch** (documents are reversed, originals stay in the ledger; records are switched off, their numbers stay used) |
| Wrong data committed, no rollback (accounts, stock, employees, Finance setup) | Correct in the owning module (adjustment, terminate, inactive). In a **sandbox** restore the pre-load backup (`ops/restore.sh`) and redo the load. In production never edit rows; posted data is immutable |
| A batch hangs in COMMITTING | The back end stopped mid-chunk. Open it, *Check again*, commit continues; `ops/healthcheck.sh` warns about it |

## 6. Personal data
Use only data you are entitled to move. Employee files contain personal data: restrict who holds `hcm.employee.import`, keep the CSVs off shared drives, delete them after the cut-over (the staged rows also live in `migration.import_row`; discard a batch to delete its rows, committed batches keep their values for the audit trail). Demo and test files must be fictional.

## 7. Permissions
`migration.import.read/stage/commit/rollback` plus the importer permission are held by **ADMIN only** in the shipped roles (CONFIG_MANAGER holds `org.unit.import`, `masterdata.import.run`, `fi.company.import` but none of the `migration.*` rights; AUDITOR holds `migration.import.read`). Create a role (Admin Console, Users & roles) for the migration team with exactly the permissions it needs, and remove it after the cut-over. See `ROLE_PERMISSION_MATRIX.md`.
