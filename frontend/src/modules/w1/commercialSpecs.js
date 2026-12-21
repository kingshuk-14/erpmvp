// Wave W1 read-only report pages (CRM, Sales, Materials, Sourcing): one spec each, rendered by the generic A1Report page (modules/a1/A1Reports.jsx).
const today = () => new Date().toISOString().slice(0, 10);
const year = () => String(new Date().getFullYear());
const yearStart = () => `${new Date().toISOString().slice(0, 4)}-01-01`;

export const W1C_SPECS = {
  'crm-kb-search': { title: 'Knowledge base search', subtitle: 'Published articles ranked by the words you type (title counts most, then tags, then the text). Maintain articles under Knowledge articles.',
    path: '/api/crm/w1/kb/search', fields: [['q', 'Words to look for', ''], ['limit', 'Most articles', '10']] },
  'crm-ticket-suggestions': { title: 'Suggested articles and replies for a ticket', subtitle: 'The articles that fit the ticket subject and description, and the canned replies for its category.',
    path: '/api/crm/w1/tickets/:number/suggestions', fields: [['number', 'Ticket number', '']] },
  'crm-contact-accounts': { title: 'Accounts of a contact', subtitle: 'The contact\'s own customer and every active link to another account, with the role at each.',
    path: '/api/crm/w1/contacts/:number/accounts', fields: [['number', 'Contact number', '']] },
  'crm-account-contacts': { title: 'Contacts of an account', subtitle: 'Contacts of the customer and contacts linked to it from another account, with the primary contact marked.',
    path: '/api/crm/w1/accounts/:customer/contacts', fields: [['customer', 'Customer (business partner number)', '']] },
  'crm-territories': { title: 'Territories', subtitle: 'Accounts, open leads and open pipeline per territory. Territories are set by the rules of Admin Console > Territories while crm.territory.enabled is on.',
    path: '/api/crm/w1/territories/report', fields: [] },
  'crm-nps': { title: 'Net promoter score', subtitle: 'Surveys of the period that carry an NPS answer: promoters (9-10), passives (7-8), detractors (0-6) and the score in basis points.',
    path: '/api/crm/w1/nps', fields: [['from', 'From (YYYY-MM-DD)', () => `${year()}-01-01`], ['to', 'To (YYYY-MM-DD)', today]] },
  'sd-margin': { title: 'Sales margin', subtitle: 'Posted billing less the cost stamped on the delivery at goods issue, by customer, material, sales area or month.',
    path: '/api/sd/w1/reports/margin', fields: [['company', 'Company code', '1000'], ['by', 'Group by (CUSTOMER, MATERIAL, SALES_AREA, MONTH)', 'CUSTOMER'], ['from', 'From (YYYY-MM-DD)', yearStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'sd-sales-areas': { title: 'Sales by sales area', subtitle: 'Orders and order value per sales area (confirmed and closed orders).',
    path: '/api/sd/w1/reports/sales-areas', fields: [['company', 'Company code', '1000']] },
  'sd-incomplete': { title: 'Incomplete sales documents', subtitle: 'Draft quotations and orders that break an incompletion rule for sending or confirming, and what is missing.',
    path: '/api/sd/w1/reports/incomplete', fields: [['company', 'Company code', '1000']] },
  'sd-hierarchy': { title: 'Customer hierarchy', subtitle: 'The credit account of a customer and the customers that roll up into it (credit exposure counts all of them while sd.credit.hierarchy_rollup is on).',
    path: '/api/sd/w1/customers/:customer/hierarchy', fields: [['customer', 'Customer (business partner number)', ''], ['company', 'Company code', '1000']] },
  'src-technical-view': { title: 'Bids without prices (technical scoring)', subtitle: 'The submitted bids of a sealed two-envelope event once the technical envelope is open. Prices stay hidden until the commercial opening.',
    path: '/api/src/w1/events/:number/technical-view', fields: [['number', 'Sourcing event number', '']] },
  'src-optimise': { title: 'Award optimiser', subtitle: 'A proposal that spreads each line over the cheapest bidders within a largest share per supplier and a largest number of suppliers. It creates no award; use the lines for a split award.',
    path: '/api/src/w1/events/:number/optimise', fields: [['number', 'Sourcing event number', ''], ['maxShareBp', 'Largest share of a line per supplier (basis points)', '10000'], ['maxSuppliers', 'Largest number of suppliers (0 = no limit)', '0']] },
  'src-survey-scores': { title: 'Supplier survey scores', subtitle: 'Average score per criterion of the submitted surveys, in tenths of a point (853 = 85.3).',
    path: '/api/src/w1/survey-scores', fields: [['vendor', 'Vendor (blank = all)', '']] },
  'src-consumption': { title: 'Rate-card consumption', subtitle: 'Per rate-card line of a contract: ordered and delivered quantity (hours or days), ordered value and what remains of the maximum.',
    path: '/api/src/w1/contracts/:number/consumption', fields: [['number', 'Contract number', '']] },
  'src-cost-objects': { title: 'Spend by cost object', subtitle: 'Order lines by cost centre, project, order or internal order. Give a cost object to drill into its lines.',
    path: '/api/src/w1/spend/cost-objects', fields: [['from', 'From (YYYY-MM-DD)', yearStart], ['to', 'To (YYYY-MM-DD)', today], ['type', 'Type (blank = all)', ''], ['costObject', 'Cost object (drill-down)', '']] },
};
export { yearStart };
