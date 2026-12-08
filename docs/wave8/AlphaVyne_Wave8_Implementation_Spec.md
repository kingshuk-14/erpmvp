# AlphaVyne — Wave 8 Implementation Specification

**Source of truth:** `AlphaVyne_Pilot_Decisions_Wave7.xlsx` (decision record, 07-Dec-2026)
**Baseline:** Wave 7, commit `48bfc10`
**Pilot customer:** Alphaxine Solutions Pvt Ltd — IT consulting, enterprise software, staffing — Kolkata, India
**Audience:** an implementation agent (Claude Code or equivalent) working directly in the repository
**Status:** authoritative for Wave 8. Where this document and a code comment disagree, this document wins; where this document and a current statutory text disagree, the statutory text wins and you raise it.

---

## 0. How to use this document

Read sections 1–3 before touching anything. They are short and they prevent most of the rework.

Then work **one work package at a time**, in the order given in §4. Each work package is self-contained: goal, why, files, schema, config, behaviour, edge cases, tests, acceptance, out-of-scope. Do not merge two work packages into one branch.

**The rule that matters most:** this product ships *mechanism*, never *law*. Every rate, threshold, section number, useful life, tax code and statutory layout is configuration data that is empty by default. If you find yourself typing `0.10` for a TDS rate or `194J` as a constant, stop — it belongs in a `TDSCODE` row that a chartered accountant signs.

### Evidence standard

A work package is not done because it compiles. It is done when:

1. `mvn verify` passes (not the offline harness — see WP-01).
2. The new behaviour has a unit test per rule, a test on real PostgreSQL, and a browser flow for the user-facing path.
3. The feature flag is off by default and, with it off, behaviour is byte-identical to the previous commit.
4. You have written the one-line rollback (which flag, which revert).

Nothing in this repository currently satisfies point 1. That is the first work package.

---

## 1. Repository context

These paths and packages are referenced in the Wave 7 backlog and are the ones you will extend. **Confirm each against the real tree before editing** — this list is reconstructed from backlog notes, not from a fresh `find`.

### Backend layout (Java / Spring Boot, Maven)

| Area | Package / path | Seen in |
|---|---|---|
| Finance posting | `fi.api.PostingApi`, `fi.internal.service.*` | posting contract, `TaxService`, `TaxProviderService` |
| Finance config | `fi.internal.domain.Depreciation`, `fi.asset.*` keys | A-13 |
| Tax engine | `fi.api.TaxApi`, `fi.internal.service.TaxService`, `TaxLines` | A-700 |
| Materials | `mm.InvoiceService`, `mm.api.CostObjectBooking`, `mm.internal.service.VendorInvoiceBookLookup`, `mm.internal.service.ReorderJob` | FI-002, A-400, A-702 |
| Sales | `sd.BillingService`, `sd.api.ExportScreening`, `sd.api.CustomerCases`, `sd.portal.*` | A-17, A-141 |
| Costing | `ProfitabilityService`, `ProfitabilitySource` | A-201 |
| Projects | `BillingPlanService`, `ps.pscost.override` | A-032, PS-006 |
| HCM | `hcm.api.PayrollEngine`, `hcm.api.HrOutboundAdapter`, `CareerPublicService` | A-20, A-600 |
| Platform | `platform.storage.internal`, `platform.cluster`, `platform.documents.internal.ObjectBlobStore` | A-240, A-244, A-245 |
| Sourcing | `src.internal.service.SourcingJobs`, `SupplierPerformanceService` | A-244, A-27 |

### Frontend / deployment

`frontend/src/platform/oidc.js`, `frontend/nginx.conf`, `deploy/keycloak/alphavyne-realm.json`, `docker-compose.onprem.yml`, Helm chart, Terraform starting points (never applied), `docs/DEPLOYMENT.md`, `docs/compliance/GST_PACK_DESIGN.md`, `DECISIONS.md`, `ARCHITECTURE.md`.

### Migrations

Flyway, per-module version series. The tax skeleton is `fi V8`, so the next finance migration in this spec is **`fi V9`**. Follow expand/contract: add nullable columns and new tables in one release, backfill, remove in a later release. Never drop or rename in the same release that stops writing.

---

## 2. Non-negotiable engineering rules

These apply to every work package. A violation is a review rejection, not a discussion.

1. **No statutory constant in code.** Rates, thresholds, section numbers, useful lives, holiday dates, slabs, layouts: `TDSCODE` / `TAX_RULE` / `HOLIDAY` reference data or equivalent. Code contains no numeric statutory value.
2. **Section codes are opaque versioned strings.** `393(1)/6(iii)`, not an enum, not an integer. The statute renumerated on 1 April 2026; an enum hard-codes a repealed numbering.
3. **Every new behaviour sits behind a flag, default off.** `fi.tds.enabled`, `fi.tax.engine_enabled`, `sd.fx.enabled` and so on. With the flag off, the ledger must be identical to the previous commit — assert this in a test.
4. **Post only through `fi.api.PostingApi`, in the caller's transaction.** No second posting path, no async posting, no direct ledger writes. If a new document type needs to post, it calls the API.
5. **Every posting rule is account determination, one item per determination key.** Same pattern as the existing `TAX` posting item. No hard-coded account numbers.
6. **Permissions are fine-grained and explicit.** `fi.tds.read`, `fi.tds.manage`, `fi.tds.writeoff`. A write-off permission is never implied by a manage permission.
7. **Money is minor units (paise), integers, never floating point.** Config tolerances follow the same unit (`*_minor`). Dates are `LocalDate`, timestamps `Instant`, and every business period is labelled `tax_year` (1 April – 31 March).
8. **No new third-party dependency** without checking its licence against the policy (MIT / Apache-2.0 / BSD / EPL in; AGPL / GPL out) and noting it in the NOTICE file. This includes chart libraries, PDF writers, OCR and AI SDKs.
9. **Do not widen a parked module.** EWM, TM, PP, QM, PM, PLM and WM are parked. You may not add features there. WP-16 touches them only to stop them over-claiming in the UI.
10. **Do not invent field mappings for a statutory format.** GSTR-1, IRP payloads, e-way bill schemas, NEFT/RTGS files: if the format is not in the repo and not signed off, the adapter reports `NOT_CONFIGURED`. Never ship a plausible-looking stub that a user might mistake for working.
11. **Fail closed.** An unresolvable credential, a missing rule, an ambiguous match: refuse with a clear message, do not guess. Existing precedent: the bank-reconciliation matcher never auto-matches ambiguous lines; keep that posture.
12. **Expand/contract, additive only.** Rolling upgrades and rollbacks must stay safe (`A-246`). No destructive migration in this wave.

---

## 3. Scope of Wave 8, in one table

| # | Work package | Closes | Size | Sprint |
|---|---|---|---|---|
| WP-01 | Build gate: make the thing compile and run | A-11 | S | 1 (blocking) |
| WP-02 | TDS engine + TDS receivable (CR-01) | A-19, A-32, FI-003, CR-01 | L | 1–2 |
| WP-03 | TDS payable on vendor payments (CR-12) | A-04, A-700, FI-002, CR-12 | M | 2 |
| WP-04 | Grade cost rates, project margin, quote costing (CR-04) | A-201, A-604, SD-010 | M | 2 |
| WP-05 | Service-PO accrual to cost objects | A-400, CO-007 | M | 3 |
| WP-06 | Foreign-currency sales orders | A-610, A-141, A-408, CR-03 | L | 3–4 |
| WP-07 | Unbilled revenue and WIP report (CR-02) | A-402, CR-02 | S | 3 |
| WP-08 | One transactional e-mail channel (CR-05) | A-320, A-343, A-603 | S | 2 |
| WP-09 | PO PDF with terms (CR-08) | A-410, MM-002 | S | 3 |
| WP-10 | Invoice PDF + GSTIN/PAN validation (CR-11, CR-06) | A-17, A-15 | M | 3 |
| WP-11 | Leave, holiday and calendar configuration (CR-07) | A-21, HCM-002 | S | 2 |
| WP-12 | Security and deployment hardening | A-09, A-60, A-61, A-62, A-241, A-243, A-244, A-245, A-246 | M | 1–2 |
| WP-13 | Customer portal, limited mode (CR-09) | A-18, A-140, A-611 | M | 4 |
| WP-14 | Role dashboards, project↔ledger reconciliation | A-323, A-403, A-502 | S | 4 |
| WP-15 | Data migration and opening balances (CR-10) | Gate G5 | M | 4 |
| WP-16 | Honesty pass on parked modules and stubs | A-29…A-508, A-600s (stubs) | S | 5 |
| WP-17 | Regression harness and evidence standard | Gate G1/G6 | M | 5 |

Sizes: S ≤ 5 days, M 1–2 sprints, L 2–3 sprints. "Sprint" is two weeks.

**Do not start WP-02 or later until WP-01 is green.** Every status in the Wave 7 backlog means "passes on the offline harness"; the first real Spring context load will surface defects that change estimates.

---

## 4. Work packages

### WP-01 — Build gate (blocking)

**Goal.** Make `mvn verify` and the on-prem compose stack actually run, so that "done" means done.

**Why.** Approval `A-11` states plainly that Maven/Docker verification has never run: the code compiles only against hand-written stubs. Wave 7 has 48 requirements marked done on that basis. This is the largest delivery risk in the programme and it precedes all feature work.

**Steps.**

1. `mvn -q verify` and record the first 50 errors verbatim. Expect: missing generated sources, stub classes shadowing real Spring types, Jackson serialisation of domain objects, Flyway checksums from hand-edited migrations.
2. Fix compilation before behaviour. Resist refactoring while doing it; make a separate commit series.
3. `docker compose -f docker-compose.onprem.yml up --build`; confirm Postgres 16 starts, Flyway migrates an empty database to head, the app answers `/actuator/health`.
4. Run one P2P scenario and one O2C scenario against that stack — the existing `PostgresP2PTest` / `PostgresO2CTest` sequences are the script.
5. Write `docs/BUILD.md`: the exact command sequence that works, on a clean machine, with versions.

**Acceptance.** Green `mvn verify` on a clean clone; a container that boots and serves health; the two scenarios passing against real Postgres; `docs/BUILD.md` reproducible by someone who has never built it.

**Out of scope.** Performance, Helm, Terraform. This is "does it run".

**Rollback.** Not applicable — this is the baseline everyone else builds on.

---

### WP-02 — TDS engine and TDS receivable (CR-01)

**Approvals closed:** A-19 (dunning stays structure-only), A-32 (project billing tax, partial), and the FI-003 gap. **CA input:** Q-CA-09 supplies the rate table; the code ships empty.

**Goal.** When a customer short-pays a receipt by an amount that matches a withholding deduction, clear the invoice fully and book the deduction as an asset against the government.

**Why.** An Indian corporate customer deducts TDS under section 393(1) Sl.6(iii) (professional/technical fees) before paying us. With no TDS line, a fully paid invoice keeps a residual, dunning chases a customer who has paid, and AR ageing is wrong from the first receipt. For a services company this is the single most damaging missing behaviour in the product.

#### Data model (migration `fi V9`, additive)

| Table / doc kind | Purpose | Key fields |
|---|---|---|
| `TDSCODE` (reference) | The signed rate table. Empty by default. | `code` (text PK, e.g. `TDS-J-PROF`), `it_act_2025_ref` (text, e.g. `393(1)/6(iii)`), `legacy_section_1961` (text, display only), `nature_code` (`NS02`), `rate_bp` (int), `threshold_single_minor`, `threshold_aggregate_minor`, `threshold_basis` (`SINGLE_OR_AGGREGATE` / `AGGREGATE` / `ANY`), `base_rule` (`EX_GST` / `GROSS`), `effective_from`, `effective_to` (nullable), `company_code`, `tds_payable_account_key`, `tds_receivable_account_key`, `sign_off_name`, `sign_off_date` |
| `TDSENTRY` (document) | One row per deduction event. | `party`, `tan` (text), `code`, `tax_year`, `base_minor`, `rate_bp`, `deducted_minor`, `source_doc` (invoice/receipt/payment-run ref), `direction` (`RECEIVABLE` / `PAYABLE`), `certificate_ref` (nullable), `status` (`OPEN` / `MATCHED_26AS` / `WRITTEN_OFF`), `reason` |
| `TDSCHALLAN` (document) | Deposit against the government (payable side). | `section_code`, `tax_year`, `quarter`, `challan_no`, `bsr_code`, `deposit_date`, `amount_minor`, linked `TDSENTRY` ids |
| `TDSWRITEOFF` (document) | Explicit write-off of a receivable. | `tdsentry`, `amount_minor`, `reason`, `approved_by` |

Index on `(party, code, tax_year)` — that is the threshold counter.

#### SPI

```java
public interface TdsApi {
    TdsComputation compute(TdsRequest req);          // rate x base, threshold aware, returns 0 if below/not applicable
    List<PostingLine> receivableLines(TdsComputation c); // Dr TDS_RECEIVABLE
    List<PostingLine> payableLines(TdsComputation c);    // Cr TDS_PAYABLE
    TdsPosition position(Party party, String code, String taxYear); // ytdBase, ytdDeducted, threshold, remaining
}
```

`TdsComputation` carries `applicable`, `reason` (why not), `baseMinor`, `rateBp`, `deductedMinor`, `thresholdCrossedOnThisPayment`.

#### Behaviour — cash application (receivable)

Given a receipt applied to one or more invoices:

1. Compute the expected deduction **per invoice being cleared**: `deducted = round(rate_bp × base / 10000)`, base per the code's `base_rule` (`EX_GST` default — CBDT Circular 23/2017: no TDS on the GST component when separately shown).
2. Compare against the actual shortfall: `actualShort = invoiceResidual − amountApplied`.
3. If `|actualShort − expected| <= max(fi.tds.match_tolerance_minor, 10 bp of residual)` **and** the party has a code in force, post three lines:
   - Dr Bank — `amountApplied`
   - Dr TDS Receivable (party sub-ledger) — `expected`
   - Cr AR control — `invoiceResidual` (full)
   The invoice closes. `TDSENTRY` is created with `direction=RECEIVABLE`.
4. If the shortfall is outside tolerance: **do not write anything off**. Post Dr Bank / Cr AR for what was received, leave the residual open, and raise an entry in the exceptions queue with both numbers and the difference. Finance decides; the system does not.
5. Threshold test runs **before** step 1, on annual aggregate per `(party, code, tax_year)`. If the payment takes the aggregate across `threshold_aggregate_minor`, the deduction applies to the whole payment (not just the excess) unless the code's `threshold_basis` says otherwise.
6. Certificate on the party (`fi.tds` certificate: number, code, valid_from, valid_to, limit_minor): suppresses the deduction while valid. **Expired certificate must fall back to the standard rate with a warning**, never silently keep suppressing.
7. Unapply reverses the `TDSENTRY` and its posting in the same transaction, with a reason and an audit entry. Hash chain must stay intact.

#### Behaviour — register and reconciliation

- `TDS Receivable register`: party, TAN, code, tax year, quarter, invoice, receipt, deducted, certificate received Y/N, status.
- `26AS match view`: match `TDSENTRY` to imported 26AS rows on deductor TAN + section code + tax year + amount within tolerance. Unmatched after the quarter closes is a Finance action item, surfaced as a count, never auto-written off.

#### Concurrency

The threshold counter is per `(party, code, tax_year)` and must be transaction-safe. Take a row lock on the counter (`SELECT … FOR UPDATE` on a `TDS_POSITION` row, or an atomic upsert returning the new total) inside the same transaction as the posting. Document the choice in the class Javadoc. Do not use a read-then-write without a lock; concurrent receipts from the same customer will double-deduct or miss the threshold.

#### Config keys

| Key | Default | Meaning |
|---|---|---|
| `fi.tds.enabled` | `false` | Master switch, per company code |
| `fi.tds.base_excludes_tax` | `true` | Exclude GST from base where shown separately |
| `fi.tds.match_tolerance_minor` | `100` | ₹1 absolute tolerance on a short payment |
| `fi.tds.match_tolerance_bp` | `10` | Basis-point tolerance, take the greater of the two |
| `fi.tds.higher_rate_no_pan_bp` | unset | Rate when PAN absent (s.397); empty means refuse to deduct and raise an exception |
| `fi.tds.auto_writeoff_enabled` | `false` | Must stay false. Exists only to be refused |

#### Tests

- Unit: rate × base per code; base excludes GST; threshold crossing on the third payment of a year, not the first; certificate valid / expired / limit exhausted; tolerance inside and outside; unapply reversal.
- Postgres: concurrent receipts from one party crossing the threshold simultaneously — exactly one deduction, correct amount, no lost update.
- Browser: apply a 90% receipt, see the invoice close and the ageing show zero; apply an 85% receipt, see the exception and the residual stay open.
- Flag-off: with `fi.tds.enabled=false`, the receipt posts two lines and the ledger hash equals the pre-change fixture.

#### Acceptance

1. A receipt 10% short clears the invoice and books TDS receivable; customer ageing shows zero.
2. A receipt 15% short creates an exception, leaves the residual open, writes nothing off.
3. Three payments in one tax year cross the threshold correctly; no single invoice triggers it.
4. GST excluded from base when shown separately, as a config change not a code change.
5. Unapply reverses cleanly in the same transaction.
6. Flag off = byte-identical ledger.

#### Out of scope

Return filing, FVU, Form 131 PDFs, interest or late fees, GST TDS (s.51), equalisation levy, any rate default. Also: do not attempt to model the transport-contractor exemption (393(4) Sl.8 C(a)) beyond a boolean declaration field on the party.

**Rollback.** `fi.tds.enabled=false` plus revert the migration (additive, so the tables can stay).

---

### WP-03 — TDS payable on vendor payments (CR-12)

**Goal.** Withhold at payment, post the liability, and produce the register the return is prepared from.

**Why.** We are the deductor on contractor, professional and rent payments. Without withholding, expense and liability are both overstated and the quarterly return is prepared from a spreadsheet that does not reconcile to the ledger.

**Depends on:** WP-02 (`TdsApi`, `TDSCODE`, `TDSENTRY`). Same engine, `direction=PAYABLE`.

**Behaviour.**

1. At payment-run proposal, compute the deduction per vendor item using the vendor's assigned `TDSCODE` (on the vendor master, effective-dated) and the annual aggregate position.
2. Post at approval: Dr AP control — full invoice amount; Cr Bank — net; Cr TDS Payable — withheld. One `TDSENTRY` per deduction, referencing the payment run line.
3. Withholding happens at the **payment that crosses the threshold**, never at invoice posting. An unpaid invoice creates no liability.
4. Higher rate when PAN is absent (`s.397`, config `fi.tds.higher_rate_no_pan_bp`); refuse and exception if the rate is unset — do not silently use the normal rate.
5. Vendor lower-deduction certificate: same certificate object as WP-02, applied on the payable side.
6. `TDSCHALLAN` register: challan number, BSR code, deposit date, amount, mapped back to the `TDSENTRY` rows it discharges. A challan cannot exceed the open payable for its section and quarter.
7. Quarterly return data export: plain CSV, one row per `TDSENTRY` with the fields the return needs. **No format validation, no FVU, no file layout claims.** Label the export "data extract for your filing tool".

**Tests.** Threshold at payment not invoice; two invoices one payment; certificate lowers the rate; PAN missing raises the rate or refuses; challan over-allocation refused; reversal of a payment run reverses the withholding.

**Out of scope.** Filing, FVU, Form 131, interest, 194Q interplay with TCS beyond a validation warning (see WP-16 note), s.51 GST TDS.

**Rollback.** Flag `fi.tds.payable_enabled=false`; the receivable side keeps working.

---

### WP-04 — Grade cost rates, project margin, quote costing (CR-04)

**Approvals closed:** A-201 (contribution margin definition), A-604 (PS consumes `LabourHoursApi`), SD-010 (quote costing basis).

**Goal.** Replace the goods-issue cost basis with hours × grade cost rate, which is the only meaningful margin for a staffing business.

**Why.** Today contribution margin is "billed net revenue − cost value stamped on the delivery at goods issue − posted project cost". For an IT services firm there is no goods issue. Every margin number the product produces is currently wrong or empty.

**Data model.** `COST_RATE` reference: `grade`, `cost_rate_minor_per_hour`, `bill_rate_minor_per_hour`, `currency`, `effective_from`, `effective_to`, `company_code`. Effective-dated; a rate change never rewrites history — resolved at the posting date.

**Behaviour.**

1. `LabourHoursApi` (published by HCM, already exists) is consumed by PS: approved timesheet hours × `cost_rate` for the employee's grade at the work date → project actual cost, posted to CO on the project cost centre, and to FI through the existing determination rules.
2. `ProfitabilityService` contribution margin becomes: billed net revenue − (approved hours × grade cost rate) − posted direct project cost. Keep the existing behaviour when there are no hours (goods-based path stays for a future manufacturing customer) behind `co.margin.basis` = `HOURS` (default for the pilot) | `GOODS`.
3. SD quote costing uses the same `COST_RATE` for cost and the customer's historical margin for the target price; the existing statistical provider stays, only its cost input changes.
4. No FX conversion in CO (results stay per currency), consistent with A-201.
5. Grade is a field on the employee master; an employee without a grade blocks timesheet approval with a clear message, not a null margin.

**Tests.** Hours × rate on a three-line timesheet; rate change mid-period resolves by work date; missing grade blocks approval; margin matches a hand-computed fixture; quote costing uses grade cost not material cost.

**Out of scope.** Payroll cost (A-401 deferred with payroll), overhead absorption, surcharges.

**Rollback.** `co.margin.basis=GOODS` restores the previous formula.

---

### WP-05 — Service-PO accrual to cost objects (A-400)

**Goal.** A non-stock or service purchase order books an actual cost to the cost centre, project or order on the PO line, at goods/service receipt, with a GR/IR accrual.

**Why.** Software subscriptions, subcontractors and cloud spend arrive as service POs. Today only goods issues book to cost objects, so a services company's cost-centre actuals are mostly empty and CO is decorative.

**Behaviour.**

1. Purchase order line carries a cost object (cost centre / WBS / internal order) — the field exists for reservations, reuse the validation through `mm.api.CostObjectCheck`.
2. Service receipt posts: Dr expense (account determination by material group / service type) / Cr GR/IR accrual, and books the actual to CO in the same transaction.
3. Vendor invoice posts: Dr GR/IR / Cr AP, with the existing three-way match tolerances. Invoice before receipt (accrual reversal) follows the existing blocked-invoice path, not a new one.
4. Period-end: an unmatched GR/IR balance is reported per vendor and PO line, aged. **No automatic accrual reversal** — the balance is the report.
5. `A-400`'s alternative (book at invoice) is explicitly rejected: the pilot needs cost visibility before the invoice arrives.

**Tests.** Service receipt → CO actual present, GR/IR equal to the line; invoice → GR/IR clears; three-way tolerance still refuses an over-invoice; GR/IR report ages correctly; goods-based POs unaffected.

**Out of scope.** Borrowing cost, componentisation, capitalisation (A-200 stays record-only).

**Rollback.** `mm.service_accrual_enabled=false` returns to "no cost object booking".

---

### WP-06 — Foreign-currency sales orders (CR-03)

**Approvals closed:** A-610, A-141 (multi-currency policy), A-408 (FC bank balances, partial).

**Goal.** Quote, order, invoice and collect in a foreign currency, with the ledger and reporting in INR.

**Why.** An IT services exporter bills overseas clients in USD/GBP/EUR. An INR-only order means the pilot cannot issue its own invoice, and Finance keeps billing elsewhere — which removes the reason for the pilot.

**Behaviour.**

1. Sales order carries a `currency` and a `rate` captured at document date from the **RBI reference rate** for that day, rate type `M` (manual, auditable). `A-06` decided manual entry; do not add a feed.
2. Pricing conditions are expressed in the order currency. Credit exposure and all limit checks are evaluated in **company currency** at the document rate — never in the foreign amount.
3. Billing document in the order currency; the ledger posts in company currency at the document rate, with the foreign amount retained on the line for display and re-print.
4. Cash application: settlement at the receipt rate. The difference between invoice rate and receipt rate posts to `EXCHANGE_GAIN_LOSS` (a determination key, not an account number). Realised difference is computed per invoice cleared, not per receipt.
5. Partial clearing stays in company currency (existing rule, `A-05`).
6. FC bank accounts: `A-408` — add a transaction-currency balance alongside the company-currency balance where a bank account has a currency. Revaluation at closing rate is **not** in this package (see out of scope).
7. Export invoicing: LUT reference, zero-rated supply, and the invoice must print the LUT acknowledgement. This depends on WP-10's invoice template.

**Tests.** USD order → INR ledger at document rate; receipt at a different rate → realised gain/loss to the right key; exposure check in INR; partial payment leaves an INR residual; FC bank balance shows both currencies; order in INR unchanged (flag off).

**Out of scope.** Automatic rate feed (A-06), unrealised revaluation at period end (that is `A-02`/CA, still on hold), FC vendor payments (A-16 stays skipped-with-reason), IFRS.

**Rollback.** `sd.fx.enabled=false` refuses non-INR orders with the current message.

---

### WP-07 — Unbilled revenue and WIP report (CR-02)

**Goal.** A controlled period-end view of approved-but-unbilled hours and costs, exporting a journal template for the CA to sign.

**Why.** Ind AS 115 revenue recognition is not built and will not be in the pilot. Without this, project revenue and margin in the ledger diverge from delivery reality at every month end, and the pilot's numbers stop being believable.

**Behaviour.**

1. Query: approved timesheets and posted project costs not yet attached to a billing document, by project and period, valued at grade cost rate and at bill rate.
2. Export: a journal template (CSV) — Dr Unbilled Revenue / Cr Project Revenue (offsetting WIP), with the account keys as parameters, the total, and a blank sign-off block.
3. **No posting.** The system produces the numbers and the template; the CA posts it. An explicit banner says so.
4. Reconciles: total unbilled at period end + billed in period = contract-to-date revenue recognised, with a variance line.

**Tests.** Fixture with two projects, one partially billed; unbilled equals hand-computed; export totals tie to the report; nothing posts to the ledger (assert hash unchanged).

**Out of scope.** Automated revenue recognition, contract assets/liabilities, cost-to-cost method.

**Rollback.** None needed — read-only report.

---

### WP-08 — One transactional e-mail channel (CR-05)

**Approvals closed:** A-320, A-343, A-603 (delivery channels), and enables A-410's PO send.

**Goal.** A single SMTP/SES adapter behind the existing channel SPIs, so POs, offer letters, onboarding hand-offs and alerts stop ending at `NOT_TRANSMITTED`.

**Why.** Four modules each waiting for their own provider is four times the work. One adapter delivers all of them, and today every one of them is a dead end visible to the user as "not sent".

**Behaviour.**

1. Implement the adapter against the existing `AlertChannel` and `HrOutboundAdapter` seams — do not invent a new SPI. Add a `DocumentMailChannel` for PO/invoice send if no suitable seam exists.
2. Configuration: host, port, TLS mode, username, password as `env:NAME` reference, sender identity **per document type** (purchase orders, offers, HR notices, alerts), reply-to, and a daily send cap.
3. Delivery log: document type, recipient, subject, timestamp, outcome (`SENT` / `FAILED` / `SUPPRESSED`), provider message id. No body retention beyond N days (config).
4. Failure is visible and retryable from the UI; never silently swallowed. Bounce handling is out of scope, but a failed send must not mark a document as transmitted.
5. **Nothing auto-sends to a supplier or candidate** without a person pressing send (A-320, A-601). The adapter never fires from an unattended job except for internal alert recipients.

**Tests.** Send with a fake SMTP server (GreenMail or equivalent, no new network egress in tests); failure path surfaces and does not mark transmitted; per-type sender identity respected; cap enforced; log written.

**Out of scope.** Bounce/complaint handling, inbound mail, calendar invites (A-343 kept the .ics), job boards (A-600 deferred), bulk candidate mail (A-601 deferred).

**Rollback.** Channel config absent → `NO_ADAPTER`, which is today's behaviour.

---

### WP-09 — PO PDF with terms (CR-08)

**Approvals closed:** A-410.

**Goal.** A purchase order that can leave the building: header, lines, taxes, terms, authorised signatory, PDF, and send through WP-08.

**Why.** A vendor cannot be paid against a screen. Even without EDI, the PO must exist as a document, and `A-410` notes the pilot produces none.

**Behaviour.** Render from the PO document; company letterhead block from configuration; line table with HSN/SAC and taxes as entered (not computed — the tax engine is off); total in words (Indian numbering: lakh/crore); standard T&C text as configuration; signature block with the releasing approver's name and the release timestamp; a "not a tax invoice" watermark if the PO is later used as a proforma (config). PDF generation must not pull a heavyweight dependency without a licence check — the repo already has a hand-written PDF writer used for offer letters; extend that rather than adding one.

**Tests.** Golden-file comparison on a fixture PO; amounts in words correct for lakh/crore boundaries; page overflow with 40 lines; send via WP-08 marks the document transmitted; reprint is byte-stable.

**Out of scope.** EDI ORDERS, schedule lines, supplier portal delivery (A-26 stays off).

**Rollback.** Template flag off → download hidden.

---

### WP-10 — Invoice PDF and master-data validation (CR-11, CR-06)

**Approvals closed:** A-17 (partial — the printed invoice stays legally complete while e-invoicing is deferred), A-15 (GSTIN/PAN format validation).

**Goal.** A GST-compliant printed invoice, and a checksum check on GSTIN/PAN at master-data entry.

**Why.** Two separate risks. The pilot bills with typed tax; if the invoice format is incomplete, Finance keeps billing in Tally and the pilot loses its anchor process. And master data will be keyed by hand, so a format check is the cheapest quality control available.

**Invoice content (India, services).** Supplier name, address, GSTIN; invoice number and date; customer name, address, GSTIN, place of supply; SAC code per line; taxable value; GST split into CGST/SGST or IGST by place of supply as **entered** (no computation); total; amount in words; reverse-charge note if applicable; for exports: "Supply meant for export under LUT" with the LUT/ARN reference and zero rating. Signature block.

**Validation (CR-06).** GSTIN: 15 characters, state code 01–38 valid, embedded PAN structure, check character verified. PAN: 10 characters, 4th character entity type, 5th surname initial, checksum not applicable. Implement as a validator behind `a15.validation.enabled`, **warn on legacy records, block on new ones**. No external verification service (A-27 stays internal).

**Tests.** Place of supply drives CGST/SGST vs IGST in the layout; export invoice shows LUT; amount in words; GSTIN checksum vectors including a known-good and a corrupted character; legacy record saves with a warning; new record with a bad GSTIN is refused.

**Out of scope.** IRN, QR, e-way bill, signing (A-17 deferred); e-invoice adapter stays `NOT_CONFIGURED`.

**Rollback.** `a17.invoice_pdf_enabled=false`; validation flag off.

---

### WP-11 — Leave, holiday and calendar configuration (CR-07)

**Approvals closed:** A-21.

**Goal.** Replace the demo leave values (ANNUAL 18, SICK 8, 16-hour cap) with the customer's real policy as configuration, and stop describing them as defaults that look legal.

**Why.** HR will reject the module on the first conversation about entitlement. The engine is fine; the numbers are invented.

**Behaviour.**

1. `HOLIDAY` reference: date, name, region, optional/half-day flag. Seed empty; the customer loads West Bengal holidays.
2. `LEAVE_TYPE` reference: code, entitlement days, accrual frequency, carry-over cap, expiry months, pro-rata on join, encashable flag.
3. The existing engine reads these; **no new entitlement logic**. If the engine hard-codes 18/8 anywhere, that is a defect — move it to data.
4. Any demo seed data must be visibly marked `DEMO` in the UI and excluded from any statutory report.
5. The 16-hour daily cap stays a data-integrity guard, labelled as such, not as a legal maximum.

**Tests.** Entitlement from configuration not constant; mid-year joiner pro-rated; carry-over cap applied and expired; weekend rule Mon–Fri minus holidays from configuration; demo data flagged.

**Out of scope.** Country-specific statutory leave packs, shift rules, overtime law.

**Rollback.** Configuration revert; no schema change beyond reference kinds.

---

### WP-12 — Security and deployment hardening

**Approvals closed:** A-09, A-60, A-61, A-62, A-241, A-243, A-244, A-245, A-246.

**Goal.** Make the security posture match what the pilot actually is: single replica, on-prem or one India region, local accounts plus TOTP, no multi-cloud, no external AI with personal data.

**Behaviour.** Work through these as separate commits:

1. **Secrets.** `JWT_SECRET` and `MFA_ENCRYPTION_KEY` mandatory outside `dev`; the random-per-start fallback must fail startup in any other profile. Secrets resolved from the environment or a secret manager, never a file in the image. Fail closed on an unresolvable credential (the adapters already do this — keep it).
2. **Identity.** Local login with HS256 for the single-replica pilot; **OIDC mandatory before any multi-replica or internet-facing deployment**, enforced by a startup check that refuses `replicas > 1` with local auth. Browser OIDC stays behind a flag, and when enabled: prefer step-up ACR over a fixed `amr` claim, no refresh tokens in the browser, IdP origin added to the nginx CSP, session storage reviewed.
3. **MFA and passwords.** As approved: MFA mandatory including admins; 12-character minimum; history 5; lockout 5 failures / 15 min; 10 recovery codes; add a 180-day maximum age for admin-console users. Never allow an admin exemption.
4. **AI egress.** Default-deny as built, plus a policy document and an enforcement test: `BUSINESS_DATA` to one provider only; `PERSONAL_DATA` and `FINANCIAL_DATA` blocked. Regex redaction is labelled "best effort, not a control" in the UI. Plain `http` only permitted for a loopback/private-network endpoint, validated by config.
5. **Edge.** nginx: rate limits as configured, CSP without weakening, actuator and Prometheus on the management port only **and verified under real Spring Security** (never verified today), request-body limits, no CORS. Document that a WAF/CDN with bot protection is required before the customer portal or career site is exposed (WP-13).
6. **Database roles.** Split a migration user (DDL, used only by the Flyway job with `MIGRATIONS_MODE=only`) from the runtime user (DML). Add the startup check that the runtime user cannot run DDL.
7. **Jobs.** `outbox-dispatch` on; `src-risk-refresh`, `src-scorecards`, `mm-reorder` off. If `mm-reorder` is ever enabled, scope its service principal to one plant and one company code.
8. **Deployment.** One target: AWS `ap-south-1` or on-prem with MinIO. Delete the Azure path from the docs rather than leaving it half-supported. RPO 24 h / RTO 8 h documented as targets, with a **tested restore** — an untested RPO is a fiction.

**Tests.** Startup refuses a missing secret in `prod`; startup refuses multi-replica with local auth; AI egress test asserting `PERSONAL_DATA` cannot be enabled without an explicit override that logs; actuator unreachable from the public port; runtime DB user cannot `CREATE TABLE`; restore drill script.

**Out of scope.** Azure Blob adapter, GCS, Key Vault, Vault AppRole, Azure AD, MFA via IdP for the pilot, WAF procurement.

**Rollback.** Each item is an independent commit; the config flags revert individually.

---

### WP-13 — Customer portal, limited mode (CR-09)

**Approvals closed:** A-18, A-140, A-611 (attachments deferred), partially A-245.

**Goal.** Enable the already-built customer portal for a small, named set of accounts, hardened at the edge, with no uploads and no public sign-up.

**Behaviour.**

1. Allow-list of customer accounts; portal logins created by staff only, one-time password handed over outside the system, MFA enforced. No self-registration.
2. Field-level exposure matrix, committed as a test fixture: orders, invoices, ticket text, account status. **Never** credit data, internal notes, costs or margins. A test asserts that a field added to the document in future does not leak by default (deny-by-default projection, not a deny-list).
3. Tickets: text only, no attachments. Internal notes invisible to the customer at the API layer, not hidden in the UI.
4. Edge: rate limits per account and per IP, session timeout, WAF/CDN required for internet exposure, and the portal must refuse to start in `prod` if `portal.public_exposure=true` and no WAF marker is configured.
5. Audit: every portal read of a document is logged with the account and the document id.

**Tests.** Customer A cannot fetch customer B's order by id (404, not 403 with existence leak); internal note absent from the customer payload; attachment endpoint absent; portal refuses public mode without WAF configured; rate limit returns 429.

**Out of scope.** File uploads (A-611), customer IdP federation (A-140), self-service password reset by e-mail until WP-08 is proven.

**Rollback.** `sd.portal.enabled=false`.

---

### WP-14 — Role dashboards and project↔ledger reconciliation

**Approvals closed:** A-323, A-403, A-502.

**Goal.** Four fixed role views (PMO, Delivery Head, PM, Finance) with activity drill-down, and a read-only report that ties PS Controlling actuals to the FI ledger on the project cost centre.

**Behaviour.**

1. Layout templates stored as reference data, publishable only by a holder of `co.dashboard.publish`; users cannot edit layouts in the pilot.
2. Drill-down: portfolio → project → WBS → activity, for every role (no role gets a shallower path).
3. Reconciliation report: per project, PS actuals by cost element versus FI postings on the project cost centre, with the variance and the unposted-in-CO / unposted-in-FI split. **Read-only** — no new postings, no settlement (A-502 explicitly rejects postings).

**Tests.** Variance is zero on a fixture where both sides agree; a deliberately missing CO booking shows in the split; a role without the permission cannot publish; drill-down reaches activity for each role.

**Rollback.** Templates removed from reference data.

---

### WP-15 — Data migration and opening balances (CR-10)

**Goal.** A repeatable, reconciled load of masters and opening balances, with a variance report the controller signs.

**Why.** No migration scope exists in the backlog, and cut-over cannot happen without opening AR, AP, assets, vendors, customers and employees. This is usually the item that eats the last three weeks before go-live.

**Behaviour.**

1. Extract scripts per entity (CSV in, validation out): chart of accounts mapping, customers with GSTIN, vendors with TAN and TDS code, employees with grade, fixed assets with acquisition date and WDV, open AR and AP items with due dates, open POs and projects.
2. Every row validated before load: GSTIN checksum (WP-10), TAN format, date sanity, currency, balance sign. A row that fails goes to a reject file with a reason, never silently dropped.
3. Load is idempotent and re-runnable: a load key per entity, upsert semantics, and a dry-run mode that reports counts without writing.
4. **Reconciliation report**: legacy trial balance → AlphaVyne opening balances, per account, with the difference; AR/AP control totals versus sub-ledger; asset register total versus GL. Signed by the controller before go-live.
5. Opening balance posting goes through the normal posting API with a dedicated `MIGRATION` document type, so the hash chain covers it like any other entry.

**Tests.** Re-run produces zero duplicates; a bad GSTIN lands in the reject file; trial balance ties on a synthetic fixture; dry run writes nothing.

**Out of scope.** Ongoing replication, cut-over scheduling, historical transaction detail (balances only).

**Rollback.** Load key deletion plus the `MIGRATION` document reversal; the report proves the starting point either way.

---

### WP-16 — Honesty pass on parked modules and stubs

**Goal.** Stop the product claiming capabilities it does not have, and make every stub say so in the UI.

**Why.** 39 requirements and 25 approvals are deliberately parked. The risk is not that they are unbuilt — it is that a screen, a button or a status makes them look built, and a pilot user trusts it. This package is small and prevents an embarrassing demo.

**Behaviour.**

1. Every `NOT_CONFIGURED` / `NO_ADAPTER` / `NOT_TRANSMITTED` state renders as an explicit, amber, explained state with the reason and the missing approval id. No silent success, no empty grid that looks like "no data".
2. Parked modules (EWM, TM, PP, QM, PM, PLM, WM): a banner per module page, "Not part of your pilot — schema retained, no support", driven by a `module.parked` flag list in configuration, not by scattered `if` statements.
3. `PAYRUN` cannot be created in production while only the placeholder engine is installed — refuse with a clear message referencing A-606.
4. E-invoice / e-way bill adapters report `NOT_CONFIGURED` with the A-17 reference. Never a plausible reference number.
5. Remove or hide dead navigation entries for features that will not exist in the pilot (career site publishing, supplier portal, job boards), rather than leaving them to fail late.

**Tests.** Snapshot tests on the amber states; a `PAYRUN` create is refused in `prod` profile; parking banner appears for each parked module and disappears when the flag is removed.

**Rollback.** Flags.

---

### WP-17 — Regression harness and evidence standard

**Goal.** A single command that proves the pilot scenarios still work, and an evidence format every future change must produce.

**Behaviour.**

1. A scenario suite covering: procure-to-pay with TDS payable, order-to-cash with TDS receivable, project-to-margin (hours × grade rate), hire-to-onboard, timesheet-to-invoice with unbilled revenue, and period close.
2. Each scenario runs against real Postgres and produces a machine-readable result plus a human summary; CI runs it on every merge.
3. An evidence template in `docs/` — commit, command, environment, output excerpt, known gaps — that every work package fills in. "Passes on the offline harness" is no longer an acceptable phrase anywhere in the repo.
4. Delete the stand-in harnesses or rename them to `standin` so nobody mistakes them for verification again.

**Rollback.** Not applicable.

---
## 5. Appendix A — every one of the 109 approvals, and what code (if any) it changes

Use this as the completeness check: if an approval is marked with a work package, that package must show the change. If it says `—`, changing code would be wrong.

| ID | Tier | Decision | Code action |
|---|---|---|---|
| `A-02` | 1 | Approve default + hold for CA (revaluation) | WP-06 (revaluation deferred) |
| `A-05` | 1 | Approve default | — locked behaviour |
| `A-06` | 1 | Approve default | WP-06 |
| `A-07` | 1 | Change to: JavaScript for pilot, TypeScript for all new modules from Phase 2 | — ADR only |
| `A-08` | 1 | Approve default | — as built |
| `A-09` | 1 | Approve default + three production changes | WP-12 |
| `A-11` | 1 | Not an approval - assign owner and gate go-live | WP-01 |
| `A-12` | 1 | Approve default + Legal trademark search | — policy |
| `A-121` | 1 | Approve default | — stub stays |
| `A-123` | 1 | Approve default | — stub stays |
| `A-13` | 1 | Hold for CA sign-off | WP-16 (no rates) |
| `A-14` | 1 | Approve default + Phase 2 bank file | — phase 2 |
| `A-140` | 1 | Change to: same limited model as A-18 | WP-13 |
| `A-141` | 1 | Approve default + decide FC billing now | WP-06 |
| `A-15` | 1 | Approve default + GSTIN/PAN format validation | WP-10 |
| `A-16` | 1 | Approve default + hold for CA on realised FX | WP-06 (realised FX) |
| `A-18` | 1 | Change to: limited named-account portal | WP-13 |
| `A-19` | 1 | Approve default | WP-02 (no interest) |
| `A-200` | 1 | Hold for CA sign-off | — record-only |
| `A-201` | 1 | Change to: hours x grade cost rate | WP-04 |
| `A-21` | 1 | Approve engine, change the values (HR sign-off) | WP-11 |
| `A-22` | 1 | Approve default + PDF offer only | WP-08 / WP-16 |
| `A-226` | 1 | Hold for Legal sign-off | WP-16 (unpublished) |
| `A-23` | 1 | Hold for Legal sign-off (DPDP) | — policy |
| `A-24` | 1 | Approve default | — no code |
| `A-240` | 1 | Change to: one target, AWS Mumbai or on-prem | WP-12 |
| `A-241` | 1 | Approve fail-closed + validate S3 before go-live | WP-12 |
| `A-242` | 1 | Change to: OIDC parked for pilot | WP-12 |
| `A-243` | 1 | Change to: one prod + one staging, India region | WP-12 |
| `A-244` | 1 | Approve default | WP-12 |
| `A-245` | 1 | Change to: WAF + scan uploads before exposure | WP-12 |
| `A-246` | 1 | Change to: split migration and runtime roles | WP-12 |
| `A-25` | 1 | Approve default | — as built |
| `A-26` | 1 | Change to: supplier portal off in pilot | WP-16 (portal off) |
| `A-27` | 1 | Approve default | — as built |
| `A-28` | 1 | Approve default + MT940 in Phase 1.5 | — CSV stays |
| `A-300` | 1 | Approve default | — manual |
| `A-301` | 1 | Approve default | — as built |
| `A-303` | 1 | Reject for pilot | — rejected |
| `A-304` | 1 | Hold for CA sign-off | — CA prepares |
| `A-32` | 1 | Hold for CA sign-off | WP-02 / WP-06 |
| `A-322` | 1 | Approve default | — as built |
| `A-323` | 1 | Change to: four fixed role views | WP-14 |
| `A-324` | 1 | Approve default | — no accrual |
| `A-340` | 1 | Approve default | — as built |
| `A-341` | 1 | Approve default | — job off |
| `A-342` | 1 | Approve default + price override permission | WP-16 (price override) |
| `A-343` | 1 | Approve default | WP-08 |
| `A-344` | 1 | Approve default | — as built |
| `A-345` | 1 | Change to: narrow the open scope | WP-11 / WP-04 |
| `A-400` | 1 | Change to: book at service receipt with GR/IR accrual | WP-05 |
| `A-401` | 1 | Defer with payroll | — deferred |
| `A-402` | 1 | Approve default + manual WIP journal | WP-07 |
| `A-403` | 1 | Change to: fixed dashboards + three templates | WP-14 |
| `A-404` | 1 | Approve default | — as built |
| `A-405` | 1 | Reject for pilot | — rejected |
| `A-406` | 1 | Reject for pilot | — rejected |
| `A-407` | 1 | Defer | — deferred |
| `A-408` | 1 | Approve default | WP-06 |
| `A-409` | 1 | Approve default | — as built |
| `A-410` | 1 | Change to: PO PDF by e-mail | WP-09 |
| `A-502` | 1 | Change to: read-only ledger reconciliation | WP-14 |
| `A-60` | 1 | Change to: HS256 single replica, OIDC before exposure | WP-12 |
| `A-600` | 1 | Defer transmission | — deferred |
| `A-601` | 1 | Defer | — deferred |
| `A-602` | 1 | Change to: PDF letter + click-to-sign evidence | — PDF exists |
| `A-603` | 1 | Approve default + e-mail hand-off | WP-08 |
| `A-604` | 1 | Change to: PS consumes approved hours at grade rates | WP-04 |
| `A-605` | 1 | Approve default | — as built |
| `A-607` | 1 | Approve default | — as built |
| `A-608` | 1 | Defer | — deferred |
| `A-609` | 1 | Approve default | — as built |
| `A-61` | 1 | Approve default | WP-12 |
| `A-610` | 1 | Change to: enable FC orders in Phase 1.5 | WP-06 |
| `A-611` | 1 | Defer | — deferred |
| `A-62` | 1 | Approve default-deny + egress policy | WP-12 |
| `A-03` | 2 | Defer for Pilot - keep structure only | — deferred |
| `A-04` | 2 | Defer for Pilot - keep structure only | WP-03 (structure) |
| `A-17` | 2 | Defer for Pilot - keep structure only | WP-10 (print only) |
| `A-20` | 2 | Defer for Pilot - keep structure only | — deferred |
| `A-606` | 2 | Defer for Pilot - keep structure only | WP-16 (refuse PAYRUN) |
| `A-700` | 2 | Defer for Pilot - structure accepted with two changes | WP-02/WP-03 (structure) |
| `A-701` | 2 | Defer for Pilot - keep structure only | — deferred |
| `A-702` | 2 | Defer for Pilot - keep structure only | — deferred |
| `A-120` | 3 | Approve default (parked) | WP-16 |
| `A-122` | 3 | Approve default (parked) | WP-16 |
| `A-220` | 3 | Approve default (parked) | WP-16 |
| `A-221` | 3 | Approve default (parked) | WP-16 |
| `A-222` | 3 | Approve default (parked) | WP-16 |
| `A-223` | 3 | Approve default (parked) | WP-16 |
| `A-224` | 3 | Approve default (parked) | WP-16 |
| `A-225` | 3 | Approve default (parked) | WP-16 |
| `A-29` | 3 | Approve default (parked) | WP-16 |
| `A-30` | 3 | Approve default (parked) | WP-16 |
| `A-302` | 3 | Approve default (parked) | WP-16 |
| `A-31` | 3 | Approve default (parked) | WP-16 |
| `A-320` | 3 | Approve default + one shared e-mail channel | WP-08 |
| `A-321` | 3 | Approve default (parked) | WP-16 |
| `A-500` | 3 | Approve default (parked) | WP-16 |
| `A-501` | 3 | Approve default (parked) | WP-16 |
| `A-503` | 3 | Approve default (parked) | — samples |
| `A-504` | 3 | Approve default (parked) | WP-16 |
| `A-505` | 3 | Approve default (parked) | WP-16 |
| `A-506` | 3 | Approve default (parked) | WP-16 |
| `A-507` | 3 | Approve default (parked) | WP-16 |
| `A-508` | 3 | Approve default (parked) | WP-16 |
| `A-80` | 3 | Approve default (parked) | WP-16 |
| `A-81` | 3 | Approve default + one Legal answer | — policy |
| `A-82` | 3 | Approve default (parked) | WP-16 |

## 6. Appendix B — pending requirements and what closes each

82 requirements. `Parked` means no code in Wave 8; the schema stays.

| Req | Module | Tier | Owner | Target | Closes when |
|---|---|---|---|---|---|
| `FI-002` | FI | 1 | FI Lead (AP) + MM Lead | 09-Jan-2027 | 3-way match screen, payment proposal review, TDS payable (WP-03) |
| `FI-003` | FI | 1 | FI Lead (AR) | 16-Jan-2027 | TDS receivable (WP-02), dunning unchanged |
| `FI-004` | FI | 1 | FI Lead (FA) + CA | 23-Jan-2027 | Register UI + depreciation run; no rates shipped |
| `FI-005` | FI | 1 | FI Lead (Treasury) | 16-Jan-2027 | Position report + manual match exercised in UAT |
| `FI-006` | FI | 1 | FI Lead (GL) | 06-Feb-2027 | Ind AS and US GAAP statements reconcile; CA signs export |
| `FI-008` | FI | 2 | Product (Tax) + CA | 30-Jun-2027 | Stays structure-only; rounding at document level |
| `FI-009` | FI | 2 | Product (Tax) + CA/GSP | 30-Jun-2027 | Structure-only; no format, no GSP |
| `FI-010` | FI | 1 | FI Lead (GL) | 06-Feb-2027 | Config only, no partners; or close as not exercised |
| `FI-011` | FI | 1 | FI Lead (Treasury) | 23-Jan-2027 | Cash position + 8-week forecast |
| `FI-012` | FI | 1 | FI Lead (Reporting) | 06-Feb-2027 | Management pack only; statutory held |
| `CO-002` | CO | 1 | CO Lead | 23-Jan-2027 | Settlement to cost centre |
| `CO-003` | CO | 1 | CO Lead | 06-Feb-2027 | Standard cost + variance as built; no actual costing |
| `CO-005` | CO | 1 | CO Lead | 23-Jan-2027 | Driver plans + forecast workbench |
| `CO-007` | CO | 1 | CO Lead + MM Lead | 06-Feb-2027 | Service-PO accrual (WP-05) + PS hours (WP-04) |
| `CO-008` | CO | 1 | CO Lead | 23-Jan-2027 | Fixed dashboards + 3 role templates (WP-14) |
| `MM-002` | MM | 1 | MM Lead | 30-Jan-2027 | PO PDF (WP-09) + 3-way match under Maven |
| `MM-008` | MM | 1 | MM Lead | 19-Dec-2026 | Close as statistical + rule-based |
| `MM-012` | MM | 2 | MM Lead + CA | 30-Jun-2027 | Structure-only |
| `MM-013` | MM | 2 | MM Lead + CA | 30-Jun-2027 | Structure-only |
| `MM-014` | MM | 1 | MM Lead | 30-Jan-2027 | Issue against project WBS posts to CO and FI |
| `SD-005` | SD | 2 | SD Lead + CA | 30-Jun-2027 | Structure-only; adapter NOT_CONFIGURED |
| `SD-006` | SD | 2 | SD Lead + CA | 30-Jun-2027 | Structure-only |
| `SD-010` | SD | 1 | SD Lead | 19-Dec-2026 | Quote costing on grade cost (WP-04) |
| `SD-011` | SD | 1 | SD Lead + FI Lead | 30-Jan-2027 | Restriction list + FC orders (WP-06) |
| `PP-004` | PP | 3 | PP Lead | Parked | Parked — no code |
| `PP-006` | PP | 3 | PP/QM Lead | Parked | Parked — no code |
| `PP-007` | PP | 3 | PP Lead | Parked | Parked — no code |
| `PP-008` | PP | 3 | PP Lead | Parked | Parked — no code |
| `PP-009` | PP | 3 | PP Lead | Parked | Parked — no code |
| `QM-007` | QM | 3 | QM Lead | Parked | Parked — no code |
| `QM-010` | QM | 3 | QM Lead | Parked | Parked — no code |
| `PM-003` | PM | 3 | PM Lead | Parked | Parked — no code |
| `PM-010` | PM | 3 | PM Lead | Parked | Parked — no code |
| `PS-005` | PS | 1 | PS Lead + PMO | 23-Jan-2027 | One real MSP file, else sample-validated |
| `PS-006` | PS | 1 | PS Lead + FI Lead | 06-Feb-2027 | FI reconciliation report (WP-14) |
| `PS-011` | PS | 1 | PS Lead | 23-Jan-2027 | Four role templates (WP-14) |
| `PLM-001` | PLM | 3 | PLM Lead | Parked | Parked — no code |
| `PLM-005` | PLM | 3 | PLM Lead | Parked | Parked — no code |
| `PLM-009` | PLM | 3 | PLM Lead | Parked | Parked — no code |
| `WM-002` | WM | 3 | WM Lead | Parked | Parked — no code |
| `WM-003` | WM | 3 | WM Lead | Parked | Parked — no code |
| `WM-005` | WM | 3 | WM Lead | Parked | Parked — no code |
| `HCM-002` | HCM | 1 | HCM Lead | 23-Jan-2027 | Record-keeping closes; amounts phase 3 |
| `HCM-003` | HCM | 1 | HCM Lead | 30-Jan-2027 | 3-condition rules + generic approval chains |
| `HCM-005` | HCM | 1 | HCM Lead (TA) | 23-Jan-2027 | Requisition + manual posting record |
| `HCM-006` | HCM | 1 | HCM Lead (TA) | 23-Jan-2027 | Talent pools + consent flag |
| `HCM-008` | HCM | 1 | HCM Lead (TA) | 30-Jan-2027 | PDF letter + click-to-sign evidence |
| `HCM-009` | HCM | 1 | HCM Lead (TA) + Legal | 30-Jan-2027 | Publish only after Legal wording |
| `HCM-010` | HCM | 1 | HCM Lead (HR Ops) | 23-Jan-2027 | HR-completed tasks |
| `HCM-011` | HCM | 1 | HCM Lead (HR Ops) | 23-Jan-2027 | E-mail hand-off (WP-08) |
| `HCM-016` | HCM | 1 | HCM Lead (Rewards) + CA | 23-Jan-2027 | Tracking + vesting only |
| `HCM-021` | HCM | 1 | HCM Lead | 30-Jan-2027 | Weekly timesheets + punches; PS hand-off (WP-04) |
| `HCM-024` | HCM | 2 | HCM Lead + CA | 30-Jun-2027 | Empty rule-set shells; PAYRUN refused |
| `HCM-025` | HCM | 2 | HCM Lead + FI Lead | 30-Jun-2027 | Posting seam only |
| `HCM-027` | HCM | 1 | HCM Lead | 06-Feb-2027 | Manual demand entries |
| `HCM-028` | HCM | 1 | HCM Lead (HR Ops) | 23-Jan-2027 | Expiry report + revoke-expired |
| `CRM-006` | CRM | 1 | CRM Lead | 19-Dec-2026 | Rule-based scoring closes |
| `CRM-007` | CRM | 1 | CRM Lead + SD Lead | 30-Jan-2027 | Limited portal (WP-13), text-only tickets |
| `EWM-001` | EWM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `EWM-002` | EWM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `EWM-003` | EWM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `EWM-004` | EWM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `EWM-005` | EWM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `EWM-006` | EWM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `EWM-007` | EWM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `EWM-008` | EWM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `EWM-009` | EWM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `EWM-010` | EWM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `EWM-011` | EWM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `TM-001` | TM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `TM-002` | TM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `TM-003` | TM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `TM-004` | TM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `TM-005` | TM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `TM-006` | TM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `TM-007` | TM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `TM-008` | TM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `TM-009` | TM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `TM-010` | TM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `TM-011` | TM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `TM-012` | TM | 3 | Unassigned (parked) | Parked | Parked — no code |
| `TM-013` | TM | 3 | Unassigned (parked) | Parked | Parked — no code |

## 7. Appendix C — configuration keys introduced in Wave 8

Every key defaults to the safe value. A key marked **must stay** has no legitimate production override.

| Key | Default | Package | Meaning |
|---|---|---|---|
| `fi.tds.enabled` | `false` | WP-02 | Master switch for TDS receivable |
| `fi.tds.payable_enabled` | `false` | WP-03 | TDS payable on vendor payments |
| `fi.tds.base_excludes_tax` | `true` | WP-02 | Exclude GST from the deduction base |
| `fi.tds.match_tolerance_minor` | `100` | WP-02 | Absolute tolerance on a short payment (paise) |
| `fi.tds.match_tolerance_bp` | `10` | WP-02 | Relative tolerance, greater of the two applies |
| `fi.tds.higher_rate_no_pan_bp` | unset | WP-03 | s.397 rate when PAN absent; unset = refuse |
| `fi.tds.auto_writeoff_enabled` | `false` | WP-02 | **must stay false** |
| `fi.tds.recon_tolerance_minor` | `0` | existing | 26AS / e-invoice reconciliation tolerance |
| `co.margin.basis` | `HOURS` | WP-04 | `HOURS` for the pilot, `GOODS` restores old formula |
| `mm.service_accrual_enabled` | `false` | WP-05 | Service POs book to cost objects |
| `sd.fx.enabled` | `false` | WP-06 | Foreign-currency sales orders |
| `sd.fx.rate_source` | `RBI_REFERENCE` | WP-06 | Rate source label; manual entry only |
| `a17.invoice_pdf_enabled` | `false` | WP-10 | Printed GST invoice template |
| `a15.validation.enabled` | `false` | WP-10 | GSTIN/PAN format validation |
| `a15.validation.blocking` | `true` | WP-10 | Block new records, warn on legacy |
| `mail.enabled` | `false` | WP-08 | Transactional e-mail channel |
| `mail.daily_cap` | `500` | WP-08 | Sends per day, all document types |
| `portal.public_exposure` | `false` | WP-13 | Requires a WAF marker to start in prod |
| `module.parked` | `EWM,TM,PP,QM,PM,PLM,WM` | WP-16 | Drives the parking banner |
| `i18n.period_label` | `tax_year` | WP-02 | 1 April – 31 March, replacing FY/AY labels |

## 8. Appendix D — migration and sequence

| Migration | Contents | Package |
|---|---|---|
| `fi V9` | `TDSCODE`, `TDSENTRY`, `TDSCHALLAN`, `TDSWRITEOFF`, `TDS_POSITION` counter, indexes on `(party, code, tax_year)` | WP-02 |
| `fi V10` | `TDSCODE` certificate columns if not in V9; `TDSENTRY.direction` backfill (nullable → `RECEIVABLE`) | WP-03 |
| `co V?` | `COST_RATE` reference, `employee.grade` if absent | WP-04 |
| `mm V?` | `PO line cost object` columns if absent; GR/IR accrual account key | WP-05 |
| `sd V?` | `order.currency`, `order.rate`, `order.rate_date`, `bank_account.currency`, FC balance | WP-06 |
| `hcm V?` | `HOLIDAY`, `LEAVE_TYPE` reference kinds; demo seed flagged | WP-11 |
| `platform V?` | `MIGRATION` document type, load-key table for idempotent import | WP-15 |

All are additive. Nothing in Wave 8 drops a column or renames one.

## 9. What NOT to build in Wave 8

Each of these is a decision, not an oversight. Building one is a defect:

1. GST e-invoicing, IRN, QR, e-way bill, GSTR returns, GSP integration (`A-03`, `A-17`, `A-701`, `A-702`). Structure and `NOT_CONFIGURED` adapters only.
2. Payroll calculation of any kind, statutory slabs, PF/ESI/PT, payslip formats (`A-20`, `A-606`). Keep the empty rule-set shells; refuse a `PAYRUN` in production.
3. Any manufacturing, warehouse, transport, PLM or maintenance feature (`PP`, `QM`, `PM`, `PLM`, `WM`, `EWM`, `TM`). Parking banners only.
4. A third ledger, minority interest, unrealised stock profit (`A-303`, `A-405` rejected).
5. Cash discount / skonto (`A-406` rejected).
6. OCR invoice capture (`A-407` deferred) and any egress of invoice images.
7. An Azure Blob adapter, GCS, Key Vault, Vault AppRole, multi-cloud Terraform (`A-240`, `A-241`).
8. OIDC browser sign-in as the pilot path (`A-242`) — flag it, do not enable it.
9. A TypeScript migration of the existing front end (`A-07`). New modules only.
10. Job-board or social posting, bulk candidate e-mail, pre-boarding portal, portal attachments, supplier portal, customer IdP federation (`A-600`, `A-601`, `A-608`, `A-611`, `A-26`, `A-140`).
11. Automatic posting from bank reconciliation, or auto write-off of any short payment (`A-409`, `A-02`).
12. Any statutory number typed into code, in any module, for any reason.

## 10. What is blocked on a human, and how to code around it

| Blocked on | Approvals | How to proceed in Wave 8 |
|---|---|---|
| CA — FX rules, depreciation, WIP, TDS rates, GST reviewer | A-02, A-13, A-32, A-304, A-700, A-701 | Build the mechanism, seed nothing, ship the flags off. The question pack lives in the workbook (`CA-Legal question pack`). |
| Legal — DPDP, e-signature, export, portal | A-12, A-23, A-226, A-26, A-81, A-602, A-140, A-141 | Same approach. Do not publish the career site; do not enable uploads. |
| Customer — vendors, TANs, grades, holidays, chart of accounts | WP-11, WP-15 | Ship an import + reject file. Never invent a master record. |
| Infrastructure — region, credentials, WAF | A-243, A-241, WP-12 | Fail closed and document the missing input; do not default to a public endpoint. |

## 11. Paste-ready brief for the coding agent

```text
You are implementing Wave 8 of AlphaVyne ERP at baseline commit 48bfc10.
Read AlphaVyne_Wave8_Implementation_Spec.md in full before writing code.

Ground rules:
- Work in the order of section 3. WP-01 (build gate) blocks everything else.
- One work package per branch. Do not merge or reorder packages.
- Read the existing code before extending it; the package names in section 1 are
  reconstructed from a backlog and must be confirmed against the tree.
- Ship mechanism, never law: no statutory constant in code, ever.
- Every new behaviour behind a flag, default off, with a test proving the
  ledger is unchanged while the flag is off.
- Do not build anything listed in section 9.
- Stop and ask, rather than guess, on: a missing statutory format, an ambiguous
  match, an unresolvable credential, or a rule that would need a rate we do not have.

Definition of done for each package: mvn verify green, unit test per rule,
Postgres test, browser flow for the user-facing path, flag-off equivalence test,
and a one-line rollback written into the package's commit message.

Report at the end of each package: what changed, what you could not verify,
which acceptance criteria pass on which evidence, and what you would do next.
```
