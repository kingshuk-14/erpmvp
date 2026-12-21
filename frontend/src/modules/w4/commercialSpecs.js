// Wave W4 read-only pages (Sales, Materials, CRM): one spec each, rendered by the generic A1Report page (modules/a1/A1Reports.jsx).
const today = () => new Date().toISOString().slice(0, 10);

export const W4C_SPECS = {
  'sd-delivery-proposal': { title: 'Delivery proposal', subtitle: 'Open order lines that are due, grouped by priority, customer, ship-to plant, shipping condition and incoterm (one group per customer when the customer combines orders). A proposal: no delivery is created. Needs sd.w4.delivery_proposal.',
    path: '/api/sd/w4/delivery-proposal', fields: [['company', 'Company code', '1000'], ['plant', 'Plant (blank = all)', ''], ['asOf', 'As of (YYYY-MM-DD)', today]] },
  'sd-profitability': { title: 'Profitability analysis', subtitle: 'Revenue, discount, credits, cost and margin of posted invoices by up to three characteristics (CUSTOMER, MATERIAL, SALES_AREA, CHANNEL, DIVISION, SALES_ORG, MONTH, CURRENCY; separate with commas). Reads only; nothing is posted. Needs sd.w4.profitability.',
    path: '/api/sd/w4/profitability', fields: [['company', 'Company code', '1000'], ['by', 'Characteristics', 'CUSTOMER'], ['from', 'From (YYYY-MM-DD)', ''], ['to', 'To (YYYY-MM-DD)', today]] },
  'sd-packing-pdf': { title: 'Packing list of a delivery (PDF)', subtitle: 'The packing list of a delivery as a PDF, one block per handling unit. Needs sd.w4.shipping_paperwork.',
    path: '/api/sd/w4/deliveries/:delivery/packing-list/pdf', pdf: true, fields: [['delivery', 'Delivery number', '']] },
  'sd-labels': { title: 'Shipping labels of a delivery (PDF)', subtitle: 'One shipping label page per handling unit of a delivery. Needs sd.w4.shipping_paperwork.',
    path: '/api/sd/w4/deliveries/:delivery/labels/pdf', pdf: true, fields: [['delivery', 'Delivery number', '']] },
  'mm-ers-proposal': { title: 'Evaluated receipt settlement proposal', subtitle: 'Goods receipts of suppliers enabled for settlement without an invoice, that have no invoice yet. A proposal: use "Draft an ERS invoice" to make the draft. Needs mm.w4.ers_enabled.',
    path: '/api/mm/w4/ers/proposal', fields: [['company', 'Company code', '1000']] },
  'crm-survey-pending': { title: 'Satisfaction surveys to send', subtitle: 'Resolved or closed tickets whose customer has not been sent a survey and has not answered one. Needs crm.w4.survey_send.',
    path: '/api/crm/w4/surveys/pending', fields: [] },
};
