# Wave A2: accounts payable completeness (A-1302)

Branch gapA2-payables, based on gapA2-ledger-dimensions 11684f3. Decision A-1302 (Chairman, 2026-12-09): approve all eight AP items. Every part is behind a configuration key that defaults to off; with all keys off nothing new can be created or posted and the ledger is byte-identical (test `withAllSwitchesOffTheLedgerIsIdenticalToAnEnvironmentWithoutTheFeatures`). Open decisions: PAYABLES_APPROVALS.md (A-1350 to A-1361). Not pushed.

## Migrations
fi V25 (`a2_payables_events`): five posting events with lines (AP_NONPO_INVOICE, AP_NONPO_CREDIT, VENDOR_ADVANCE, EXPENSE_CLAIM_BOOK, EXPENSE_REIMBURSEMENT). fi V26 (`a2_payables_constraints`): shape and unique indexes on fi.record for the new kinds and status CHECKs for the five documents. Both additive with rollback in the header; V27 unused. No mm or src migration.

## Switches (fi.ap.*, all default off; types and defaults in FiA2PayConfigKeys)
nonpo.enabled, nonpo.separate_poster (true), nonpo.require_cost_object; memo.enabled; vendorbank.enabled, .four_eyes (true), .hold_days (3); payment.manual_enabled; msme.enabled, .max_days (0 = unset), .mode (WARN), .udyam_pattern (empty); expense.enabled, .max_age_days (0); fxpayment.enabled and fxpayment.ca_signed (both needed). The existing fi.bank.ifsc_pattern is reused for vendor IFSC.

## What is built
- Vendor invoice without PO (FI-AP, MM invoice without PO): document NONPO_INVOICE, lines by expense category (ref AP_EXPENSE_CATEGORY, account by determination: key EXPENSE, material group = category), typed input tax, cost centre/project/WBS to the ledger dimensions, duplicate invoice number refused (service and unique index), amount approval chain, second-person posting, reversal. Publishes its net/tax split to the TDS engine (NonPoInvoiceTaxSplit, same InvoiceTaxSplit contract as the PO invoice) so TDS payable at payment works unchanged.
- Vendor credit and debit memo: VENDOR_MEMO (credit = AP_NONPO_CREDIT, debit = the invoice event), optional link to the corrected invoice with checks and an automatic TDSCREDITLINK when TDS payable is on.
- Vendor bank master with four-eyes: ref VENDOR_BANK, change document VENDOR_BANK_CHANGE applied by a second person (audit: reference-service audit with source BANK_CHANGE:<no>, plus verifiedBy, changedBy, change request on the record), payment hold after a material change, unverified imports, importer FI_VENDOR_BANK (CSV, adds records only), PayablesControls.bankBlock used by the payment run and by manual payments.
- Payment terms in AP: the FI-055 master is used by the new ageing and MSME cap; cash discount posting NOT built (A-1000, A-1353).
- Manual vendor payment, payment on account, advance and its application: VENDOR_PAY (post with approval chain, apply, reverse), TDS payable reused for full settlement, part payments leave the residual open.
- MSME 45-day control: msmeClass and udyamNo on VENDOR_FI; the due date used by the payment run (PaymentRunService.dueOf) and the ageing is capped by item date + the configured days; WARN or BLOCK on the vendor's payment term; no statutory number in code.
- Expense claims: EXPENSE_CLAIM with HCM link through the fi.api interface EmployeeDirectory (implemented in hcm by FiEmployeeDirectory, name/company/login only), categories with limit and receipt threshold (ref CLAIM_CATEGORY), approval not by claimant or typist, booking and reimbursement events, cost object to dimensions, cancel reverses a booked, unpaid claim.
- Foreign-currency vendor payments: documents, manual payment and payment run accept a foreign currency only when both fi.ap.fxpayment keys are on; realised difference by the existing clearing through FX_REALISED_GAIN / FX_REALISED_LOSS (account determination keys, unchanged names).
- Reports (permission fi.apreport.read): GET /api/finance/a2/ap/ageing (items with term date, MSME date, effective due date, days overdue, MSME overdue flag and total; vendor buckets), /advances (open debit items by kind), /expense-claims (by status). UI: Finance > Payables pages "Vendor ageing (MSME)", "Open vendor advances", "Expense claim status" on the generic report component, plus the generic document pages of the five new documents.
- Permissions: see A-1360; SoD starter rules; fi.vendorbankchange.apply held back from the starter role.

## Not built
Cash discount posting (A-1000); credit memo / subsequent debit-credit against a PO invoice (A-1351); TDS and GST on advances (A-1355); MSME-1 return and Sec 43B(h) working (A-1356); per-invoice FX allocation for vendors and foreign-currency bank accounts (A-1358); bank payment file (A-14); employee bank data, travel requests, per diem (A-1357); dimensions on PO invoice and goods-receipt lines (A-1359); a CSV export of the new reports.

## How to test
From backend/standin with OUT=/tmp/avb-ap DB_SUFFIX=ap: `./build.sh` (A2PayablesTest 14, plus the architecture tests); `../db-tests/pg-stores.sh` (PostgresA2PayablesTest, 5 steps: events, posting through the real stores, V26 constraints); `jdbc-typed.sh`, `flyway-all.sh`, `tx-mandatory-check.sh`. Frontend: `npx vitest run`, `npx vite build`.
