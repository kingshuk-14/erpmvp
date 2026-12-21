// Gap wave 4 Production Planning and Quality Management read-only report pages: one spec each, rendered by the generic A1Report page (modules/a1/A1Reports.jsx).
const today = () => new Date().toISOString().slice(0, 10);
const monthStart = () => today().slice(0, 8) + '01';

export const W4Q_SPECS = {
  'qm-defect-pareto': { title: 'Defects by class and code (Pareto)', subtitle: 'Recorded defects counted by defect class and code, largest first, with the cumulative share. Cancelled defects are left out. Needs qm.defect.enabled for defects to exist.',
    path: '/api/qm/w4/defects/pareto', fields: [['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today], ['material', 'Product (blank = all)', ''], ['supplier', 'Supplier (blank = all)', ''], ['defectClass', 'Defect class (blank = all)', '']] },
  'qm-characteristic-history': { title: 'Characteristic history and capability', subtitle: 'Measured values of one characteristic of one product over time with mean, spread and the capability indices Cp and Cpk, from the recorded results. Read only.',
    path: '/api/qm/w4/characteristics/history', fields: [['material', 'Product', ''], ['characteristic', 'Characteristic', ''], ['supplier', 'Supplier (blank = all)', ''], ['from', 'From (YYYY-MM-DD)', ''], ['to', 'To (YYYY-MM-DD)', '']] },
  'qm-batch-status': { title: 'Batch quality status and history', subtitle: 'The inspection lots, usage decisions and non-conformances of one batch. A batch is blocked while any of its lots is open or rejected.',
    path: '/api/qm/w4/batches/:batch', fields: [['batch', 'Batch number', ''], ['material', 'Product (blank = any)', '']] },
  'qm-mastchar-where-used': { title: 'Where a master characteristic is used', subtitle: 'The inspection plans that take a master inspection characteristic into their lines, so a change can be judged before it is made.',
    path: '/api/qm/w4/mastchar/:code/where-used', fields: [['code', 'Master characteristic code', '']] },
};

export const W4P_SPECS = {
  'pp-stock-requirements': { title: 'Stock and requirements list', subtitle: 'Stock, planned and production order receipts and the requirements of one product in one plant in date order, with the running available quantity and the lines that fall short or arrive late.',
    path: '/api/pp/w4/stock-requirements', fields: [['material', 'Product', ''], ['plant', 'Plant', '1010']] },
  'pp-schedule-adherence': { title: 'Schedule adherence', subtitle: 'Production orders finished on or before their due date against those late, and the open orders already past due.',
    path: '/api/pp/w4/schedule-adherence', fields: [['plant', 'Plant (blank = all)', '']] },
};
