# Wave A2 ledger dimensions: approvals raised (A-1310 to A-1319)

A-1300 (Chairman, 2026-12-09) is built as approved: additive nullable columns, behind a flag that defaults to off, no history rewritten, identical ledger with the flag off. A-1300 supersedes the A-824 reasoning for NEW postings only. docs/APPROVALS_REQUIRED.md is not edited by this wave; the coordinator merges these rows.

Each row below was NOT built (or is built only as far as stated). None blocks the flag: with fi.ledger.dimensions.enabled on, everything described in LEDGER_NOTES.md works without them.

## A-1310 Project cost and WIP into the ledger by project and WBS (CO-043, PS-022, PS-034, FI-160)
- Type: hard-to-reverse accounting (new postings from Project System into the ledger).
- Decision needed: whether project labour (timesheet hours), expense claims, WIP and unbilled revenue are posted to the ledger, and from which amount.
- Context: A-760 keeps LABOUR cost "controlling only" (hours at grade cost; there is no payroll in the pilot). The dimensions now exist, so a labour posting could carry the project and WBS element, but the amount is a standard cost, not a payroll cost, and a ledger posting of it is an accounting policy.
- Options: (a) none: labour stays controlling only and the project P&L from the ledger shows material, service and billing only (built); (b) post labour at grade cost against a labour-absorbed (credit) account and an employee-cost-recovered (debit) account, with project, WBS and cost centre dimensions; (c) post only on payroll (A-401) once payroll exists.
- Default: (a). Recommendation: (b) after the chartered accountant names the two accounts and confirms the absorption treatment; WIP and unbilled revenue only after A-763.

## A-1311 Year-end closing and carry-forward by dimension (FI year-end)
- Type: hard-to-reverse accounting and audit (the closing entry is the one entry that cannot be reversed).
- Decision needed: whether the year-end closing entry and the carry-forward of balance-sheet accounts keep the profit centre, segment, project and cost centre of the lines they close.
- Built: closing entries carry no dimension (the closing routine drops them on purpose). Reports by dimension are movement reports of a date range and leave closing entries out, so a P&L by profit centre of a closed year is correct. A balance sheet by profit centre as of a date in a later year is NOT correct (opening balances do not carry the dimension).
- Options: (a) as built (period movement only, no balance sheet by dimension across years); (b) close and carry forward per profit centre and segment (retained earnings per profit centre); (c) as (b) plus project.
- Default: (a). Recommendation: (b) together with A-1313 (document splitting), because a balance sheet by profit centre needs both.

## A-1312 Real-time FI to CO: a Controlling actual from every ledger line with a cost centre (CO-002)
- Type: hard-to-reverse accounting design (double counting against the Controlling bookings that Materials, Project System, Production and Maintenance already make).
- Decision needed: which side is the record of an expense that carries a cost centre.
- Built: the FI-CO reconciliation compares ledger and Controlling PER COST CENTRE and account when the flag is on (GET /api/co/a1/reconciliation, block byCostCentre), and lists ledger lines without a cost centre. It reports and never adjusts.
- Technical note: fi cannot depend on co; the design is an interface in fi.api implemented in co (the pattern of A-1003), behind its own flag.
- Options: (a) reconcile only (built); (b) a manual journal line with a cost centre creates a Controlling actual, module bookings stay as they are and are marked as already booked; (c) Controlling reads actuals from the ledger and its own bookings stop.
- Default: (a). Recommendation: (b), after A-1003 is decided (depreciation uses the same interface).

## A-1313 Document splitting by profit centre and segment (FI-008) and the balance sheet by segment
- Type: hard-to-reverse accounting (changes the lines of every document that has AR, AP, tax or bank lines).
- Decision needed: whether the receivable, payable, tax and bank lines are split so that every document balances to zero per profit centre and per segment.
- Built: lines carry the dimensions given or derived; a document does not have to balance per dimension; the balance sheet accounts get the default profit centre and segment only when one is configured.
- Options: (a) none (built); (b) splitting by profit centre only; (c) splitting by profit centre and segment, with a configured zero-balance account for rounding.
- Default: (a). Recommendation: (c) when Ind AS 108 segment balance sheet disclosure is required (see A-1314).

## A-1314 Segment master, derivation and Ind AS 108 disclosure (CO-031, FI-134)
- Type: statutory content.
- Decision needed: the segments of the company (they are data: reference kind PC_SEGMENT, none ships), which profit centre belongs to which segment, and whether segment totals from this ledger are used in a disclosure.
- Built: the segment of a line is derived from its profit centre (profit centre master), or from the account rule, or from fi.ledger.dimensions.default_segment; the reports show it. No disclosure format, no reconciliation to the statutory statements, no inter-segment elimination.
- Default: management information only, labelled as such. Recommendation: the chartered accountant signs the segment list and the mapping before any figure leaves the company.

## A-1315 Dimensions on purchase order lines, vendor invoice lines and goods receipts (CO-004, MM-025, FI-109)
- Type: new posting behaviour (account assignment category on a PO line changes which account a receipt or invoice debits).
- Decision needed: the account assignment categories (K cost centre, P project, A asset, F order, U unknown) on goods lines, and whether an expense purchase of goods is booked to expense at receipt or at invoice (pilot decision A-400 chose book-at-receipt for services).
- Built: a service PO line and a goods issue to a cost centre or project carry the cost object into the ledger as dimensions (the dimensions follow the existing cost object fields; nothing about the account changes). Vendor invoice lines and goods PO lines carry none; a manual journal line can.
- Default: as built. Recommendation: build after the finance lead signs the account rules of MM-070.

## A-1316 Dimension-driven account determination and revenue accounts by segment (FI-037, SD-060, CO-054)
- Type: accounting design.
- Decision needed: whether the profit centre or segment selects the G/L account (revenue by segment, cost of sales by practice) and whether a customer or material gives the profit centre of a sales line (reference kind PC_ASSIGNMENT already allows objects of type CUSTOMER and MATERIAL; sales billing does not pass them yet).
- Default: no; one revenue account per event, the profit centre from the project, the cost centre or the configured default. Recommendation: derive the profit centre of a sales line from the material (assignment rule) before touching account determination.

## A-1317 Switching the flag on in a company that already has postings
- Type: hard-to-reverse (an entry posted with dimensions is hashed with version 3 and cannot be changed or hidden; turning the flag off later does not touch it).
- Decision needed: the date from which dimensions are required, and what is done with the history: nothing (built: earlier lines are shown as "(none)"), or an opening reclassification entry per profit centre at the switch date (a normal, reversible, audited journal; not built).
- Default: switch on at the start of a fiscal period, history untouched, the "(none)" row of every report explains the gap. Recommendation: switch on on the first day of a fiscal year so the year's P&L by dimension is complete.

## A-1318 Currency of Controlling and of the dimension reports (CO-006)
- Type: accounting policy (rate type and date).
- Decision needed: the reports by dimension are in the company currency (local, IND_AS ledger). A USD project billed in USD with cost in INR needs a policy for the rate used to show project profit in one currency.
- Not built. Default: local currency only. Recommendation: management rate per month, set by the chartered accountant, applied to the project report only.

## A-1319 Internal order as a ledger dimension (FI-007)
- Type: schema (a sixth column) and design.
- Decision needed: whether internal orders (capex, R&D, campaign) become a dimension of the line. Not added: the Chairman's decision names cost centre, profit centre, segment and project/WBS. An order has a cost centre, so cost is reachable through the cost centre today.
- Default: no. Recommendation: add the column when A-200 (capex settlement) and A-1312 are decided, as a second additive migration.
