// Gap wave 1 pages for Finance, Controlling and Projects: one spec each, rendered by the generic report page (modules/a1/A1Reports.jsx, shared Card/PageHeader/table classes only).
const today = () => new Date().toISOString().slice(0, 10);
const thisMonth = () => today().slice(0, 7);
const year = () => String(new Date().getFullYear());

export const W1_SPECS = {
  'fi-bank-gl-items': { title: 'Bank account G/L items not yet cleared', subtitle: 'Postings on the bank G/L account that no statement line has cleared yet. Clearing is on only while fi.bank.gl_item_matching is on; nothing is posted here.',
    path: '/api/finance/w1/bank/gl-items', fields: [['company', 'Company code', '1000'], ['bankAccount', 'Bank account', '']] },
  'fi-scheduled-reports': { title: 'Reports that can be scheduled', subtitle: 'The reports a schedule (reference kind REPORT_SCHEDULE) can mail each month. Mail goes only to internal addresses and only while fi.reports.schedule_enabled is on.',
    path: '/api/finance/w1/reports', fields: [] },
  'fi-report-download': { title: 'Download a scheduled report now', subtitle: 'The same CSV the monthly mail carries, for a company and a month. Report ids: see the list of reports that can be scheduled.',
    csvOnly: true, path: '/api/finance/w1/reports/:id/download', export: '/api/finance/w1/reports/:id/download', fields: [['id', 'Report id', 'TRIAL_BALANCE'], ['company', 'Company code', '1000'], ['period', 'Month (YYYY-MM)', thisMonth]] },
  'fi-journal-copy': { title: 'Copy of a posted journal', subtitle: 'The draft of a new journal with the lines of a posted entry, or with debit and credit swapped (mirror). Needs fi.journal.copy_enabled. Nothing is posted: key the draft in the journal screen.',
    path: '/api/finance/w1/journals/:number/copy', fields: [['number', 'Journal entry number', ''], ['company', 'Company code', '1000'], ['date', 'Posting date of the new journal (YYYY-MM-DD)', today], ['mirror', 'Mirror image', 'false', ['false', 'true']]] },
  'fi-ic-recon': { title: 'Intercompany reconciliation by document', subtitle: 'Open receivables of company A on company B against the open payables of B on A, matched by currency and amount; what is left is listed with the explanation recorded for it. Nothing is posted.',
    path: '/api/finance/w1/intercompany/reconciliation', fields: [['companyA', 'Company code A', '1000'], ['companyB', 'Company code B', '2000'], ['asOf', 'As of (YYYY-MM-DD)', today]] },
  'co-availability': { title: 'Cost-centre availability', subtitle: 'Plan, actual, open commitments, what is left, the share used and a level (OK, WARN, OVER) against the thresholds co.availability.warn_bp and error_bp, with a year-end estimate. Download as CSV or as a variance PDF.',
    path: '/api/co/w1/availability/cost-centres', export: '/api/co/w1/availability/cost-centres/export', pdfPath: '/api/co/w1/variance.pdf',
    fields: [['company', 'Company code', '1000'], ['year', 'Year', year], ['plan', 'Plan number', ''], ['asOfMonth', 'Up to month (1-12)', '12'], ['costCentre', 'Cost centre (optional)', '']] },
  'co-multi-year': { title: 'Plans of several years', subtitle: 'The approved plans (budgets or forecasts) of consecutive years side by side per cost centre, with the actual of each year. A year without an approved plan shows none.',
    path: '/api/co/w1/multi-year', fields: [['company', 'Company code', '1000'], ['fromYear', 'From year', year], ['toYear', 'To year', () => String(Number(year()) + 2)], ['kind', 'Kind', 'BUDGET', ['BUDGET', 'FORECAST']], ['costCentre', 'Cost centre (optional)', '']] },
  'co-pa-targets': { title: 'Profitability against targets', subtitle: 'Revenue, cost and margin of the profitability segments against the targets kept as CO_PA_TARGET records, with the gap and the share reached.',
    path: '/api/co/w1/pa-targets', fields: [['company', 'Company code', '1000'], ['year', 'Year', year], ['asOf', 'As of (YYYY-MM-DD, optional)', '']] },
  'fi-account-groups': { title: 'Account group check', subtitle: 'Accounts that are in no account group, in several, or whose type differs from the group they sit in.',
    path: '/api/finance/w1/accounts/group-check', fields: [] },
  'co-availability-orders': { title: 'Internal order availability', subtitle: 'Budget, cost collected, what is left and the level of each internal order.', path: '/api/co/w1/availability/orders', fields: [['company', 'Company code', '1000']] },
  'co-estimate-print': { title: 'Print a cost estimate', subtitle: 'The calculated cost estimate of a product (components, operations, totals per unit) as a PDF. A draft estimate has to be calculated first.',
    pdf: true, path: '/api/co/w1/estimates/:number/pdf', fields: [['number', 'Cost estimate number', '']] },
  'ps-backlog': { title: 'Contract backlog of projects', subtitle: 'Per project: contract value (active and closed customer contracts, else the active billing plan), billed to date and what is left to bill.',
    path: '/api/ps/w1/backlog', fields: [['company', 'Company code', '1000']] },
  'ps-resource-finder': { title: 'Resource finder', subtitle: 'Resources that have every skill asked for (comma separated), with the employee behind each and the capacity per day.',
    path: '/api/ps/w1/resources', fields: [['skills', 'Skills (for example SAP FI, ABAP)', '']] },
  'ps-budget-year': { title: 'Project budget by fiscal year', subtitle: 'The budget of a project split over fiscal years from the element dates. Needs ps.budget.year_split_enabled; the first month of the fiscal year is ps.budget.fy_start_month.',
    path: '/api/ps/w1/projects/:project/budget-by-year', fields: [['project', 'Project number', '']] },
  'ps-msp-export': { title: 'Export a project schedule (Microsoft Project XML)', subtitle: 'The WBS of a project as an MSPXML file; elements without dates take the project dates and a warning is shown.',
    csvOnly: true, path: '/api/ps/w1/projects/:project/export-msp', export: '/api/ps/w1/projects/:project/export-msp', fields: [['project', 'Project number', '']] },
};
