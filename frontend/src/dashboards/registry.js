// Registry of the management dashboards. `anyOf` = the user needs at least one of these permissions to see the dashboard in menus; every widget still
// checks its own permission (the API enforces it as well). WP-14 role dashboards register here too.
export const DASHBOARDS = [
  { id: 'executive', title: 'Executive overview', path: '/dashboards', icon: 'bars', keywords: 'management kpi board summary', anyOf: ['fi.report.read', 'crm.forecast.read', 'ps.portfolio.read', 'hcm.analytics.read', 'workflow.inbox.read'], description: 'Revenue, cash, receivables and payables, projects, utilisation, pipeline, people and approvals in one view.' },
  { id: 'finance', title: 'Finance dashboard', path: '/dashboards/finance', icon: 'finance', keywords: 'receivables payables cash ledger revenue profit', anyOf: ['fi.report.read', 'fi.open_item.read', 'fi.treasury.read'], description: 'Revenue and profit trend, ageing, cash forecast, ledger health.' },
  { id: 'sales', title: 'Sales and CRM', path: '/dashboards/sales', icon: 'funnel', keywords: 'pipeline opportunities leads forecast quota', anyOf: ['crm.forecast.read', 'crm.opportunity.read'], description: 'Pipeline funnel, forecast by month, quota attainment, leads.' },
  { id: 'projects', title: 'Projects', path: '/dashboards/projects', icon: 'folder', keywords: 'portfolio margin health evm utilisation', anyOf: ['ps.portfolio.read', 'ps.project.read'], description: 'Portfolio health, margin, earned value and billing.' },
  { id: 'hr', title: 'People (HR)', path: '/dashboards/hr', icon: 'users', keywords: 'headcount attrition hires leavers workforce', anyOf: ['hcm.analytics.read', 'hcm.employee.read'], description: 'Headcount, attrition, tenure, contract expiries.' },
  { id: 'procurement', title: 'Procurement', path: '/dashboards/procurement', icon: 'cart', keywords: 'spend vendors purchase orders suppliers', anyOf: ['src.analytics.read', 'mm.po.read', 'mm.stock.read'], description: 'Spend by vendor, purchase orders, stock below reorder point.' },
  // WP-14 role views: four fixed views; the layout of each comes from the server.
  { id: 'role-pmo', title: 'PMO dashboard', path: '/dashboards/role/pmo', icon: 'folder', keywords: 'role pmo portfolio office reconciliation', anyOf: ['ps.portfolio.read'], description: 'Portfolio health, margin, billing and the project-to-ledger reconciliation.' },
  { id: 'role-delivery-head', title: 'Delivery Head dashboard', path: '/dashboards/role/delivery-head', icon: 'users', keywords: 'role delivery head utilisation', anyOf: ['ps.portfolio.read', 'hcm.labour.read'], description: 'Utilisation, headcount and contract expiries.' },
  { id: 'role-pm', title: 'Project Manager dashboard', path: '/dashboards/role/pm', icon: 'folder', keywords: 'role project manager', anyOf: ['ps.project.read'], description: 'Health, margin and billing of your projects.' },
  { id: 'role-finance', title: 'Finance role dashboard', path: '/dashboards/role/finance-role', icon: 'finance', keywords: 'role finance close reconciliation', anyOf: ['fi.report.read'], description: 'Revenue, receivables, payables, cash and the project-to-ledger reconciliation.' },
];
export const canSeeDashboard = (d, can) => d.anyOf.some((p) => can(p));
export const dashboardNav = (can) => [
  ...DASHBOARDS.filter((d) => canSeeDashboard(d, can)).map((d) => [d.path, d.title, null, d.id === 'executive', d.icon]),
];
