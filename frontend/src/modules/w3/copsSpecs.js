// Wave W3 Controlling and Project System read-only report pages: one spec each, rendered by the generic A1Report page (modules/a1/A1Reports.jsx).
const today = () => new Date().toISOString().slice(0, 10);
const monthStart = () => today().slice(0, 8) + '01';

export const W3P_SPECS = {
  'co-overhead-preview': { title: 'Overhead to charge', subtitle: 'What the overhead rules would charge on internal orders or cost centres up to a date: base, charge to date, charged before and the difference. Read only; a run posts it (needs co.overhead.enabled).',
    path: '/api/co/w3/overhead/preview', fields: [['company', 'Company code', '1000'], ['objectType', 'Charged on (ORDER or COST_CENTRE)', 'ORDER'], ['object', 'One order or cost centre (blank = all)', ''], ['to', 'Up to (YYYY-MM-DD)', today]] },
  'co-estimate-components': { title: 'Cost components of an estimate', subtitle: 'A cost estimate split into material, activity and the overhead components of the PRODUCT overhead rules. The estimate and its standard price are not changed.',
    path: '/api/co/w3/estimates/:number/components', fields: [['number', 'Cost estimate number', ''], ['on', 'Rules valid on (blank = costing date)', '']] },
  'co-payroll-preview': { title: 'Payroll cost to transfer', subtitle: 'What a posted payroll run would transfer to cost centres by the component mapping, and every line that cannot be placed. Needs a posted pay run (no payroll engine ships).',
    path: '/api/co/w3/payroll-cost/preview', fields: [['company', 'Company code', '1000'], ['payRun', 'Payroll run number', '']] },
  'co-wip-preview': { title: 'Work in progress of internal orders', subtitle: 'The cost collected and not settled per order at a date, and the change since the previous posted run. Only the order types of co.wip.order_types are listed.',
    path: '/api/co/w3/wip/preview', fields: [['company', 'Company code', '1000'], ['asOf', 'Period end (YYYY-MM-DD)', today]] },
  'co-price-change-preview': { title: 'Standard price change on stock', subtitle: 'Released cost estimates against the price the stock is valued at, with the quantity in stock and the revaluation each would need. Posting needs an adapter from Materials and Finance (none ships).',
    path: '/api/co/w3/price-change/preview', fields: [['company', 'Company code', '1000'], ['plant', 'Plant', '1010'], ['asOf', 'As of (YYYY-MM-DD)', today]] },
  'co-ic-proposal': { title: 'Intercompany recharge proposal', subtitle: 'The cost a provider cost centre collected in a period on an intercompany agreement, the mark-up and the total to recharge. Posting is the recharge document (needs co.ic.recharge_enabled).',
    path: '/api/co/w3/ic/proposal', fields: [['agreement', 'Agreement code', ''], ['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'co-pa-report': { title: 'Profitability analysis by operating concern', subtitle: 'Lines of an operating concern by characteristic and value field. Characteristic codes in rows and columns are separated by commas; a filter is KEY=VALUE;KEY=VALUE.',
    path: '/api/co/w3/pa/report', export: '/api/co/w3/pa/report/export', fields: [['concern', 'Operating concern', ''], ['company', 'Company code (blank = all you may see)', ''], ['rows', 'Rows (characteristics)', ''], ['cols', 'Columns (characteristics)', ''], ['filter', 'Filter', ''], ['from', 'From (YYYY-MM-DD)', ''], ['to', 'To (YYYY-MM-DD)', '']] },
  'ps-settlement-report': { title: 'Settlement of a project', subtitle: 'The cost booked on each WBS element, what is settled, what is not, the rules that apply and the settlements made. Read only.',
    path: '/api/ps/w3/projects/:project/settlement-preview', fields: [['project', 'Project number', ''], ['asOf', 'As of (YYYY-MM-DD)', today], ['profile', 'Settlement profile (blank = none)', '']] },
  'ps-overhead-preview': { title: 'Project overhead to charge', subtitle: 'What the PROJECT overhead rules would charge on each leaf WBS element up to a date. Read only; a project overhead run charges it (needs co.overhead.enabled).',
    path: '/api/ps/w3/projects/:project/overhead', fields: [['project', 'Project number', ''], ['to', 'Up to (YYYY-MM-DD)', today]] },
  'ps-cross-recharge': { title: 'Labour of other companies on a project', subtitle: 'Project hours worked by employees of another company code, grouped by provider company, and the intercompany recharge each would need. Hours of an employee with no known home company are listed, never recharged.',
    path: '/api/ps/w3/projects/:project/cross-recharge', fields: [['project', 'Project number', ''], ['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'ps-fx-result': { title: 'Project result in a second currency', subtitle: 'Invoiced value less posted cost in another currency at the rate of each document date and at the report date, with the difference. A management view; nothing is posted (needs ps.fx.margin_enabled).',
    path: '/api/ps/w3/projects/:project/fx-result', fields: [['project', 'Project number', ''], ['currency', 'Second currency', 'USD'], ['asOf', 'Report date (YYYY-MM-DD)', today]] },
};
