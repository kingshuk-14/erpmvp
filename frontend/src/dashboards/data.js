// Dashboard data access: ONLY existing read endpoints, through the same authenticated client as every other screen. Results are cached for a short time and
// per revision (any write elsewhere in the app invalidates), so the Executive view and the Finance view do not fetch the same figure twice.
import { http, qs, api, request } from '../api.js';
import { workflow } from '../docs/docApi.js';

let rev = 0; const cache = new Map();
export const resetDashboardCache = () => { rev += 1; cache.clear(); };
export function cached(key, fn, ttl = 30000) {
  const hit = cache.get(key);
  if (hit && Date.now() - hit.at < ttl) return hit.p;
  const p = fn();
  cache.set(key, { at: Date.now(), p });
  p.catch(() => { if (cache.get(key)?.p === p) cache.delete(key); });
  return p;
}
const get = (key, path) => cached(key, () => http('GET', path));

export const dash = {
  companies: () => cached('companies', () => api.companies()),
  incomeMonth: (company, framework, from, to) => cached(`is|${company}|${framework}|${from}|${to}`, () => api.incomeStatement(company, framework, from, to)),
  balanceSheet: (company, framework, asOf) => cached(`bs|${company}|${framework}|${asOf}`, () => api.balanceSheet(company, framework, asOf)),
  aging: (company, type, asOf) => get(`ag|${company}|${type}|${asOf}`, `/api/finance/aging${qs({ company, type, asOf })}`),
  treasury: (company, asOf, weeks = 8) => get(`tr|${company}|${asOf}|${weeks}`, `/api/finance/treasury/position${qs({ company, asOf, weeks })}`),
  integrity: (company) => cached(`int|${company}`, () => api.integrity(company)),
  reconciliation: (company) => cached(`rec|${company}`, () => api.reconciliation(company)),
  inbox: () => cached('inbox', () => workflow.inbox(), 10000),
  forecast: () => get('crm.fc', '/api/crm/forecast'),
  attainment: (from, to) => get(`crm.att|${from}|${to}`, `/api/crm/forecast/attainment${qs({ from, to })}`),
  sla: () => get('crm.sla', '/api/crm/tickets/sla'),
  docs: (module, kind, params = {}) => get(`docs|${module}|${kind}|${JSON.stringify(params)}`, `/api/${module}/docs/${kind}${qs(params)}`),
  portfolio: (company) => get(`ps.pf|${company ?? ''}`, `/api/ps/portfolio${qs({ company })}`),
  workforce: (company) => get(`hcm.wf|${company}`, `/api/hcm/analytics/workforce${qs({ company })}`),
  labourHours: () => get('hcm.lh', '/api/hcm/labour-hours'),
  contractExpiry: (days = 60) => get(`hcm.ce|${days}`, `/api/hcm/workforce/contract-expiry${qs({ days })}`),
  spend: () => get('src.spend', '/api/src/analytics/spend'),
  reorder: () => get('mm.reorder', '/api/mm/reorder'),
  layouts: () => http('GET', '/api/co/dashboards/layouts'),
  publishLayout: (role, body) => http('POST', `/api/co/dashboards/layouts/${encodeURIComponent(role)}/publish`, body),
  withdrawLayout: (role) => http('POST', `/api/co/dashboards/layouts/${encodeURIComponent(role)}/withdraw`),
  reconPortfolio: (company) => get(`ps.rec|${company ?? ''}`, `/api/ps/ledger-reconciliation${qs({ company })}`),
  reconProject: (n) => http('GET', `/api/ps/projects/${encodeURIComponent(n)}/ledger-reconciliation`),
  budget: (n) => http('GET', `/api/ps/projects/${encodeURIComponent(n)}/budget`),
  wbsActivities: (n, wbs) => http('GET', `/api/ps/projects/${encodeURIComponent(n)}/wbs/${encodeURIComponent(wbs)}/activities`),
};
export { request };
