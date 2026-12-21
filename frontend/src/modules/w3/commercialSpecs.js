// Wave W3 read-only report pages (CRM, Sales, Materials, Sourcing): one spec each, rendered by the generic A1Report page (modules/a1/A1Reports.jsx).
const today = () => new Date().toISOString().slice(0, 10);

export const W3C_SPECS = {
  'sd-shortage': { title: 'Stock shortage list', subtitle: 'Open order lines that stock does not cover, with the date open supply could cover them. A proposal: no confirmed quantity or date is changed.',
    path: '/api/sd/w3/shortage', fields: [['company', 'Company code', '1000'], ['plant', 'Plant (blank = all)', '']] },
  'sd-packing-list': { title: 'Packing list of a delivery', subtitle: 'The handling units of a delivery with packaging, quantities and weights. Needs sd.packing.enabled.',
    path: '/api/sd/w3/deliveries/:delivery/packing-list', fields: [['delivery', 'Delivery number', '']] },
  'sd-billing-groups': { title: 'Deliveries that could be billed together', subtitle: 'Proposal only: the deliveries that are due, grouped by customer, currency and the split criteria. No invoice is created; billing still makes one invoice per delivery. Needs sd.billing.combine_enabled.',
    path: '/api/sd/w3/billing-groups', fields: [['company', 'Company code', '1000'], ['asOf', 'As of (YYYY-MM-DD)', today], ['customer', 'Customer (blank = all)', '']] },
  'sd-serial-trace': { title: 'Serial number trace', subtitle: 'The deliveries a serial number went out on. Needs sd.tracking.enabled.',
    path: '/api/sd/w3/serials/:serial', fields: [['serial', 'Serial number', '']] },
  'mm-outline-consumption': { title: 'Outline agreement consumption', subtitle: 'How much of a value or quantity agreement has been called off by purchase orders, and what remains. Needs mm.outline.enabled.',
    path: '/api/mm/w3/outline/:number/consumption', fields: [['number', 'Agreement number', '']] },
  'src-optimise-exact': { title: 'Exact award optimiser', subtitle: 'The cheapest split of a closed event within the largest share of one line a single supplier may get (basis points, 10000 = whole line) and the largest number of suppliers (0 = no limit). A proposal; no award is created.',
    path: '/api/src/w3/events/:event/optimise-exact', fields: [['event', 'Event number', ''], ['maxShareBp', 'Largest share per supplier (basis points)', '10000'], ['maxSuppliers', 'Largest number of suppliers (0 = no limit)', '0']] },
  'src-bid-history': { title: 'Bid history of a supplier', subtitle: 'The bids of one supplier for an event: revisions, the bid each replaced, and alternative offers.',
    path: '/api/src/w3/events/:event/bid-history', fields: [['event', 'Event number', ''], ['vendor', 'Supplier (business partner number)', '']] },
};
