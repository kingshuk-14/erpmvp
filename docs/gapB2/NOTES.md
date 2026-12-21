# Wave B2 (B1 remainder of FI, CO, PS, CRM and SD): built, partly built, not built

Scope: the 108 wave-B1 rows of FI (30), CO (22), PS (9), CRM (14) and SD (33) that docs/gapB1/NOTES.md listed as not built. MM and SRC were done in a separate worktree and are not in this file; HCM and PLATFORM rows were outside the task. Order of work: project accounting, billing, controlling, period close and reporting, bank and cash, budgeting first; then CRM and service sales; asset and rarely used rows last (not reached).

Migrations used: fi V34, co V7, ps V9, crm V4, sd V5. Approvals raised: A-1420 to A-1436 (docs/gapB2/APPROVALS.md). docs/APPROVALS_REQUIRED.md and the generated openapi and client were not touched.

Every feature is behind a switch that defaults to off and has configuration, reference data (with CSV importers where it is reference data), permissions of the form module.object.action, a UI page, and tests with an identical-result check with the switch off.

## Built

### PS
- PS-011 multi-level project hierarchy and programme roll-up (parent project, depth limit, cycle and currency checks; roll-up per currency). ps.hierarchy.enabled, ps.hierarchy.max_depth.
- PS-010 project versions (planning and simulation): a version copies the project's plan, never changes the live project, and two versions or a version and the live plan can be compared. ps.versions.enabled.
- PS-056 project status report in one page with PDF (progress, budget, estimate at completion, billing, milestones, late elements). The PDF helper TablePdf is shared by the other B2 reports.

### CO
- CO-028 internal order report (budget, collected, remaining, unsettled, over-budget flag) with CSV and PDF.
- CO-052 profitability revenue against the ledger per month; a difference is shown, never adjusted.

### FI
- FI-066 balance by period (debit, credit and balance per month for a vendor or customer account), with CSV. (A-1417 had listed this as needing a decision; the report is read-only, so it was built.)
- FI-136 G/L budget against actual (reference kind GL_BUDGET, report with variance and CSV). fi.budget.gl_enabled.
- FI-098 cheque management: lots with leaves, cheques (issued, presented, void, stale), register and CSV. fi.cheques.enabled.
- FI-032 journal templates: a template drafts a journal that then goes through the normal controls. fi.journal.templates_enabled.
- FI-046 regrouping of receivables and payables: report of debit balances in payables, credit balances in receivables and current against non-current. fi.regroup.current_days.

### CRM
- CRM-019 competitors and loss reasons on an opportunity, with the win/loss analysis by reason and competitor. crm.winloss.required.
- CRM-018 opportunity team with credit shares (at most 10000 basis points, the owner keeps the rest) and the sales credit report. crm.opportunity.team_enabled.
- CRM-035 ticket classification (category and sub-category, kind, product, root cause, related ticket) with a ticket analysis report; resolving needs a classification while crm.ticket.classification_required is on.
- CRM-040 customer satisfaction result per resolved or closed ticket (1 to 5, one per ticket) with the satisfaction report. crm.csat.enabled.
- CRM-047 record-level visibility of leads, opportunities and tickets (owner, creator, assignee, opportunity team, account team, crm.access.all). crm.access.record_level.
- CRM-051 field history on leads, opportunities and tickets (who changed which field, when, from and to; transitions too) with a history page. crm.history.enabled.

### SD
- SD-038 price mass change with preview: old conditions end the day before, new ones start on the date; nothing is overwritten.

## Partly built
- FI-140: CSV download of the new finance reports; scheduled and e-mailed reports are not built.
- CO-064: CSV of cost-centre actuals and PDF of the order report; export of plans and scheduled distribution are not built.
- CO-075: approval routing of allocation runs, order settlements and cost estimate release (co.approval.actions); cost-rate change approval is not built.
- CO-079: PDF of the order report and the cost report by element group; printable cost estimate and variance reports are not built.
- CO-080: scheduled allocation run (job co-allocation-run); ABC and costing runs and the period-end sequence are not scheduled.
- FI-046: the reclassification posting is not built (A-1420).
- FI-136: no commitment reporting.
- FI-098: no cheque printing and no positive-pay file (A-1422).
- FI-032: templates only; copy or reference of an existing document is not built.
- PS-056: no MSP export.
- CRM-040: results are recorded and reported; no survey is sent, no NPS.
- CRM-035: no link to an asset record (a product text only).
- SD-020: reason codes for cancellation of an order and header billing and delivery blocks; no item-level blocks, no rejection reasons on quotation lines.
- SD-055: billing due list, preview and collective run (one invoice per due delivery, draft unless sd.billing.run_post is on); no invoice that combines several deliveries and no split criteria.
- SD-056: billing block and a pro forma (preview and PDF) of a delivery; no separate debit memo type and no separate cancellation document type.
- SD-035: customer price groups; no price lists and no material pricing groups.
- SD-034: value scales (quantity scales and validity existed already).
- SD-037: manual discount and surcharge per line with a limit and a permission; no header-level conditions, no condition exclusion.
- SD-039: rounding of the net unit price and a minimum price; no price per 100 or 1000 units.

## Not built
- FI (24): FI-003, FI-009, FI-011, FI-013, FI-018, FI-019, FI-020, FI-021, FI-022, FI-035, FI-049, FI-052, FI-060, FI-072, FI-073, FI-080, FI-100, FI-104, FI-112, FI-116, FI-118, FI-135, FI-157, FI-161. FI-003, 018, 021, 049, 060, 072, 100, 104 and 112 need the chartered accountant's rule first (A-1417, A-1436); FI-035 needs a decision (A-1436); the rest were not reached.
- CO (16): CO-011, CO-017, CO-018, CO-020, CO-024, CO-025, CO-034, CO-039, CO-040, CO-041, CO-042, CO-053, CO-057, CO-058, CO-059, CO-066.
- PS (6): PS-006, PS-047, PS-048, PS-049, PS-050, PS-061.
- CRM (8): CRM-001, CRM-004, CRM-024, CRM-038, CRM-041, CRM-046, CRM-048, CRM-050.
- SD (25): SD-001, SD-003, SD-006, SD-007, SD-008, SD-010, SD-011, SD-013, SD-017, SD-019, SD-021, SD-022, SD-023, SD-027, SD-029, SD-032, SD-041, SD-042, SD-048, SD-049, SD-050, SD-052, SD-079, SD-081, SD-082. SD-017, 023, 032 and 081 depend on the sales organisation structure of SD-010 (A-1436).

## Design notes
- Several hooks serve one kind only through the first registered hook. New rules for an existing kind are therefore added as optional constructor parameters of the existing hook (LeadHook, OpportunityHook, TicketHook, the CO run, estimate and order hooks), not as a second hook. Record visibility (CRM-047) was first written as a separate hook and broke ticket SLA assignment in the real wiring; the end-to-end suite caught it and it now lives in the three existing hooks.
- Sales order blocks keep the status of the order (the transition has no target status), and the billing and delivery services ask the order service whether a block applies, so a manual invoice and the collective run obey the same rule.
- DocType.withTransition was added (platform) so a module can add an action to a type another file of the module defines.
- crm.access.all and sd.order.manual_condition are checked in code, not on an endpoint; they are listed in PermissionLintTest.ENFORCED_IN_SERVICE_CODE.

## Checks
- Stand-in suite (backend/standin/build.sh): 1255 passed, 0 failed, 227 classes (baseline of this branch before the wave: 1230; new: B2ProjectTest 3, B2FinanceTest 5, B2ControllingTest 4, B2CrmTest 6, B2SdTest 7).
- Frontend: vitest 315 passed (includes the tiles lint); vite build ok.
- PostgreSQL: PostgresWaveB2FinTest, five steps (fi V34, co V7, ps V9, crm V4, sd V5); db-tests/flyway-all.sh: 28 modules, 89 migration files, pass.
- Playwright: b2pages 20 passed (all new report pages, the billing run and mass-change pages with previews, navigation); crm, commercial, b1pages and a1pages suites rerun after the wave and pass. Full e2e run (all 62 suites, fresh harness each): E2E TOTAL failed=0.
- tx-mandatory-check: only the known WmOpsController.submit entry (warehouse code, not touched).
- Maven was not run (Central is blocked here). The role permission matrix is not regenerated (needs a running system).
