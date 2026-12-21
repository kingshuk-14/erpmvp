# Wave B2 approvals raised (A-1420 to A-1436)

Every row was built behind a switch that defaults to off (or is configuration only), so none of them blocks the wave. With all switches off the ledger, the sales documents, prices, billing, credit checks, CRM records and approvals are identical to wave B1 (identical-ledger and identical-result tests in B2FinanceTest, B2ControllingTest, B2CrmTest, B2SdTest, B2ProjectTest). docs/APPROVALS_REQUIRED.md is not edited by this wave; the coordinator merges these rows.

## A-1420 Regrouping of receivables and payables: current or non-current, and the reclassification entry (FI-046)
- Type: accounting rule (statutory presentation).
- Decision needed: the chartered accountant's rule for splitting a balance into current and non-current (the cut-off in days from the balance sheet date), how debit balances in payables and credit balances in receivables are shown, and whether a reclassification entry is posted at period end or only the report is used.
- Built: the report (fi.regroup.current_days sets the cut-off; 0 = everything current). It reads the sub-ledgers and posts nothing.
- Not built: the reclassification posting.
- Default: report only. Recommendation: use the report for the balance sheet note first; decide on a posted reclass entry with the auditor.

## A-1421 G/L budget: who owns it and who approves it (FI-136)
- Type: finance policy.
- Decision needed: whether G/L budgets are kept per account and month (as built), who may enter and change them, whether a budget needs approval before it counts, and the commitment source for commitment reporting.
- Built: reference kind GL_BUDGET and the budget-against-actual report behind fi.budget.gl_enabled. Commitment reporting is not built.
- Default: off. Recommendation: one budget version per year, approved by the finance head, changed only by a new version.

## A-1422 Cheques: bank format, stale period, who may void (FI-098)
- Type: banking and control.
- Decision needed: the bank's cheque-print and positive-pay file layout (each bank differs), after how many months a cheque is stale, and who may void a cheque (separation from the person who issued it).
- Built: cheque lots, cheques (issued, presented, void, stale), the register and CSV, behind fi.cheques.enabled. No printing and no bank file.
- Default: off. Recommendation: name the bank first; build the file for that bank only.

## A-1423 Journal templates: who may use them (FI-032)
- Type: control.
- Decision needed: which roles may create templates and which may draft from them, and whether a drafted entry from a template needs the usual approval.
- Built: templates (fi.journal.templates_enabled) only create a draft journal; the draft goes through the normal posting controls and approval.
- Default: off. Recommendation: accept; no extra approval beyond the normal one.

## A-1424 Approval routing of Controlling actions (CO-075)
- Type: control (who approves).
- Decision needed: which actions need approval (allocation run, order settlement, cost estimate release) and the approval chain of each.
- Built: co.approval.actions lists the actions that are routed; an approval chain named for the action is configured in the workflow admin. With no chain the action runs at once. Cost-rate change approval is not built.
- Default: empty list (nothing routed). Recommendation: route the allocation run and the settlement; keep estimate release with the controller.

## A-1425 Scheduled allocation job: who runs it and when (CO-080)
- Type: operations and control.
- Decision needed: the user the job acts as (a named service user with only the allocation permission), the day of the month it runs and whether a run needs approval.
- Built: job co-allocation-run, behind co.jobs.allocation_enabled, runs the previous month's cycles listed in the reference kind CO_SCHEDULED_CYCLE once per cycle and period. ABC and costing runs are not scheduled.
- Default: off.

## A-1426 Profitability reconciliation: revenue accounts and tolerance (CO-052)
- Type: accounting rule.
- Decision needed: which income accounts count as sales revenue for the comparison with the profitability facts (co.pa.revenue_accounts; blank = every income account), and the difference that is acceptable (co.pa.reconciliation_tolerance_minor).
- Built: the reconciliation per month; a difference is shown and never adjusted.
- Default: all income accounts, tolerance 0.

## A-1427 Collective billing: post the invoices automatically? (SD-055)
- Type: financial and tax control.
- Decision needed: whether the billing run only creates draft invoices for a person to post (default) or posts them itself, and who may run it.
- Built: the due list, the run and a preview. sd.billing.run_post is off, so the run creates drafts. sd.billing.run_max_documents caps one run (0 = 200).
- Default: drafts. Recommendation: keep drafts until invoice tax and e-invoicing are proven in production.

## A-1428 Manual discounts and surcharges on sales lines (SD-037)
- Type: commercial policy.
- Decision needed: whether sales staff may type a discount or surcharge on a line, the largest discount (sd.pricing.manual_max_discount_bp; 0 = no limit) and who holds the permission sd.order.manual_condition.
- Built: behind sd.pricing.manual_conditions_enabled. The line keeps the pricing steps so the discount is visible. Header-level conditions and condition exclusion are not built.
- Default: off, no limit set. Recommendation: switch on with a limit and the permission for sales managers only; use the margin approval (A-1400) below the limit.

## A-1429 Reason codes and blocks: lists and who may block or release (SD-020, SD-056)
- Type: commercial and credit control.
- Decision needed: the reason codes (cancellation, billing block, delivery block), whether a reason is mandatory (sd.reasons.required), and who may block and who may release (sd.order.block_billing, sd.order.block_delivery).
- Built: reference kind SD_REASON and the blocks on the order header, behind sd.blocks.enabled. Item-level blocks and rejection reasons on a quotation line are not built.
- Default: off, no codes ship.

## A-1430 Price groups, value scales and rounding (SD-034, SD-035, SD-039)
- Type: commercial and tax policy.
- Decision needed: the customer price groups, whether a price is rounded (and to what multiple) before tax, and whether a minimum price applies.
- Built: customer price groups (SD_CUSTOMER_GROUP), value scales and rounding with a MIN_PRICE condition, each behind its own switch (sd.pricing.groups_enabled, value_scales_enabled, rounding_enabled). A price per 100 or per 1000 units is not built.
- Default: off. Recommendation: no rounding of the unit price unless the contracts say so; invoice-level rounding is a tax matter.

## A-1431 CRM record-level visibility (CRM-047)
- Type: data access policy.
- Decision needed: who sees which leads, opportunities and tickets: the owner, the creator, the assignee, members of the opportunity team and of the account team, and holders of crm.access.all (as built); and whether the same rule applies in reports.
- Built: behind crm.access.record_level. Reads and lists leave out records the user may not see.
- Default: off (everyone with the read permission sees everything). Recommendation: switch on once owners are filled in on existing records.

## A-1432 Opportunity team and sales credit split (CRM-018)
- Type: commercial policy (feeds commission).
- Decision needed: the roles on a deal, the maximum total credit (as built: shares total at most 10000 basis points, the owner keeps the rest) and whether credit is used for commission or only reporting.
- Built: team members and the credit report, behind crm.opportunity.team_enabled. Nothing is paid from it.
- Default: off.

## A-1433 Customer satisfaction survey: delivery and consent (CRM-040)
- Type: customer communication and data protection.
- Decision needed: whether and how customers are asked (e-mail, portal), consent and opt-out, the scale (as built: 1 to 5) and whether an NPS question is added.
- Built: results are recorded against resolved or closed tickets (one per ticket) and reported, behind crm.csat.enabled. Nothing is sent to customers.
- Default: off.

## A-1434 CRM field history: which fields and for how long (CRM-051)
- Type: audit and data protection.
- Decision needed: the fields kept (crm.history.fields; default list covers owner, stage, value, dates, priority and the like), the retention period (as built: the last 500 changes per record) and who may read it (crm.history.read).
- Built: history is kept on the record itself, behind crm.history.enabled. The existing audit log is unchanged.
- Default: off.

## A-1435 Project versions and programme roll-up (PS-010, PS-011)
- Type: project accounting policy.
- Decision needed: whether a version can ever replace the live plan (as built it cannot: adoption only through a change order), the depth of the hierarchy (ps.hierarchy.max_depth) and how a programme with projects in different currencies is shown (as built: one total per currency, no conversion).
- Built: behind ps.hierarchy.enabled and ps.versions.enabled.
- Default: off.

## A-1436 Rows not built because they need a decision first (pointer)
- The rows of A-1417 stay open: FI-003, FI-018, FI-021, FI-049, FI-060, FI-072, FI-100, FI-104, FI-112.
- FI-035 negative postings and reverse-sign controls: needs the chartered accountant's rule on when a negative posting is allowed (it changes how the trial balance reads); not started.
- SD-017 sales document types, SD-023 copy control, SD-032 condition technique and SD-081 authorisation by sales area need the sales organisation structure (SD-010) decided first; not started.
