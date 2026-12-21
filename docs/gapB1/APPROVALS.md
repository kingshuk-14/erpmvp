# Wave B1 approvals raised (A-1400 to A-1417)

Every row was built behind a switch that defaults to off (or is configuration only), so none of them blocks the wave. With all switches off the ledger, the sales documents, the credit checks and the approvals are identical to wave A2 (identical-ledger tests in B1PostingControlTest, B1ReversalTest, B1FinanceJobTest, B1SdTest). docs/APPROVALS_REQUIRED.md is not edited by this wave; the coordinator merges these rows. No statutory figure, rate, limit or wording ships in code: each is data the company enters.

## A-1400 Margin approval: minimum margin and unknown cost (SD-040)
- Type: commercial policy.
- Decision needed: the lowest margin (percent of price) a quotation or order may carry without approval, who approves below it, and whether a line whose cost is unknown (no past delivery, no grade cost rate, foreign currency) passes.
- Built: trigger SdMarginTrigger behind sd.margin.approval_enabled (and sd.approval.enabled); sd.margin.min_bp is 0 = no rule; sd.margin.unknown_cost_ok is off, so an unknown cost needs approval (fail closed). Cost is the average cost of past posted deliveries, or the cost rate of the line's grade.
- Default: off. Recommendation: switch on after the sales head names the minimum; keep unknown cost on approval for the first quarter.

## A-1401 Credit risk classes and review cycle (SD-044, FI-086)
- Type: commercial and credit policy.
- Decision needed: the classes (for example A, B, C), the largest limit per class, how often a customer's credit is reviewed, and how many days the oldest open invoice may be past due before orders are held.
- Built: reference kind CREDIT_RISK_CLASS (cap, review months, maximum overdue days), risk class and review date on the credit profile, the check at order confirmation and a credit-reviews-due report, behind sd.credit.risk_rules_enabled. A profile naming a missing class is refused.
- Default: off, no class ships. Recommendation: three classes, review yearly for the top class and every six months for the others, after the finance head agrees the figures.

## A-1402 Posting controls: windows, reconciliation accounts, limits, field status (FI-005, FI-006, FI-014, FI-145)
- Type: accounting control (who may post what, when).
- Decision needed: the open posting window per account type and company, which accounts are reconciliation accounts that only the subledger may post to, the posting limit per role, and which fields are required or hidden per account.
- Built: five reference kinds and four switches (fi.posting.period_rules.enabled, recon_block, limits, field_status); every rule is data; with a switch off the posting path is unchanged. fi.posting.limits.default_minor applies when a role has no row.
- Default: off. Recommendation: switch on the window and the reconciliation block first (no figures needed beyond the window dates).

## A-1403 Labour and overhead absorption into the ledger (CO-019, CO-049, PS-025)
- Type: hard-to-reverse accounting.
- Decision needed: whether the allocation of activity and overhead to projects (built as management accounting) is also posted to the ledger, and to which accounts.
- Built: allocation documents with reversal; the ledger is not touched. Same question as A-1310.
- Default: management accounting only. Recommendation: decide together with A-1310.

## A-1404 Reversal reasons, date rules and mass reversal (FI-027, FI-028)
- Type: accounting control.
- Decision needed: the reason codes, whether a reversal keeps the original date, uses today or may be given any date per reason, the largest number of entries in one mass reversal, and who holds the permission.
- Built: reference kind REVERSAL_REASON (date rule ORIGINAL, TODAY or ANY), fi.reversal.reason_codes.enabled, fi.reversal.mass.enabled and fi.reversal.mass.max_entries (a cap is required), dry run before the run, a result per entry. The hash chain and the existing reversal are unchanged.
- Default: off. Recommendation: reason codes on, mass reversal off until the cap is named.

## A-1405 Change of a posted entry without reposting (FI-029)
- Type: audit and statutory (the audit trail, or edit log, expected of accounting software).
- Decision needed: whether an overlay of non-amount fields (text, reference, assignment) as a four-eyes document, with the ledger and the hash chain untouched and the old and new value logged, satisfies the edit-log expectation, and which fields may be changed.
- Built: ENTRYCHANGE document, fi.entrychange.enabled and fi.entrychange.fields (the allowed list; amounts, accounts and dates can never be listed); the voucher prints the text as it reads now plus the log.
- Default: off. Recommendation: the chartered accountant confirms the edit-log reading before it is switched on.

## A-1406 Dunning fees, interest and the wording of notices (FI-083, FI-087)
- Type: legal wording and customer charges.
- Decision needed: the text of each dunning level, whether a fee or interest is charged, at what amount or rate, and whether the contract allows it.
- Built: the notice PDF prints the configured level text and the fee and interest as recorded by the dunning run (nothing is posted by the PDF); disputes, promises to pay and collection activities, and the collector worklist, behind fi.collections.enabled.
- Default: no wording and no fee ship. Recommendation: legal reviews the three level texts.

## A-1407 E-mail of statements and dunning notices to customers (FI-084, FI-083)
- Type: customer data and communication.
- Decision needed: who may send, to which addresses (the contact on the customer record only?), the subject and body text, and the retention of the delivery log.
- Built: a person presses send; the mail channel logs the result; resend is explicit; behind fi.output.enabled and the fi.output.email permission.
- Default: off. Recommendation: send to the partner's recorded billing contact only.

## A-1408 Statutory financial statements: format, notes, regrouping, maturity split (FI-152, FI-046, FI-018)
- Type: statutory reporting.
- Decision needed: the statutory layout of the balance sheet and statement of profit and loss for the company's reporting framework, the notes to the accounts, the regrouping of ledger accounts to statutory line items (including the current / non-current split by maturity), and the comparative period.
- Built: income statement and balance sheet PDF from the existing reports, labelled "management information for the chartered accountant to review and sign; not a statutory statement". No statutory format, regrouping or maturity split is built.
- Default: management information only. Recommendation: the chartered accountant supplies the line-item mapping; it then becomes configuration.

## A-1409 Automatic accrual posting at month end (FI-154)
- Type: accounting (an unattended posting).
- Decision needed: whether the month-end accruals are posted by the scheduled job without a person, at which hour, and by which user.
- Built: job fi-accruals posts the accruals of the month just ended per company, once (re-runs skip), behind fi.jobs.accruals.enabled; it uses the same posting path and the accrual rules of wave A1.
- Default: off. Recommendation: switch on after one month of manual runs matches.

## A-1410 Progress measurement as a basis for revenue (PS-017, PS-059)
- Type: revenue recognition policy.
- Decision needed: whether percent complete by the measurement methods (0-100, 0-50-100, milestones, effort) and the forecast at completion may feed revenue recognition, and which method applies to which contract type.
- Built: management reporting only; revenue recognition is still that of wave A2 (results analysis). Forecast documents have one active version per project (database-enforced).
- Default: reporting only. Recommendation: the chartered accountant confirms the method per contract type before any link.

## A-1411 Lead assignment and duplicate handling (CRM-013, CRM-007)
- Type: personal data.
- Decision needed: the purpose and retention for leads and contacts, who may disqualify or merge a possible duplicate, and whether automatic assignment by rule is acceptable for leads from public sources.
- Built: LEAD_ASSIGN_RULE with owner pool and capacity behind crm.lead.assignment_enabled; the duplicate list only lists (nothing is merged or deleted).
- Default: off; list only. Recommendation: privacy officer reviews before importing purchased lists.

## A-1412 Quote PDF terms and validity wording (CRM A1 open item)
- Type: legal wording.
- Decision needed: the standard commercial terms printed on a quote and the letterhead text.
- Built: crm.quote.pdf_enabled, crm.quote.company_name, company_address, terms (used when the quote has none) and footer; the validity date is the quote's own. A draft prints a DRAFT watermark.
- Default: off, no terms ship. Recommendation: legal supplies the terms.

## A-1413 Adding lines to a confirmed order (SD order change, A1 open item)
- Type: commercial (changing a confirmed customer commitment).
- Decision needed: whether a new line may be added to a confirmed order by a change document, whether the customer's written consent is required, and whether availability is re-checked.
- Built: change line marked as new, priced from the conditions unless a price is given, credit re-check as for any increase, re-approval by the existing chain, change log entry; behind sd.order.amend_add_lines (and sd.order.amend_enabled). Availability is not re-checked.
- Default: off. Recommendation: on, with the consent kept as an attachment.

## A-1414 Opening open quotations and orders (SD importers, A1 open item)
- Type: data migration policy.
- Decision needed: which legacy documents are loaded (only those with open quantity?), at which prices, and who confirms them at cutover (confirming applies today's credit and availability checks).
- Built: importers SD_QUOTATION and SD_ORDER, one document with one line per row, loaded as DRAFT through the document engine; nothing is posted; permissions sd.quotation.import and sd.order.import.
- Default: drafts only. Recommendation: load open orders after the opening receivables so that credit exposure is right when they are confirmed.

## A-1415 Purchase-order change price check (MM-034, A1 open item)
- Type: purchasing control.
- Decision needed: whether a price entered on a purchase-order change document must follow the same purchasing price condition rule as a new order.
- Built: mm.po.change_price_check; a price away from the condition needs mm.po.price_override, as on a new order.
- Default: off. Recommendation: on.

## A-1416 Who may run allocation, period runs and activate a forecast (role seeding)
- Type: segregation of duties.
- Decision needed: confirmation that the project manager does not hold ps.psactalloc.execute, ps.psperiodrun.execute and ps.forecast.activate (they change figures management relies on) and the controller does.
- Built: the seeded PROJECT_MANAGER role no longer holds them; CONTROLLER does. Existing installations keep their roles until the role sync runs; the role permission matrix (ops/permission-matrix.mjs) must be regenerated against a running system.
- Default: as built. Recommendation: accept.

## A-1417 Rows not built because they need a decision first
- FI-003 fiscal year variant, FI-021 document types, FI-018 financial statement version, FI-060 invoice approval routing, FI-066, FI-072 cash journal, FI-100 cash forecast scenarios, FI-104 and FI-112 asset master fields and transfers, FI-049 prepaid schedules: each needs the chartered accountant's rule (see NOTES.md). They are listed as not built, not as raised separately.
