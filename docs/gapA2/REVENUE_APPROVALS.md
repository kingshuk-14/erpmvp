# Wave A2 revenue and billing: approvals raised (A-1330 to A-1349)

A-1301 (Chairman, 2026-12-09) is built as approved, behind flags that default to off. docs/APPROVALS_REQUIRED.md is not edited by this wave; the coordinator merges these rows. None of them blocks the billing flags. Only A-1330 blocks switching recognition on, by design.

## A-1330 CA signature of the revenue recognition method (PENDING; blocks fi.revenue.recognition.enabled)
- Type: statutory accounting policy (Ind AS 115).
- Decision needed: the chartered accountant signs the recognition method per type of contract (which method applies to which service, how progress is measured, what counts as cost, when control passes).
- Built: the flag refuses to enable unless `fi.revenue.method_signed` is true and `fi.revenue.method_signer` and `fi.revenue.method_signed_on` are recorded; the posting code re-checks. All five methods are built and tested.
- Status: PENDING. Until signed, calculation and posting of runs are refused; the read-only analysis page still works.

## A-1331 Accounts for the new account keys (CONTRACT_ASSET, CONTRACT_LIABILITY, DEFERRED_REVENUE, CONTRACT_WIP, CONTRACT_COST_DEFERRAL) and SALES_DEBIT_MEMO
- Type: chart of accounts.
- Decision needed: the CA names the accounts and maps them in account determination for events RA_* and SALES_DEBIT_MEMO (AR_RECON, REVENUE, OUTPUT_TAX). Nothing ships mapped; an unmapped key refuses the posting.
- Recommendation: contract asset and contract liability as separate balance sheet lines (Ind AS 115 presentation), deferred revenue as its own line, WIP and cost deferral only if A-1334 is accepted.

## A-1332 Billable rule of a timesheet hour
- Type: business policy.
- Decision needed: whether an hour with no billable flag may be billed because a utilisation category rule calls the activity BILLABLE (`ps.billing.billable_from_util_rules`, default off), and whether the grade bill rate of COST_RATE may stand in for a missing rate card (`ps.billing.fallback_grade_bill_rate`, default off).
- Default: both off; an unflagged hour is never billed. Recommendation: keep the flag mandatory in HCM and leave both off.

## A-1333 Contract accounting not built: allocation, variable consideration, modification, onerous contracts
- Type: statutory accounting.
- Not built: allocation of one price over several obligations (a contract is one obligation with its own price), variable consideration and constraint, contract modification, the provision for an expected loss. The analysis only WARNS when estimated cost exceeds the price or billing exceeds the price.
- Decision needed: policy for each, then a design. Default: the CA splits prices into obligations by hand when creating contracts.

## A-1334 Contract-fulfilment cost capitalisation (WIP)
- Type: accounting policy (Ind AS 115 cost to fulfil).
- Built: `fi.revenue.wip.enabled` holds the project cost of a point-in-time contract until control passes (RA_WIP). Labour is included only with `fi.revenue.wip.include_labour`. Not built: impairment test of the capitalised cost, amortisation over the performance period.
- Decision needed: whether to switch it on and which cost elements qualify. Related: A-1310 (project labour cost in the ledger).

## A-1335 Revenue contract versus billing attribution
- Type: process.
- Built: billing is attributed to a contract by `revenueContract` on the invoice, or by the project when it has exactly one contract. A project with several contracts and unnamed invoices blocks posting of a run.
- Decision needed: whether invoices must always name the contract (a mandatory field) once recognition is on. Default: optional.

## A-1336 Tax on generated billing drafts
- Type: statutory tax (GST).
- Built: drafts from the billing run are net amounts; tax is entered by the person who posts the invoice, as on a manual service invoice. The GST wave (w46) owns tax determination.
- Decision needed: switch the drafts to calculated tax once the GST determination API is merged (place of supply, HSN/SAC for services).

## A-1337 Ind AS 21 revaluation of contract assets and liabilities
- Type: statutory accounting. Not built: the analysis does not convert; rows in a currency other than the contract currency are reported in the warnings and not counted; contracts in a foreign currency are carried at the posting date rate with no revaluation.
- Decision needed: whether contract balances are monetary or non-monetary items for the company.

## A-1338 Advance invoices and revenue
- Type: accounting policy.
- Fact: existing project and service invoices credit revenue at the invoice. The recognition run corrects the position with contract liabilities and reversals, so the ledger shows revenue earlier than Ind AS 115 allows until a run is posted.
- Decision needed: whether to post advances to a contract liability at invoice time (changes existing PROJBILL and SALES_BILLING behaviour, hard to reverse). Default: not changed; the run corrects it each period.

## A-1339 Credit and debit memo policy
- Type: business policy and tax.
- Decision needed: approval limits by amount, whether a credit memo needs the customer's acceptance, and the GST credit note rules (time limit, tax reversal). Built: maker-checker, cap at the invoice net, reasons from MEMO_REASON. The limits are not built; a role carries the right.

## A-1340 Billing rate currency and rate revision
- Type: business policy.
- Built: a rate card applies in its own currency; no conversion. Rate revision is a new effective-dated row. Not built: retro-billing after a rate change, rate escalation clauses.
- Decision needed: policy for revising rates mid-project and for foreign-currency customers.

## A-1341 HCM billable flag merge
- Type: technical dependency. The billable flag of a timesheet line is read from the line's `billable` field as published by the HCM labour-hours API (A1). When branch gapA1-people-platform is merged the field name and the hours approval status must be checked.
- Decision needed: none; a merge check by the coordinator.

## A-1342 Segregation of duties for recognition
- Type: control.
- Built: REVENUE_ACCOUNTANT calculates, posts and reverses runs; PROJECT_MANAGER prepares contracts but cannot post. The same person may calculate and post.
- Decision needed: whether calculate and post must be different people (workflow approval on post is available on the transition).
