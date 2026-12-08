// Micro-KPIs shown on launchpad module tiles. Read-only calls to existing endpoints (cached, shared with the dashboards); a tile without permission shows no figure.
import { dash } from '../dashboards/data.js';
import { agingSummary, fiscalMonths, pipelineSummary, projectRows, workforceSummary } from '../dashboards/transforms.js';
import { formatMoneyShort } from '../charts/chartMath.js';
import { todayISO } from '../modules/finance/dates.js';

const money = (v, currency) => formatMoneyShort(v, { currency });

/** module id -> { perm, load(me) -> { value, label, spark?, tone? } } */
export const LAUNCH_KPIS = {
  fi: { perm: 'fi.report.read', async load() {
    const co = (await dash.companies())[0]; if (!co) return null;
    const months = fiscalMonths(co.fyStartMonth ?? 4, todayISO());
    const rows = await Promise.all(months.map((m) => dash.incomeMonth(co.code, 'IND_AS', m.from, m.to)));
    const rev = rows.map((r) => r.values?.REV_OPS ?? 0);
    return { value: money(rev.reduce((s, v) => s + v, 0), co.localCurrency), label: `Revenue YTD (${co.code})`, spark: rev };
  } },
  crm: { perm: 'crm.forecast.read', async load() {
    const co = (await dash.companies())[0]; const p = pipelineSummary(await dash.forecast(), co?.localCurrency ?? 'INR');
    return { value: money(p.weighted, co?.localCurrency ?? 'INR'), label: `Weighted pipeline, ${p.openCount} open` };
  } },
  ps: { perm: 'ps.portfolio.read', async load() {
    const co = (await dash.companies())[0]; const p = projectRows(await dash.portfolio(co?.code), co?.localCurrency);
    return { value: String(p.count), label: `Projects, ${p.health.RED} red`, tone: p.health.RED ? 'error' : undefined };
  } },
  hcm: { perm: 'hcm.analytics.read', async load() {
    const co = (await dash.companies())[0]; if (!co) return null; const w = workforceSummary(await dash.workforce(co.code));
    return { value: String(w.headcount), label: 'Headcount' };
  } },
  mm: { perm: 'mm.stock.read', async load() { const r = await dash.reorder(); return { value: String(r.length), label: 'Below reorder point', tone: r.length ? 'warning' : undefined }; } },
  src: { perm: 'src.analytics.read', async load() { const s = await dash.spend(); return { value: money(s.totalOrdered ?? 0, s.currencies?.[0] ?? 'INR'), label: 'Ordered, last 12 months' }; } },
};
export const AR_KPI = async () => { const co = (await dash.companies())[0]; return agingSummary(await dash.aging(co.code, 'AR', todayISO())); };

/** Launchpad groups: a module belongs to the first group that lists its id; unknown ids go to "Other". */
export const MODULE_GROUPS = [
  ['Finance and controlling', ['fi', 'co']],
  ['Sales and service', ['crm', 'sd']],
  ['Procurement and supply chain', ['src', 'mm', 'wm', 'ewm', 'tm']],
  ['Operations and projects', ['ps', 'pp', 'qm', 'pm', 'plm']],
  ['People', ['hcm']],
  ['Portals and mobile', ['src-portal', 'mobile']],
];
export function groupModules(mods) {
  const used = new Set(); const out = [];
  MODULE_GROUPS.forEach(([name, ids]) => { const items = ids.map((id) => mods.find((m) => m.id === id)).filter(Boolean); items.forEach((m) => used.add(m.id)); if (items.length) out.push({ name, items }); });
  const rest = mods.filter((m) => !used.has(m.id)); if (rest.length) out.push({ name: 'Other', items: rest });
  return out;
}
