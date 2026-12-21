// Role dashboards (WP-14): the four fixed views and how a layout (built-in default or published) becomes a list of widgets. Pure functions, unit-tested.
export const ROLE_VIEWS = [
  { code: 'PMO', slug: 'pmo', title: 'PMO', anyOf: ['ps.portfolio.read'], icon: 'folder', keywords: 'portfolio programme office projects margin reconciliation' },
  { code: 'DELIVERY_HEAD', slug: 'delivery-head', title: 'Delivery Head', anyOf: ['ps.portfolio.read', 'hcm.labour.read'], icon: 'users', keywords: 'delivery utilisation headcount contracts' },
  { code: 'PM', slug: 'pm', title: 'Project Manager', anyOf: ['ps.project.read'], icon: 'folder', keywords: 'project manager health margin billing' },
  { code: 'FINANCE', slug: 'finance-role', title: 'Finance (role view)', anyOf: ['fi.report.read'], icon: 'finance', keywords: 'finance revenue receivables reconciliation close' },
];
export const roleBySlug = (slug) => ROLE_VIEWS.find((r) => r.slug === slug) ?? null;
/** Widgets of a role: the layout's ids that the front end knows; an unknown id is skipped. */
export function widgetsFor(layouts, code, library) {
  const role = (layouts?.roles ?? []).find((r) => r.role === code);
  return (role?.widgets ?? []).map((id) => library[id]).filter(Boolean);
}
export const layoutSource = (layouts, code) => (layouts?.roles ?? []).find((r) => r.role === code)?.source ?? 'DEFAULT';
/** Drill-down path: portfolio -> project -> WBS -> activity. */
export const drillPath = (project, wbs) => (project ? (wbs ? `/dashboards/drill/${encodeURIComponent(project)}/${encodeURIComponent(wbs)}` : `/dashboards/drill/${encodeURIComponent(project)}`) : '/dashboards/drill');
/** WBS rows (flat, with parent codes) to an indented list in tree order. */
export function wbsTree(rows) {
  const by = new Map(); (rows ?? []).forEach((r) => { const p = r.parent || ''; if (!by.has(p)) by.set(p, []); by.get(p).push(r); });
  const out = []; const walk = (p, depth) => (by.get(p) ?? []).forEach((r) => { out.push({ ...r, depth }); walk(r.wbs, depth + 1); });
  walk('', 0);
  return out;
}
