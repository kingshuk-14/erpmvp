// Wave W2 read-only report pages (CRM, Sales, Materials, Sourcing): one spec each, rendered by the generic A1Report page (modules/a1/A1Reports.jsx).
const today = () => new Date().toISOString().slice(0, 10);
const yearStart = () => `${new Date().toISOString().slice(0, 4)}-01-01`;

export const W2C_SPECS = {
  'crm-ticket-time': { title: 'Time and cost on tickets', subtitle: 'Minutes, billable minutes and amount of the time entries by status and currency. Give a ticket or a customer to narrow it.',
    path: '/api/crm/w2/ticket-time/report', fields: [['ticket', 'Ticket (blank = all)', ''], ['customer', 'Customer (blank = all)', ''], ['from', 'From (YYYY-MM-DD)', yearStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'crm-subject': { title: 'Data held about one person', subtitle: 'Leads, contacts, activities and touches that carry the e-mail address or number (for a data-subject request). Read only.',
    path: '/api/crm/w2/subject', fields: [['email', 'E-mail address', ''], ['number', 'Lead or contact number (instead)', '']] },
};
Object.assign(W2C_SPECS, {
  'sd-credit-history': { title: 'Credit review history of a customer', subtitle: 'Every credit review case of the customer with the limit before and after and who decided. Cases are kept under Credit review cases.',
    path: '/api/sd/w2/credit/:customer/history', fields: [['customer', 'Customer (business partner number)', '']] },
  'sd-commission-preview': { title: 'Commission preview', subtitle: 'What a salesperson earns on the posted invoices of a period under the commission plans. Invoices already on a statement, in another currency or without a plan are named and left out. Nothing is created.',
    path: '/api/sd/w2/commission/preview', fields: [['company', 'Company code', '1000'], ['salesperson', 'Salesperson (user name)', ''], ['currency', 'Currency', 'INR'], ['from', 'From (YYYY-MM-DD)', yearStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'sd-rebate-accrual': { title: 'Rebate accrual', subtitle: 'Active rebate agreements with the turnover so far and the rebate it earns (the whole turnover earns the rate of the highest tier reached). A figure only; nothing is posted.',
    path: '/api/sd/w2/rebates/accrual', fields: [['company', 'Company code', '1000'], ['asOf', 'As of (YYYY-MM-DD)', today]] },
  'sd-realisation': { title: 'Export realisation open items', subtitle: 'Export invoices whose foreign receipts do not yet cover them, oldest realise-by date first. Overdue needs sd.realisation.days.',
    path: '/api/sd/w2/realisation/report', fields: [['company', 'Company code', '1000'], ['asOf', 'As of (YYYY-MM-DD)', today]] },
  'sd-schedule-due': { title: 'Schedule lines due', subtitle: 'Lines of confirmed delivery schedules that fall due by the date and are not yet delivered.',
    path: '/api/sd/w2/schedules/due', fields: [['company', 'Company code', '1000'], ['asOf', 'As of (YYYY-MM-DD)', today]] },
  'src-bid-security-due': { title: 'Bid securities expiring', subtitle: 'Earnest money, guarantees and fees still held that expire within the days given (blank: the configured warning period), soonest first.',
    path: '/api/src/w2/bid-securities/due', fields: [['days', 'Within days (blank = configured)', '']] },
  'mm-msme-overdue': { title: 'MSME overdue invoices', subtitle: 'Open invoices of vendors flagged as micro or small in their tax data that are older than the configured days (mm.msme.days). Needs Finance to supply open items; otherwise it says so.',
    path: '/api/mm/w2/msme/overdue', fields: [['company', 'Company code', '1000'], ['asOf', 'As of (YYYY-MM-DD)', today]] },
  'mm-schedule-overdue': { title: 'Overdue order schedule lines', subtitle: 'Schedule lines of confirmed order schedules that are due and not yet received, oldest first. The received quantity is allocated to the schedule lines oldest date first.',
    path: '/api/mm/w2/schedules/overdue', fields: [['company', 'Company code', '1000'], ['asOf', 'As of (YYYY-MM-DD)', today]] },
  'mm-batch-determine': { title: 'Batch determination', subtitle: 'The unrestricted, unexpired batches of a material in a plant in the configured order (FEFO or FIFO). Needs mm.batchmaster.enabled.',
    path: '/api/mm/w2/batches/determine', fields: [['material', 'Material', ''], ['plant', 'Plant', '1010'], ['on', 'On (YYYY-MM-DD)', today]] },
});
export { yearStart };
