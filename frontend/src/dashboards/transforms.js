// Pure transforms from API payloads to what the dashboard widgets draw. MONEY STAYS IN MINOR UNITS here; the chart/tile formatters convert for display.

const pad2 = (n) => String(n).padStart(2, '0');
const lastDay = (y, m) => new Date(Date.UTC(y, m, 0)).getUTCDate();
export const MONTH_NAMES = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/** Fiscal year (its start year) that contains an ISO date, for a company whose year starts in `startMonth`. */
export function fiscalYearFor(iso, startMonth = 4) {
  const y = Number(iso.slice(0, 4)); const m = Number(iso.slice(5, 7));
  return m >= startMonth ? y : y - 1;
}

/** Month ranges from the start of the fiscal year through the month of `today`: [{ from, to, label, id }]. `to` is the real last day of the month. */
export function fiscalMonths(startMonth, today) {
  const fy = fiscalYearFor(today, startMonth);
  const out = [];
  for (let i = 0; i < 12; i += 1) {
    const idx = startMonth - 1 + i; const y = fy + Math.floor(idx / 12); const m = (idx % 12) + 1;
    const id = `${y}-${pad2(m)}`;
    if (id > today.slice(0, 7)) break;
    out.push({ id, from: `${id}-01`, to: `${id}-${pad2(lastDay(y, m))}`, label: `${MONTH_NAMES[m - 1]} ${String(y).slice(2)}` });
  }
  return out;
}

/** Last N calendar months (oldest first) ending at the month of `today`. */
export function lastMonths(n, today) {
  const y = Number(today.slice(0, 4)); const m = Number(today.slice(5, 7));
  return Array.from({ length: n }, (_, k) => {
    const idx = y * 12 + (m - 1) - (n - 1 - k); const yy = Math.floor(idx / 12); const mm = (idx % 12) + 1;
    return { id: `${yy}-${pad2(mm)}`, from: `${yy}-${pad2(mm)}-01`, to: `${yy}-${pad2(mm)}-${pad2(lastDay(yy, mm))}`, label: `${MONTH_NAMES[mm - 1]} ${String(yy).slice(2)}` };
  });
}

/** Cumulative sum, for "year to date" lines. */
export const cumulative = (values) => { let s = 0; return values.map((v) => (s += v ?? 0)); };

/** Month-over-month change of the last two values: { delta (ratio or null), direction }. */
export function lastChange(values) {
  const v = values.filter((x) => Number.isFinite(x));
  if (v.length < 2) return { delta: null, direction: 'flat' };
  const [a, b] = [v[v.length - 2], v[v.length - 1]];
  if (a === 0) return { delta: null, direction: b > 0 ? 'up' : b < 0 ? 'down' : 'flat' };
  const d = (b - a) / Math.abs(a);
  return { delta: d, direction: d > 0.0005 ? 'up' : d < -0.0005 ? 'down' : 'flat' };
}
export const pctText = (r) => (r === null || r === undefined ? '' : `${r > 0 ? '+' : ''}${(r * 100).toFixed(Math.abs(r) < 0.1 ? 1 : 0)}%`);

/** Receivables / payables ageing payload -> chart rows and totals. Overdue = everything except the first ("not due") bucket. */
export function agingSummary(a) {
  if (!a) return null;
  const buckets = a.totalBuckets ?? []; const labels = a.labels ?? [];
  const notDue = buckets[0] ?? 0; const overdue = buckets.slice(1).reduce((s, v) => s + v, 0);
  return { labels, values: buckets, total: a.total ?? notDue + overdue, notDue, overdue, over90: buckets[buckets.length - 1] ?? 0, credits: a.totalCredits ?? 0, partners: (a.rows ?? []).length };
}

/** Treasury payload -> weekly closing-balance series and the lowest projected balance. */
export function cashSeries(t) {
  if (!t) return null;
  const weeks = t.forecast ?? [];
  const closing = weeks.map((w) => w.closing);
  return {
    labels: weeks.map((w) => w.from.slice(5)), closing, inflow: weeks.map((w) => w.inflow), outflow: weeks.map((w) => -w.outflow),
    position: t.cashPosition ?? 0, minimum: t.minimumBalance ?? 0, lowest: closing.length ? Math.min(...closing) : t.cashPosition ?? 0,
    below: weeks.filter((w) => w.belowMinimum).length, hasAccounts: (t.accounts ?? []).length > 0,
  };
}

/** CRM forecast payload -> funnel stages (open pipeline by stage for one currency) and monthly weighted/total series. */
export function pipelineSummary(f, currency) {
  if (!f) return null;
  const pick = (rows) => (rows ?? []).filter((r) => !currency || r.currency === currency);
  const byStage = pick(f.byStage); const byMonth = pick(f.byMonth); const won = pick(f.won);
  return {
    stages: byStage.map((s) => ({ label: s.stage, count: s.count, amount: s.amount, weighted: s.weighted })),
    months: byMonth.map((m) => ({ label: m.month, amount: m.amount, weighted: m.weighted, count: m.count })),
    openAmount: byStage.reduce((s, r) => s + r.amount, 0), weighted: byStage.reduce((s, r) => s + r.weighted, 0), openCount: byStage.reduce((s, r) => s + r.count, 0),
    wonAmount: won.reduce((s, r) => s + r.amount, 0), wonCount: won.reduce((s, r) => s + r.count, 0),
  };
}

/** Sum of the quota/won of the attainment totals for a currency. quota 0 means "no quota configured". */
export function attainmentSummary(a, currency) {
  const t = (a?.totals ?? []).filter((r) => !currency || r.currency === currency);
  const quota = t.reduce((s, r) => s + (r.quota ?? 0), 0); const won = t.reduce((s, r) => s + (r.won ?? 0), 0);
  const byMonth = {};
  (a?.rows ?? []).filter((r) => !currency || r.currency === currency).forEach((r) => { const m = (byMonth[r.month] ??= { quota: 0, won: 0 }); m.quota += r.quota ?? 0; m.won += r.won ?? 0; });
  return { quota, won, configured: quota > 0, attainment: quota > 0 ? won / quota : null, byMonth };
}

/** Project portfolio rows -> tidy rows with margin (contract value less estimate at completion, in % of contract value) and health counts. */
export function projectRows(p, currency) {
  const rows = (p?.rows ?? []).filter((r) => !currency || r.currency === currency).map((r) => {
    const margin = r.contractValue > 0 && r.eac !== null && r.eac !== undefined ? (r.contractValue - r.eac) / r.contractValue : null;
    return { ...r, margin, marginAmount: r.contractValue > 0 && r.eac != null ? r.contractValue - r.eac : null };
  });
  const health = { GREEN: 0, AMBER: 0, RED: 0, OTHER: 0 };
  rows.forEach((r) => { health[health[r.health] !== undefined ? r.health : 'OTHER'] += 1; });
  const sum = (k) => rows.reduce((s, r) => s + (r[k] ?? 0), 0);
  const cv = sum('contractValue'); const eac = rows.reduce((s, r) => s + (r.contractValue > 0 ? r.eac ?? 0 : 0), 0);
  return { rows, health, count: rows.length, contractValue: cv, invoiced: sum('invoiced'), bac: sum('bac'), acwp: sum('acwp'), bcwp: sum('bcwp'), bcws: sum('bcws'), margin: cv > 0 ? (cv - eac) / cv : null };
}

/** Utilisation: booked hours in [from,to] over capacity (working days x hours per day x people). Hours arrive as milli-hours. */
export function workingDays(from, to) {
  let n = 0; const a = new Date(`${from}T00:00:00Z`); const b = new Date(`${to}T00:00:00Z`);
  for (let d = a; d <= b; d = new Date(d.getTime() + 86400000)) { const w = d.getUTCDay(); if (w !== 0 && w !== 6) n += 1; }
  return n;
}
export function utilisation(entries, headcount, from, to, hoursPerDay = 8) {
  const rows = (entries ?? []).filter((e) => e.date >= from && e.date <= to);
  const hours = rows.reduce((s, e) => s + e.hoursMilli / 1000, 0);
  const capacity = headcount * hoursPerDay * workingDays(from, to);
  return { hours, capacity, ratio: capacity > 0 ? hours / capacity : null, people: new Set(rows.map((e) => e.employee)).size };
}

/** Workforce payload -> headline numbers. */
export function workforceSummary(w) {
  if (!w) return null;
  const att = Number(w.attritionPct);
  return {
    headcount: w.headcount, ago: w.headcountAYearAgo, hires: w.hiresLast12Months, leavers: w.leaversLast12Months, attrition: Number.isFinite(att) ? att : null,
    byType: (w.byEmploymentType ?? []).map((r) => ({ label: r.employmentType, value: r.headcount })), byCost: (w.byCostCentre ?? []).map((r) => ({ label: r.costCentre, value: r.headcount })),
    tenure: (w.tenure ?? []).map((r) => ({ label: r.band, value: r.headcount })), managers: w.managers, span: w.averageSpanOfControl,
  };
}

/** Spend payload -> top vendors (by ordered value) with an "Other" bucket. */
export function topVendors(spend, n = 6) {
  const rows = [...(spend?.byVendor ?? [])].sort((a, b) => b.ordered - a.ordered);
  const top = rows.slice(0, n); const rest = rows.slice(n);
  return [...top.map((r) => ({ label: r.vendor, ordered: r.ordered, invoiced: r.invoiced })), ...(rest.length ? [{ label: 'Other', ordered: rest.reduce((s, r) => s + r.ordered, 0), invoiced: rest.reduce((s, r) => s + r.invoiced, 0) }] : [])];
}

/** Count of documents by status, in a stable order. */
export function countBy(docs, key = (d) => d.status) {
  const m = new Map(); (docs ?? []).forEach((d) => m.set(key(d), (m.get(key(d)) ?? 0) + 1));
  return [...m.entries()].map(([label, value]) => ({ label, value })).sort((a, b) => b.value - a.value);
}
