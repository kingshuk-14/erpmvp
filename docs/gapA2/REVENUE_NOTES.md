# Wave A2: revenue recognition and billing for services (A-1301)

Branch gapA2-revenue-billing, based on gapA2-ledger-dimensions 11684f3. Decision A-1301 (Chairman, 2026-12-09): build billing and recognition now, both behind flags that default to off. Recognition cannot be switched on until the chartered accountant (CA) has signed the method (A-1330, pending).

## Migrations (additive only)
- fi V22: five posting events (SALES_DEBIT_MEMO, RA_CONTRACT_ASSET, RA_CONTRACT_LIABILITY, RA_DEFERRED_REVENUE, RA_WIP) with lines. No account is mapped; an unmapped key refuses the posting (fail closed). Rollback is in the file header.
- sd V2: shape CHECKs for BILLSRC (source claims), SVCINV, BILLREQ and three partial indexes.
- ps V4: rate card and service plan CHECKs, one ACTIVE time-and-material plan per project (unique partial index). V5: revenue contract and results analysis run CHECKs, one POSTED run per company (`rarun_one_posted`). V6: partial indexes.

## Flags and configuration (all default off, per company where it makes sense)
| Key | Meaning |
| --- | --- |
| `ps.billing_run.enabled` | the billing run and service plans |
| `sd.service_billing.enabled` | service invoices without delivery |
| `sd.memo_request.enabled` | credit and debit memo requests |
| `sd.memo_request.allow_self_approval` | lets the creator approve or release their own request (default off, maker-checker) |
| `ps.billing.billable_from_util_rules` | an hour with no billable flag counts as billable when a UTIL_CATEGORY rule classes the activity BILLABLE |
| `ps.billing.fallback_grade_bill_rate` | use the COST_RATE bill rate when no rate card matches |
| `fi.revenue.recognition.enabled` | results analysis postings; the console refuses it unless the method is signed |
| `fi.revenue.method_signed`, `.method_signer`, `.method_signed_on` | the CA's signature (A-1330); signer and date are required, the date must be YYYY-MM-DD |
| `fi.revenue.wip.enabled`, `.wip.include_labour` | contract WIP for point-in-time contracts; needs recognition on |
| `fi.revenue.progress_excluded_cost_elements` | cost elements left out of cost-to-cost progress |
| `fi.revenue.input_method.hours_basis` | ALL (default) or BILLABLE hours for the hours method |

A new platform SPI, `ConfigChangeGuard` (platform.config.api), is called by ConfigService when a draft is saved and when it is activated. `FiRevenueConfigGuard` uses it: recognition cannot be enabled unless method_signed, signer and signed_on are recorded; the signature cannot be withdrawn while recognition is on; WIP needs recognition. The posting code re-checks the same facts at run time (`FiRevenue.signedProblems`), so a value written around the console is refused too.

Reference kinds: RATE_CARD (ps), MEMO_REASON (sd); importers PS_RATE_CARD and MEMO_REASON as reference data, PS_SERVICE_PLAN (draft plans through the document engine). None ships any data.

## Billing
- **Rate cards** (RATE_CARD): per role (grade) and/or consultant, optionally for one customer or project, one currency, effective-dated. Specificity score: consultant 8, project 4, customer 2, role 1; the highest wins; two equal rows are ambiguous and the hour is not billed. Overlapping rows of the same specificity are refused when entered. No conversion between currencies: a currency mismatch is skipped with a reason.
- **Service plans** (SVCPLAN): MILESTONE (lines achieved with evidence, once), PERIODIC (lines with a due date), TM (time and material, optional not-to-exceed cap `capNet`). One active TM plan per project.
- **Billing run** (BILLRUN): preview and execute. TM bills approved timesheet hours of the period whose billable flag is true (HCM `LabourHoursApi.Entry.billable`; null only with the util-rule switch). Milestones achieved and periods due in the period are billed. The run creates DRAFT service invoices with a source link on every line; a person posts them. Skipped hours carry a reason (NON_BILLABLE, NO_BILLABLE_FLAG, NO_RATE, AMBIGUOUS_RATE, CURRENCY_MISMATCH, OVER_CAP).
- **No double billing:** each source (a timesheet hour, a milestone, a period) is claimed by a BILLSRC record, unique per (kind, number) in the database. A claim is HELD on a draft, BILLED on posting, released when the draft is discarded or the posted invoice is cancelled (the cancel reverses the ledger entry). A typed source key is refused; locked lines cannot be edited.
- **Service invoices without delivery** (SVCINV): order-related quantity check when a sales order is named; posts through SALES_BILLING with project and WBS dimensions when the ledger-dimension flag is on.
- **Credit and debit memo requests** (BILLREQ): submit, approve, release. Approver and releaser must differ from the creator unless the self-approval switch is on. A credit cannot exceed the net of the referenced invoice less credits already released. Release posts SALES_CREDIT_MEMO or SALES_DEBIT_MEMO. Reasons come from the MEMO_REASON reference kind.
- **Reports:** billing preview, billing reconciliation (approved hours billed and unbilled, with reasons), revenue booked by period for recognition. Pages under Project System.

## Recognition (results analysis, Ind AS 115)
- **Revenue contract** (REVCONTRACT): one performance obligation with a transaction price net of tax and a method: POINT_IN_TIME (control transfer with evidence), COST_TO_COST (cost of the project from posted PSCOST bookings against the estimated total cost), INPUT_HOURS (approved hours against estimated hours), MILESTONE (weights total 10000 bp, achievement with evidence), RATABLE (days elapsed over days of performance). Percentages are in basis points, amounts half-up in minor units.
- **Why only a difference is posted:** billing already credits revenue at the invoice. A run posts recognised-to-date minus billed-to-date per contract: positive = contract asset (RA_CONTRACT_ASSET, Dr contract asset / Cr revenue); negative = contract liability (RA_CONTRACT_LIABILITY) or, for ratable contracts, deferred revenue (RA_DEFERRED_REVENUE). Optional contract WIP (RA_WIP) holds fulfilment cost of a point-in-time contract until control passes.
- **Run** (RARUN): calculate (read only analysis stored on the run), post, reverse, cancel. Postings are dated at the period end. Posting a run first reverses the previous POSTED run dated at the new period start, so the balance sheet always shows one set; only one POSTED run per company is allowed by the database. Posting is refused while billing of a project with several contracts is not attributed to a contract (name `revenueContract` on the invoice).
- **Dimensions:** postings carry profit centre, project and the qualified WBS of the contract when the ledger-dimension flag is on.
- **Roll-forward report:** opening difference + recognised - billed = closing difference per contract, plus a control of the posted run against the computed asset and liability. Differences are reported, never adjusted.

## Flags off: an identical ledger
With every flag off nothing is created or posted by the new code. `A2RevenueFlagsOffTest` runs the same business in a plain environment and in one with the A-1301 services registered and compares entries, hashes, chain head and net; it also checks every new entry point refuses. The existing suite is unchanged and passes.

## Roles
APPROVER gets memo approve and release; SALES_USER cannot. New role REVENUE_ACCOUNTANT calculates, posts and reverses runs and manages revenue contracts. PROJECT_MANAGER can prepare contracts and plans but cannot post or reverse recognition. FINANCE_USER no longer carries ps.module.access.

## Not built (see REVENUE_APPROVALS.md)
Allocation between obligations, variable consideration, contract modification, expected-loss provision (A-1333); capitalisation of contract-fulfilment cost beyond the WIP switch (A-1334); Ind AS 21 revaluation of contract assets and liabilities (A-1337); tax calculation on generated drafts (A-1336); recognition from an external price list.

## Tests
A2RevenueBillingTest (8), A2RevenueRecognitionTest (11), A2RevenueFlagsOffTest (1), A2RevenueImportersTest (2), PostgresRevenueTest (6 steps on real PostgreSQL), vitest report specs, Playwright a1pages and a11y with the new pages.
