# Wave 1 FI/CO/PS: approvals raised (A-1700..)

All items are built behind a switch that ships OFF/empty; none blocks. Defaults are stated.

| ID | Topic | Default built | Decision needed |
|---|---|---|---|
| A-1700 | FI-095 matching bank lines to open G/L items | Off (`fi.bank.gl_item_matching`); exact amount and date or reference; group by text | Matching tolerance (days, text rules) and who may clear by hand |
| A-1701 | CO-005 Controlling follows Finance period | Off (`co.period.follow_fi`) | Whether CO actual postings stop when FI closes the period |
| A-1702 | CO-022 close checklist item CO_RUNS_COMPLETE | Present only if the company adds the task | Which allocation sequences count as mandatory |
| A-1703 | CO-024 availability thresholds | None set; level always OK | Warning and error percent per company |
| A-1704 | CO commitments from open purchase order lines | Off (`co.availability.include_commitments`) | Whether open POs reduce availability |
| A-1705 | PS-013 fiscal-year start month for budget split | Off (`ps.budget.year_split_enabled`), month 4 | Fiscal-year start month per company |
| A-1706 | Scheduled reports by mail | Off (`fi.reports.schedule_enabled`) | Allowed recipients (internal domains only) and which reports leave the system |
| A-1707 | Purchase requisitions as commitments (PS-015, CO-025) | Not built | MM requisition lines need cost-object fields (owner of MM) |
| A-1708 | Purchase order commitments on internal orders | Not built | PO cost-object type lacks INTERNAL_ORDER |
| A-1709 | CO cost-rate change control | Off (`co.costrate.change_control`) | Whether COST_RATE changes need a four-eyes change request |
| A-1710 | Scheduled period-end CO runs | Off (`co.jobs.period_runs_enabled`) | Which runs may be scheduled; costing never auto-released |
| A-1711 | Cash application rules and amount tolerance | Off (`fi.ar.cash_rules`, `fi.ar.cash_amount_tolerance`) | Tolerance value; proposals only, never auto-applied |
| A-1712 | Journal copy | Off (`fi.journal.copy_enabled`) | Who may copy journals |
| A-1713 | Account blocked for posting (FI-019) | Off (`fi.account.control_enabled`) | Which accounts are blocked and by whom |
| A-1714 | Project contract rate-card requirement (PS-061) | Off (`ps.contract.require_rate_card`) | Whether activation needs a rate card |
| A-1715 | Profitability targets (CO-053) | Data only (CO_PA_TARGET) | Who sets targets and at what segment level |
