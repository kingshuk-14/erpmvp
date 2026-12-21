// Wave B1 read-only report pages: one spec each, rendered by the generic A1Report page (modules/a1/A1Reports.jsx).
// A path with ":project" takes the project number from the filter form instead of the query string.
const monthStart = () => `${new Date().toISOString().slice(0, 8)}01`;
const today = () => new Date().toISOString().slice(0, 10);
const month = () => today().slice(0, 7);
const year = () => String(new Date().getFullYear());

export const B1_SPECS = {
  'ps-forecast': { title: 'Forecast to complete', subtitle: 'Budget, actual, estimate to complete and estimate at completion per leaf element, forecast revenue and margin. Elements without a forecast line show the remaining budget (COMPUTED).',
    path: '/api/ps/b1/projects/:project/forecast', fields: [['project', 'Project number', '']] },
  'ps-dates': { title: 'Project dates and slip', subtitle: 'Planned, forecast and actual dates per WBS element with the slip in days and the overdue elements.', path: '/api/ps/b1/projects/:project/dates', fields: [['project', 'Project number', '']] },
  'ps-progress': { title: 'Progress by measurement method', subtitle: 'Percent complete per element by its method (0-100, 0-50-100, milestones, effort) and rolled up by weight, in basis points. Read only; record it as a progress report through the API.',
    path: '/api/ps/b1/projects/:project/progress-measurement', fields: [['project', 'Project number', ''], ['asOf', 'As of (YYYY-MM-DD)', today]] },
  'ps-closing': { title: 'Project closing cockpit', subtitle: 'The period-end steps in order (labour, allocation, billing, forecast, results analysis, reconciliation) and which are done. Read only; nothing here blocks a posting.',
    path: '/api/ps/b1/closing', fields: [['company', 'Company code', '1000'], ['period', 'Period (YYYY-MM)', month]] },
  'ps-due': { title: 'Project due list', subtitle: 'Overdue milestones, projects past their end date, blocked cost bookings, draft allocations and projects without a current forecast.', path: '/api/ps/b1/due-list', fields: [['company', 'Company code', '1000']] },
  'co-activity-analysis': { title: 'Activity price analysis', subtitle: 'Planned price against actual price per activity type, the hours consumed and the under- or over-absorption of the service cost centre. Nothing is posted.',
    path: '/api/co/b1/activity-prices/analysis', fields: [['company', 'Company code', '1000'], ['year', 'Year', year]] },
  'co-activity-proposals': { title: 'Proposed activity prices', subtitle: 'The price per hour the approved plan gives for each PLAN activity type. Copy it into a price row by hand; nothing is changed here.', path: '/api/co/b1/activity-prices/proposals', fields: [['company', 'Company code', '1000']] },
  'co-cost-report': { title: 'Cost report by element group', subtitle: 'Plan, actual and variance per cost element group for a year and months; give a saved report definition or a list of groups. Elements in no group show as (other).',
    path: '/api/co/b1/reports/run', export: '/api/co/b1/reports/export', fields: [['company', 'Company code', '1000'], ['definition', 'Report definition (optional)', ''], ['groups', 'Groups, comma separated (optional)', ''], ['year', 'Year', year], ['costCentre', 'Cost centre (optional)', ''], ['fromMonth', 'From month', '1'], ['toMonth', 'To month', '12']] },
  'co-budget-holder': { title: 'My cost centres', subtitle: 'Plan, actual and what is available for the cost centres you are responsible for.', path: '/api/co/b1/budget-holder', fields: [['company', 'Company code', '1000'], ['year', 'Year', year]] },
  'fi-collections': { title: 'Collector worklist', subtitle: 'Customers with overdue receivables first by lapsed promise, then by the overdue amount that is not in dispute; with open disputes, the open promise to pay and the last and next contact. Switch fi.collections.enabled on to fill it.',
    path: '/api/finance/b1/collections/worklist', fields: [['company', 'Company code', '1000'], ['asOf', 'As of (YYYY-MM-DD)', today], ['owner', 'Dispute owner (optional)', '']] },
  'fi-print-statement': { title: 'Customer statement (PDF)', subtitle: 'The statement of account of one customer as a PDF: balance forward, movements, open items and ageing. Switch fi.output.enabled on to print.', pdf: true,
    path: '/api/finance/b1/output/statement.pdf', fields: [['company', 'Company code', '1000'], ['customer', 'Customer number', ''], ['from', 'From (optional)', ''], ['to', 'To (YYYY-MM-DD)', today]] },
  'fi-print-voucher': { title: 'Journal voucher (PDF)', subtitle: 'The voucher of one posted entry with account names, the text as it reads now and the log of changes.', pdf: true,
    path: '/api/finance/b1/output/voucher.pdf', fields: [['company', 'Company code', '1000'], ['number', 'Entry number', '']] },
  'fi-print-statements': { title: 'Financial statements (PDF)', subtitle: 'Income statement and balance sheet as a PDF, labelled management information (the statutory format is an open approval).', pdf: true,
    path: '/api/finance/b1/output/financial-statements.pdf', fields: [['company', 'Company code', '1000'], ['framework', 'Ledger', 'IND_AS', ['IND_AS', 'US_GAAP']], ['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'crm-analytics': { title: 'Sales and service analytics', subtitle: 'Lead conversion, win rate, sales cycle length, open pipeline by stage, results by owner and activities done, for a date range.',
    path: '/api/crm/b1/analytics', fields: [['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'crm-duplicates': { title: 'Possible duplicates', subtitle: 'Live leads or contacts that share an e-mail, a phone number or a name with their organisation. A match is a hint: review it, then disqualify or deactivate the duplicate.',
    path: '/api/crm/b1/duplicates', fields: [['kind', 'Records', 'LEAD', ['LEAD', 'CONTACT']]] },
  'crm-tasks': { title: 'Due and overdue tasks', subtitle: 'Open activities due on or before the date, oldest first.', path: '/api/crm/b1/tasks/due', fields: [['asOf', 'As of (YYYY-MM-DD)', today], ['owner', 'Created by (optional)', '']] },
  'fi-posting-controls': { title: 'Posting controls', subtitle: 'The posting window per account type, reconciliation accounts, posting limits and field status in force for a company code, and which of them are switched on. Read only.',
    path: '/api/finance/b1/posting-controls', fields: [['company', 'Company code', '1000']] },
  'sd-backlog': { title: 'Order backlog', subtitle: 'Sales order lines that are not yet fully billed: quantity still to deliver, quantity to bill and the open value (company currency only in the total).',
    path: '/api/sd/b1/reports/backlog', fields: [['company', 'Company code', '1000'], ['customer', 'Customer (optional)', '']] },
  'sd-billing-list': { title: 'Billing list', subtitle: 'Posted billing documents in a date range.', path: '/api/sd/b1/reports/billing', fields: [['company', 'Company code', '1000'], ['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'sd-sales': { title: 'Sales analysis', subtitle: 'Net sales from posted billing documents by customer, material or month. Documents in another currency are counted, not added.',
    path: '/api/sd/b1/reports/sales', fields: [['company', 'Company code', '1000'], ['by', 'Group by', 'CUSTOMER', ['CUSTOMER', 'MATERIAL', 'MONTH']], ['from', 'From (optional)', ''], ['to', 'To (optional)', '']] },
  'sd-credit-reviews': { title: 'Credit reviews due', subtitle: 'Customers whose credit risk class asks for a review that is missing or overdue.', path: '/api/sd/b1/credit/reviews-due', fields: [['asOf', 'As of (YYYY-MM-DD)', today]] },
};

export { monthStart };
