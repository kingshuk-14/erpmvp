// Wave W4 read-only report pages (Plant Maintenance, Product Lifecycle, Warehouse): one spec each, rendered by the generic A1Report page (modules/a1/A1Reports.jsx).
const today = () => new Date().toISOString().slice(0, 10);
const monthStart = () => `${new Date().toISOString().slice(0, 8)}01`;

export const W4_SPECS = {
  'pm-kpis': { title: 'Maintenance key figures', subtitle: 'Backlog, completion, overdue work and breakdown share for the period.',
    path: '/api/pm/w4/kpis', fields: [['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today], ['asOf', 'As of (blank = today)', '']] },
  'pm-failure-analysis': { title: 'Failure analysis', subtitle: 'Damage, cause and object part coding of notifications in the period. Needs the coding switch of the wave.',
    path: '/api/pm/w4/failure-analysis', fields: [['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'pm-overdue-notifications': { title: 'Overdue notifications', subtitle: 'Open notifications past their required end or response time.',
    path: '/api/pm/w4/overdue-notifications', fields: [['asOf', 'As of (blank = today)', '']] },
  'pm-cost-compare': { title: 'Planned against actual cost of an order', subtitle: 'Planned and actual spare-part and labour cost of one maintenance order. Reading only.',
    path: '/api/pm/w4/orders/:number/cost-compare', fields: [['number', 'Maintenance order number', '']] },
  'pm-where-used': { title: 'Where a spare part is used', subtitle: 'The equipment bills of material that contain the material.',
    path: '/api/pm/w4/where-used/:material', fields: [['material', 'Material', '']] },
  'pm-equipment-search': { title: 'Equipment search by class and characteristic', subtitle: 'Finds equipment by class code and a characteristic value. Needs the classification switch of the wave.',
    path: '/api/pm/w4/equipment-search', fields: [['classCode', 'Class code', ''], ['characteristic', 'Characteristic', ''], ['value', 'Value', '']] },
  'pm-equipment-history': { title: 'Equipment history', subtitle: 'Notifications, orders, installations and measurements of one piece of equipment in one place.',
    path: '/api/pm/w4/equipment/:number/history', fields: [['number', 'Equipment number', '']] },
  'pm-capacity': { title: 'Maintenance capacity', subtitle: 'Planned work hours of open orders per work centre against the capacity of the work centre in the period.',
    path: '/api/pm/w4/capacity', fields: [['from', 'From (YYYY-MM-DD)', today], ['to', 'To (YYYY-MM-DD)', today]] },
  'plm-explosion': { title: 'Bill of material explosion', subtitle: 'The components of a material for a date and quantity, over all levels, with phantoms resolved and item validity applied.',
    path: '/api/plm/w4/explosion', fields: [['material', 'Material', ''], ['plant', 'Plant', '1010'], ['qty', 'Quantity', '1'], ['on', 'Valid on (blank = today)', ''], ['multiLevel', 'All levels (true or false)', 'true']] },
  'plm-where-used-multi': { title: 'Where used (all levels)', subtitle: 'Every bill of material that contains the component, directly or through sub-assemblies.',
    path: '/api/plm/w4/where-used', fields: [['component', 'Component material', '']] },
  'plm-compare': { title: 'Compare two bills of material', subtitle: 'Components added, removed and changed between two bills of material.',
    path: '/api/plm/w4/compare', fields: [['a', 'Bill of material A', ''], ['b', 'Bill of material B', '']] },
  'plm-lead-time': { title: 'Routing lead time', subtitle: 'Set-up, run, queue, wait and move time of a routing for a quantity.',
    path: '/api/plm/w4/lead-time', fields: [['routing', 'Routing number', ''], ['qty', 'Quantity', '1']] },
  'plm-documents': { title: 'Document search by class', subtitle: 'Finds documents by class and characteristic. Documents the user may not see by class are left out.',
    path: '/api/plm/w4/documents', fields: [['classCode', 'Document class', ''], ['characteristic', 'Characteristic', ''], ['value', 'Value', '']] },
  'plm-doc-links': { title: 'Document links', subtitle: 'Which documents are linked to which objects (material, bill of material, routing, equipment).',
    path: '/api/plm/w4/doc-links', fields: [['objectType', 'Object type', ''], ['objectKey', 'Object key', ''], ['document', 'Document', '']] },
  'wm-reconciliation': { title: 'Warehouse and inventory reconciliation', subtitle: 'Stock per bin against the Materials Management stock of the storage location, difference per material. Reading only: nothing is posted.',
    path: '/api/wm/w4/reconciliation', fields: [['plant', 'Plant', '1010'], ['storageLocation', 'Storage location', '0001']] },
  'wm-monitor': { title: 'Warehouse monitor', subtitle: 'Open tasks, stuck tasks, blocked and frozen bins and bin load of a storage location.',
    path: '/api/wm/w4/monitor', fields: [['plant', 'Plant', '1010'], ['storageLocation', 'Storage location', '0001']] },
  'wm-count-due': { title: 'Bins due for counting', subtitle: 'Bins whose last count is older than the interval of their ABC class. Needs the ABC count switch.',
    path: '/api/wm/w4/count-due', fields: [['plant', 'Plant', '1010'], ['storageLocation', 'Storage location', '0001']] },
  'wm-kpis': { title: 'Warehouse key figures', subtitle: 'Tasks confirmed, pick differences and throughput in the period.',
    path: '/api/wm/w4/kpis', fields: [['plant', 'Plant', '1010'], ['storageLocation', 'Storage location', '0001'], ['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
};

// Wave W4 navigation: [path, label, permission, spec key], per module.
export const W4_NAV = {
  pm: [['/pm/kpis', 'Maintenance key figures', 'pm.w4.report', 'pm-kpis'], ['/pm/failure-analysis', 'Failure analysis', 'pm.w4.report', 'pm-failure-analysis'],
    ['/pm/overdue-notifications', 'Overdue notifications', 'pm.w4.report', 'pm-overdue-notifications'], ['/pm/cost-compare', 'Planned against actual cost', 'pm.w4.report', 'pm-cost-compare'],
    ['/pm/where-used', 'Spare part where used', 'pm.w4.whereused', 'pm-where-used'], ['/pm/equipment-search', 'Equipment search', 'pm.w4.search', 'pm-equipment-search'],
    ['/pm/equipment-history', 'Equipment history', 'pm.w4.report', 'pm-equipment-history'], ['/pm/capacity', 'Maintenance capacity', 'pm.w4.capacity', 'pm-capacity']],
  plm: [['/plm/explosion', 'BOM explosion', 'plm.w4.report', 'plm-explosion'], ['/plm/where-used-all', 'Where used (all levels)', 'plm.w4.report', 'plm-where-used-multi'],
    ['/plm/compare', 'Compare BOMs', 'plm.w4.report', 'plm-compare'], ['/plm/lead-time', 'Routing lead time', 'plm.w4.report', 'plm-lead-time'],
    ['/plm/doc-search', 'Document search', 'plm.w4.report', 'plm-documents'], ['/plm/doc-links', 'Document links', 'plm.w4.report', 'plm-doc-links']],
  wm: [['/wm/reconciliation', 'Inventory reconciliation', 'wm.w4.report', 'wm-reconciliation'], ['/wm/monitor', 'Warehouse monitor', 'wm.w4.report', 'wm-monitor'],
    ['/wm/count-due', 'Bins due for counting', 'wm.w4.report', 'wm-count-due'], ['/wm/kpis', 'Warehouse key figures', 'wm.w4.report', 'wm-kpis']],
};
// Document kinds added by the wave (lists use the shared document pages).
export const W4_KIND_NAV = {
  pm: [['/pm/tasklist', 'Task lists', 'pm.tasklist.read'], ['/pm/equipbom', 'Equipment bills of material', 'pm.equipbom.read'], ['/pm/measpoint', 'Measuring points', 'pm.measpoint.read'], ['/pm/measdoc', 'Measurement documents', 'pm.measdoc.read']],
  plm: [['/plm/doclink', 'Document links (records)', 'plm.doclink.read']],
  wm: [['/wm/transfer_req', 'Transfer requirements', 'wm.transfer_req.read'], ['/wm/loading', 'Loading', 'wm.loading.read']],
};
// Wave W4 action pages (see actions.jsx): [path, label, permission, action key].
export const W4_ACTION_NAV = {
  pm: [['/pm/settle-run', 'Settle completed orders', 'pm.w4.settlerun', 'pm-settle-run']],
  plm: [['/plm/bom-copy', 'Copy a BOM', 'plm.w4.bomcopy', 'plm-bom-copy'], ['/plm/bom-mass-replace', 'Replace a component', 'plm.w4.bommass', 'plm-bom-mass-replace']],
};
