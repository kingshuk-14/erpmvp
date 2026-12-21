import { useNavigate } from 'react-router-dom';
import { BarChart, BulletChart, Donut, Funnel, Gauge, LineChart, formatMoneyFull, formatMoneyShort, formatPct } from '../charts/index.js';
import DataTable from '../components/DataTable.jsx';
import { NotConfigured } from '../components/States.jsx';
import { StatusChip } from '../components/Kpi.jsx';
import { Link } from 'react-router-dom';
import { dash } from './data.js';
import { FRAMEWORKS } from '../modules/finance/frameworks.js';
import {
  agingSummary, attainmentSummary, cashSeries, countBy, cumulative, lastChange, lastMonths, pctText, pipelineSummary, projectRows, topVendors, utilisation, workforceSummary,
} from './transforms.js';

// Widget library. Each entry follows the contract documented in framework.jsx. Money is minor units everywhere; formatMoneyShort / formatMoneyFull convert for display.
const REV = FRAMEWORKS.IND_AS.revenueId;
const mo = (ctx) => ({ currency: ctx.currency });
const short = (v, ctx) => formatMoneyShort(v, mo(ctx));
const dir = (d) => d.direction;

/** Monthly revenue and profit of the fiscal year so far (one income statement call per month, cached). */
async function monthly(ctx) {
  const rows = await Promise.all(ctx.months.map((m) => dash.incomeMonth(ctx.company, ctx.framework, m.from, m.to)));
  return { labels: ctx.months.map((m) => m.label), revenue: rows.map((r) => r.values?.[REV] ?? 0), profit: rows.map((r) => r.profit ?? 0) };
}
async function targetByMonth(ctx) {
  if (!ctx.can('crm.forecast.read')) return null;
  try { return attainmentSummary(await dash.attainment(ctx.from, ctx.to), ctx.currency); } catch { return null; }
}
const QUOTA_NC = 'No sales quota is configured, so there is no revenue target to compare with. Set monthly quotas in CRM, Pipeline forecast.';

/** Overdue/not-due ageing as bars; clicking a bar opens the ageing report. */
function AgingChart({ data, ctx, type }) {
  const nav = useNavigate();
  const s = agingSummary(data);
  return (
    <>
      <BarChart title={`${type === 'AR' ? 'Receivables' : 'Payables'} ageing`} labels={s.labels} series={[{ key: 'amt', label: type === 'AR' ? 'Receivable' : 'Payable', values: s.values, color: type === 'AR' ? 'var(--series-1)' : 'var(--series-2)' }]}
        kind="money" money={mo(ctx)} height={220} onSelect={() => nav(type === 'AR' ? '/finance/ageing/ar' : '/finance/ageing/ap')} />
      <p className="small muted">Total {formatMoneyFull(s.total, mo(ctx))}, of which overdue {formatMoneyFull(s.overdue, mo(ctx))} ({s.notDue + s.overdue ? formatPct(s.overdue / (s.notDue + s.overdue)) : '0%'} of open debits). {s.partners} {s.partners === 1 ? 'partner' : 'partners'}.</p>
    </>
  );
}
function PipelineFunnel({ data, ctx }) {
  const nav = useNavigate(); const p = pipelineSummary(data, ctx.currency);
  return <Funnel title="Open pipeline by stage" stages={p.stages.map((s) => ({ label: s.label, value: s.amount }))} kind="money" money={mo(ctx)} onSelect={() => nav('/crm/opportunity')} />;
}
function ProjectTable({ rows, ctx }) {
  return (
    <DataTable label="Project portfolio" paginated={rows.length > 8} pageSize={8} chooser={false} to={(r) => `/ps/project/${encodeURIComponent(r.project)}`} rows={rows} rowKey={(r) => r.project} empty="No projects."
      columns={[
        { key: 'project', header: 'Project', mono: true },
        { key: 'name', header: 'Name' },
        { key: 'health', header: 'Health', render: (r) => <StatusChip tone={r.health === 'GREEN' ? 'success' : r.health === 'AMBER' ? 'warning' : r.health === 'RED' ? 'error' : 'neutral'}>{r.health ?? 'n/a'}</StatusChip> },
        { key: 'contractValue', header: 'Contract', align: 'right', render: (r) => short(r.contractValue, ctx) },
        { key: 'invoiced', header: 'Invoiced', align: 'right', render: (r) => short(r.invoiced, ctx) },
        { key: 'eac', header: 'EAC', align: 'right', render: (r) => short(r.eac, ctx) },
        { key: 'margin', header: 'Margin', align: 'right', accessor: (r) => r.margin, render: (r) => (r.margin === null ? '–' : formatPct(r.margin, { decimals: 0 })) },
        { key: 'cpi', header: 'CPI', align: 'right', render: (r) => r.cpi ?? '–' },
        { key: 'spi', header: 'SPI', align: 'right', render: (r) => r.spi ?? '–' },
      ]} />
  );
}

export const W = {
  // ---------------------------------------------------------------- KPI tiles
  kpiRevenue: { id: 'kpiRevenue', kind: 'kpi', title: 'Revenue, year to date', perm: 'fi.report.read', to: '/finance/statements', load: monthly,
    tile: (d, ctx) => { const c = lastChange(d.revenue.length > 2 ? d.revenue.slice(0, -1) : d.revenue); return { value: short(d.revenue.reduce((s, v) => s + v, 0), ctx), spark: d.revenue, delta: c.delta === null ? undefined : `${pctText(c.delta)} last full month vs prior`, direction: dir(c), good: 'up', to: '/finance/statements', hint: `${d.labels.length} month${d.labels.length === 1 ? '' : 's'}` }; } },
  kpiProfit: { id: 'kpiProfit', kind: 'kpi', title: 'Profit, year to date', perm: 'fi.report.read', to: '/finance/statements', load: monthly,
    tile: (d, ctx) => { const t = d.profit.reduce((s, v) => s + v, 0); return { value: short(t, ctx), spark: cumulative(d.profit), tone: t < 0 ? 'error' : undefined, to: '/finance/statements', hint: t < 0 ? 'Loss' : 'Profit' }; } },
  kpiReceivables: { id: 'kpiReceivables', kind: 'kpi', title: 'Receivables', perm: 'fi.open_item.read', to: '/finance/ageing/ar', load: (ctx) => dash.aging(ctx.company, 'AR', ctx.asOf),
    tile: (d, ctx) => { const s = agingSummary(d); return { value: short(s.total, ctx), hint: `${short(s.overdue, ctx)} overdue`, tone: s.over90 > 0 ? 'warning' : undefined, to: '/finance/ageing/ar' }; } },
  kpiPayables: { id: 'kpiPayables', kind: 'kpi', title: 'Payables', perm: 'fi.open_item.read', to: '/finance/ageing/ap', load: (ctx) => dash.aging(ctx.company, 'AP', ctx.asOf),
    tile: (d, ctx) => { const s = agingSummary(d); return { value: short(s.total, ctx), hint: `${short(s.overdue, ctx)} overdue`, tone: s.overdue > 0 ? 'warning' : undefined, to: '/finance/ageing/ap' }; } },
  kpiCash: { id: 'kpiCash', kind: 'kpi', title: 'Cash position', perm: 'fi.report.read', to: '/finance/treasury',
    load: async (ctx) => ({ bs: await dash.balanceSheet(ctx.company, ctx.framework, ctx.asOf), tr: ctx.can('fi.treasury.read') ? await dash.treasury(ctx.company, ctx.asOf).catch(() => null) : null }),
    tile: (d, ctx) => { const fw = FRAMEWORKS[ctx.framework]; const ledger = d.bs.assets.concat(d.bs.equityLiab).flatMap((b) => b.lines).find((l) => l.key === fw.cashKey)?.amount ?? 0; const c = cashSeries(d.tr);
      return c?.hasAccounts ? { value: short(c.position, ctx), spark: c.closing, hint: c.below ? `${c.below} week(s) below minimum` : 'treasury accounts', to: '/finance/treasury', tone: c.below ? 'warning' : undefined }
        : { value: short(ledger, ctx), hint: 'ledger cash (no treasury accounts configured)', to: '/finance/treasury' }; } },
  kpiPipeline: { id: 'kpiPipeline', kind: 'kpi', title: 'Weighted pipeline', perm: 'crm.forecast.read', to: '/crm/forecast', load: () => dash.forecast(),
    tile: (d, ctx) => { const p = pipelineSummary(d, ctx.currency); return { value: short(p.weighted, ctx), hint: `${p.openCount} open · ${short(p.openAmount, ctx)} unweighted`, to: '/crm/forecast' }; } },
  kpiApprovals: { id: 'kpiApprovals', kind: 'kpi', title: 'Open approvals', perm: 'workflow.inbox.read', to: '/approvals', load: () => dash.inbox(),
    tile: (d) => ({ value: String(d.length), hint: d.length ? 'waiting for you' : 'nothing waiting', tone: d.length ? 'warning' : 'success', to: '/approvals' }) },
  kpiProjects: { id: 'kpiProjects', kind: 'kpi', title: 'Active projects', perm: 'ps.portfolio.read', to: '/ps/portfolio', load: (ctx) => dash.portfolio(ctx.company),
    tile: (d, ctx) => { const p = projectRows(d, ctx.currency); return { value: String(p.count), hint: `${p.health.RED} red · ${p.health.AMBER} amber · ${p.health.GREEN} green`, tone: p.health.RED ? 'error' : p.health.AMBER ? 'warning' : undefined, to: '/ps/portfolio' }; } },
  kpiMargin: { id: 'kpiMargin', kind: 'kpi', title: 'Portfolio margin (at completion)', perm: 'ps.portfolio.read', to: '/ps/portfolio', load: (ctx) => dash.portfolio(ctx.company),
    notConfigured: (d, ctx) => (projectRows(d, ctx.currency).margin === null ? 'No project has a contract value and an estimate at completion yet.' : null),
    tile: (d, ctx) => { const p = projectRows(d, ctx.currency); return { value: formatPct(p.margin), hint: `${short(p.contractValue, ctx)} contract value`, to: '/ps/portfolio' }; } },
  kpiHeadcount: { id: 'kpiHeadcount', kind: 'kpi', title: 'Headcount', perm: 'hcm.analytics.read', to: '/hcm/employee', load: (ctx) => dash.workforce(ctx.company),
    tile: (d) => { const w = workforceSummary(d); const diff = w.headcount - (w.ago ?? w.headcount); return { value: String(w.headcount), delta: w.ago === undefined ? undefined : `${diff > 0 ? '+' : ''}${diff} vs a year ago`, direction: diff > 0 ? 'up' : diff < 0 ? 'down' : 'flat', good: 'up', hint: `${w.hires} hired, ${w.leavers} left (12 months)`, to: '/hcm/employee' }; } },
  kpiAttrition: { id: 'kpiAttrition', kind: 'kpi', title: 'Attrition (12 months)', perm: 'hcm.analytics.read', to: '/hcm/employee', load: (ctx) => dash.workforce(ctx.company),
    tile: (d) => { const w = workforceSummary(d); return { value: w.attrition === null ? '–' : `${w.attrition}%`, hint: `${w.leavers} leaver${w.leavers === 1 ? '' : 's'}`, to: '/hcm/employee' }; } },
  kpiUtilisation: { id: 'kpiUtilisation', kind: 'kpi', title: 'Utilisation, last 30 days', perm: 'hcm.labour.read', to: '/hcm/timesheet',
    load: async (ctx) => ({ lh: await dash.labourHours(), wf: ctx.can('hcm.analytics.read') ? await dash.workforce(ctx.company).catch(() => null) : null }),
    notConfigured: (d) => (!d.wf ? 'Needs the workforce headcount (hcm.analytics.read) as the capacity base.' : null),
    tile: (d, ctx) => { const to = ctx.today; const from = new Date(Date.parse(`${to}T00:00:00Z`) - 29 * 86400000).toISOString().slice(0, 10); const u = utilisation(d.lh, d.wf.headcount, from, to); return { value: u.ratio === null ? '–' : formatPct(u.ratio), hint: `${Math.round(u.hours)} h booked of ${Math.round(u.capacity)} h`, to: '/hcm/timesheet' }; } },

  // ---------------------------------------------------------------- charts and tables
  revenueTrend: { id: 'revenueTrend', kind: 'card', title: 'Revenue and profit by month', span: 3, perm: 'fi.report.read', to: '/finance/statements', toLabel: 'Statements',
    load: async (ctx) => ({ m: await monthly(ctx), t: await targetByMonth(ctx) }),
    isEmpty: (d) => d.m.revenue.every((v) => v === 0) && d.m.profit.every((v) => v === 0), emptyText: 'No revenue or profit has been posted in this financial year.',
    render: (d, ctx) => {
      const keys = ctx.months.map((m) => m.id); const target = d.t?.configured ? keys.map((k) => d.t.byMonth[k]?.quota ?? 0) : null;
      return (
        <>
          <LineChart title="Revenue and profit by month" labels={d.m.labels} series={[{ key: 'rev', label: 'Revenue', values: d.m.revenue, area: true }, { key: 'pro', label: 'Profit', values: d.m.profit }, ...(target ? [{ key: 'tgt', label: 'Target (sales quota)', values: target, dashed: true }] : [])]} kind="money" money={mo(ctx)} height={260} />
          {!target && <NotConfigured compact title="Revenue target not configured">{QUOTA_NC}</NotConfigured>}
        </>
      );
    } },
  financialPosition: { id: 'financialPosition', kind: 'card', title: 'Financial position', span: 1, perm: 'fi.report.read', to: '/finance/statements', toLabel: 'Balance sheet',
    load: (ctx) => dash.balanceSheet(ctx.company, ctx.framework, ctx.asOf),
    render: (bs, ctx) => {
      const fw = FRAMEWORKS[ctx.framework]; const lines = bs.assets.concat(bs.equityLiab).flatMap((b) => b.lines); const v = (k) => lines.find((l) => l.key === k)?.amount ?? 0;
      return <BarChart title="Financial position" orientation="horizontal" labels={['Cash', 'Receivables', 'Payables']} series={[{ key: 'v', label: 'Balance', values: [v(fw.cashKey), v(fw.receivablesKey), v(fw.payablesKey)] }]} kind="money" money={mo(ctx)} height={200} />;
    } },
  agingAR: { id: 'agingAR', kind: 'card', title: 'Receivables ageing', span: 2, perm: 'fi.open_item.read', to: '/finance/ageing/ar', toLabel: 'Ageing report', load: (ctx) => dash.aging(ctx.company, 'AR', ctx.asOf),
    isEmpty: (d) => !d.total && !d.totalCredits, emptyText: 'There are no open customer items.', render: (d, ctx) => <AgingChart data={d} ctx={ctx} type="AR" /> },
  agingAP: { id: 'agingAP', kind: 'card', title: 'Payables due', span: 2, perm: 'fi.open_item.read', to: '/finance/ageing/ap', toLabel: 'Ageing report', load: (ctx) => dash.aging(ctx.company, 'AP', ctx.asOf),
    isEmpty: (d) => !d.total && !d.totalCredits, emptyText: 'There are no open vendor items.', render: (d, ctx) => <AgingChart data={d} ctx={ctx} type="AP" /> },
  cashForecast: { id: 'cashForecast', kind: 'card', title: 'Cash forecast, next 8 weeks', span: 2, perm: 'fi.treasury.read', to: '/finance/treasury', toLabel: 'Treasury',
    load: (ctx) => dash.treasury(ctx.company, ctx.asOf),
    isEmpty: (d) => !(d.forecast ?? []).length,
    render: (d, ctx) => {
      const c = cashSeries(d);
      return (
        <>
          <LineChart title="Projected closing cash by week" labels={c.labels} series={[{ key: 'cl', label: 'Closing balance', values: c.closing, area: true }, ...(c.minimum > 0 ? [{ key: 'min', label: 'Minimum balance', values: c.closing.map(() => c.minimum), dashed: true }] : [])]} kind="money" money={mo(ctx)} height={220} />
          <p className="small muted">Lowest projected balance {formatMoneyFull(c.lowest, mo(ctx))}{c.below ? `; below the minimum in ${c.below} week(s)` : ''}.{!c.hasAccounts && ' No treasury bank accounts are configured; the forecast covers open customer and vendor items only.'}</p>
        </>
      );
    } },
  pipelineFunnel: { id: 'pipelineFunnel', kind: 'card', title: 'Pipeline funnel', span: 2, perm: 'crm.forecast.read', to: '/crm/forecast', toLabel: 'Forecast', load: () => dash.forecast(),
    isEmpty: (d, ctx) => pipelineSummary(d, ctx.currency).stages.length === 0, emptyText: 'No open opportunities.', render: (d, ctx) => <PipelineFunnel data={d} ctx={ctx} /> },
  forecastMonths: { id: 'forecastMonths', kind: 'card', title: 'Pipeline by expected close month', span: 2, perm: 'crm.forecast.read', to: '/crm/forecast', toLabel: 'Forecast', load: () => dash.forecast(),
    isEmpty: (d, ctx) => pipelineSummary(d, ctx.currency).months.length === 0, emptyText: 'No open opportunities have an expected close date.',
    render: (d, ctx) => { const p = pipelineSummary(d, ctx.currency); return <BarChart title="Pipeline by expected close month" labels={p.months.map((m) => m.label)} series={[{ key: 'a', label: 'Total value', values: p.months.map((m) => m.amount) }, { key: 'w', label: 'Weighted', values: p.months.map((m) => m.weighted) }]} kind="money" money={mo(ctx)} height={240} />; } },
  quota: { id: 'quota', kind: 'card', title: 'Quota attainment', span: 1, perm: 'crm.forecast.read', to: '/crm/forecast', toLabel: 'Forecast', load: (ctx) => dash.attainment(ctx.from, ctx.to),
    notConfigured: (d, ctx) => (attainmentSummary(d, ctx.currency).configured ? null : `${QUOTA_NC} Won so far this year: ${formatMoneyFull(attainmentSummary(d, ctx.currency).won, mo(ctx))}.`),
    render: (d, ctx) => { const a = attainmentSummary(d, ctx.currency); return (<><Gauge label="Won against quota" value={Math.round((a.attainment ?? 0) * 100)} min={0} max={120} bands={[{ to: 60, tone: 'error' }, { to: 90, tone: 'warning' }, { to: 120, tone: 'success' }]} kind="pct" hint={`${short(a.won, ctx)} of ${short(a.quota, ctx)}`} /></>); } },
  leadsByStatus: { id: 'leadsByStatus', kind: 'card', title: 'Leads by status', span: 1, perm: 'crm.lead.read', to: '/crm/lead', toLabel: 'Leads', load: () => dash.docs('crm', 'LEAD'),
    isEmpty: (d) => d.length === 0, emptyText: 'No leads.', render: (d) => <Donut title="Leads by status" items={countBy(d)} height={180} size={180} /> },
  projectHealth: { id: 'projectHealth', kind: 'card', title: 'Project health', span: 1, perm: 'ps.portfolio.read', to: '/ps/portfolio', toLabel: 'Portfolio', load: (ctx) => dash.portfolio(ctx.company),
    isEmpty: (d, ctx) => projectRows(d, ctx.currency).count === 0, emptyText: 'No projects.',
    render: (d, ctx) => { const h = projectRows(d, ctx.currency).health; return <Donut title="Projects by health" size={180} items={[{ label: 'Green', value: h.GREEN, color: 'var(--series-6)' }, { label: 'Amber', value: h.AMBER, color: 'var(--series-4)' }, { label: 'Red', value: h.RED, color: 'var(--series-8)' }, ...(h.OTHER ? [{ label: 'Not rated', value: h.OTHER, color: 'var(--series-neutral)' }] : [])].filter((i) => i.value > 0)} center={{ value: String(projectRows(d, ctx.currency).count), label: 'projects' }} />; } },
  projectMargin: { id: 'projectMargin', kind: 'card', title: 'Projects: margin and health', span: 3, perm: 'ps.portfolio.read', to: '/ps/portfolio', toLabel: 'Portfolio', load: (ctx) => dash.portfolio(ctx.company),
    isEmpty: (d, ctx) => projectRows(d, ctx.currency).count === 0, emptyText: 'No projects in this company.', render: (d, ctx) => <ProjectTable rows={projectRows(d, ctx.currency).rows} ctx={ctx} /> },
  projectBilling: { id: 'projectBilling', kind: 'card', title: 'Contract value, cost and billing', span: 1, perm: 'ps.portfolio.read', to: '/ps/billplan', toLabel: 'Billing plans', load: (ctx) => dash.portfolio(ctx.company),
    isEmpty: (d, ctx) => projectRows(d, ctx.currency).count === 0, emptyText: 'No projects.',
    render: (d, ctx) => { const p = projectRows(d, ctx.currency); return <BarChart title="Portfolio money" orientation="horizontal" labels={['Contract value', 'Invoiced', 'Actual cost', 'Earned value']} series={[{ key: 'v', label: 'Amount', values: [p.contractValue, p.invoiced, p.acwp, p.bcwp] }]} kind="money" money={mo(ctx)} height={220} />; } },
  utilisationGauge: { id: 'utilisationGauge', kind: 'card', title: 'Utilisation', span: 1, perm: 'hcm.labour.read', to: '/hcm/timesheet', toLabel: 'Timesheets',
    load: async (ctx) => ({ lh: await dash.labourHours(), wf: ctx.can('hcm.analytics.read') ? await dash.workforce(ctx.company).catch(() => null) : null }),
    notConfigured: (d) => (!d.wf ? 'Capacity needs the workforce headcount (permission hcm.analytics.read).' : null),
    render: (d, ctx) => { const to = ctx.today; const from = new Date(Date.parse(`${to}T00:00:00Z`) - 29 * 86400000).toISOString().slice(0, 10); const u = utilisation(d.lh, d.wf.headcount, from, to);
      return <Gauge label="Approved hours / capacity, 30 days" value={u.ratio === null ? null : Math.round(u.ratio * 100)} min={0} max={120} bands={[{ to: 50, tone: 'error' }, { to: 70, tone: 'warning' }, { to: 120, tone: 'success' }]} kind="pct" hint="Capacity assumes 8 h per weekday for every employee (assumption)." />; } },
  headcountSplit: { id: 'headcountSplit', kind: 'card', title: 'Headcount by cost centre', span: 1, perm: 'hcm.analytics.read', to: '/hcm/employee', toLabel: 'Employees', load: (ctx) => dash.workforce(ctx.company),
    isEmpty: (d) => !d.headcount, emptyText: 'No employees.', render: (d) => { const w = workforceSummary(d); return <Donut title="Headcount by cost centre" items={w.byCost} size={180} center={{ value: String(w.headcount), label: 'people' }} />; } },
  headcountMove: { id: 'headcountMove', kind: 'card', title: 'Headcount, hires and leavers', span: 1, perm: 'hcm.analytics.read', to: '/hcm/employee', toLabel: 'Employees', load: (ctx) => dash.workforce(ctx.company),
    render: (d) => { const w = workforceSummary(d); return <BarChart title="Headcount, hires and leavers" labels={['A year ago', 'Today', 'Hired (12 m)', 'Left (12 m)']} series={[{ key: 'n', label: 'People', values: [w.ago ?? 0, w.headcount, w.hires ?? 0, w.leavers ?? 0] }]} kind="count" height={220} />; } },
  tenure: { id: 'tenure', kind: 'card', title: 'Tenure', span: 1, perm: 'hcm.analytics.read', to: '/hcm/employee', toLabel: 'Employees', load: (ctx) => dash.workforce(ctx.company),
    isEmpty: (d) => !d.headcount, render: (d) => { const w = workforceSummary(d); return <BarChart title="Tenure bands" orientation="horizontal" labels={w.tenure.map((t) => t.label)} series={[{ key: 'n', label: 'People', values: w.tenure.map((t) => t.value) }]} kind="count" height={200} />; } },
  contractExpiry: { id: 'contractExpiry', kind: 'card', title: 'Contracts ending in 60 days', span: 2, perm: 'hcm.workforce.read', to: '/hcm/employee', toLabel: 'Employees', load: () => dash.contractExpiry(60),
    isEmpty: (d) => d.length === 0, emptyTitle: 'None ending', emptyText: 'No employee contract ends in the next 60 days.',
    render: (d) => <DataTable label="Contracts ending" rows={d} rowKey={(r) => r.employee ?? r.number ?? JSON.stringify(r)} paginated={false} chooser={false} columns={Object.keys(d[0] ?? {}).slice(0, 5).map((k) => ({ key: k, header: k }))} /> },
  spendVendors: { id: 'spendVendors', kind: 'card', title: 'Spend by vendor', span: 2, perm: 'src.analytics.read', to: '/src/analytics', toLabel: 'Spend analytics', load: () => dash.spend(),
    isEmpty: (d) => !(d.byVendor ?? []).length, emptyText: 'No purchase order spend in the last 12 months.',
    render: (d, ctx) => { const v = topVendors(d); return <BarChart title="Spend by vendor" orientation="horizontal" labels={v.map((x) => x.label)} series={[{ key: 'o', label: 'Ordered', values: v.map((x) => x.ordered) }, { key: 'i', label: 'Invoiced', values: v.map((x) => x.invoiced) }]} kind="money" money={{ currency: d.currencies?.[0] ?? ctx.currency }} height={240} />; } },
  poStatus: { id: 'poStatus', kind: 'card', title: 'Purchase orders by status', span: 1, perm: 'mm.po.read', to: '/mm/po', toLabel: 'Purchase orders', load: () => dash.docs('mm', 'PO'),
    isEmpty: (d) => d.length === 0, emptyText: 'No purchase orders.', render: (d) => <Donut title="Purchase orders by status" items={countBy(d)} size={180} /> },
  reorder: { id: 'reorder', kind: 'card', title: 'Stock at or below reorder point', span: 1, perm: 'mm.stock.read', to: '/mm/reorder', toLabel: 'Reorder', load: () => dash.reorder(),
    isEmpty: (d) => d.length === 0, emptyTitle: 'Nothing to reorder', emptyText: 'No material is at or below its reorder point.',
    render: (d) => <DataTable label="Materials to reorder" rows={d} rowKey={(r) => `${r.material}-${r.plant}`} paginated={false} chooser={false} columns={['material', 'plant', 'available', 'reorderPoint'].filter((k) => d[0] && k in d[0]).map((k) => ({ key: k, header: k, align: typeof d[0][k] === 'number' ? 'right' : undefined }))} /> },
  approvalsList: { id: 'approvalsList', kind: 'card', title: 'Approvals waiting for you', span: 2, perm: 'workflow.inbox.read', to: '/approvals', toLabel: 'Open inbox', load: () => dash.inbox(),
    isEmpty: (d) => d.length === 0, emptyTitle: 'All clear', emptyText: 'Nothing is waiting for your approval.',
    render: (d, ctx) => <DataTable label="Pending approvals" rows={d} rowKey={(r) => r.number} paginated={d.length > 6} pageSize={6} chooser={false} columns={[
      { key: 'number', header: 'Request', mono: true, render: (r) => <Link to="/approvals">{r.number}</Link> },
      { key: 'title', header: 'Title', accessor: (r) => r.data?.title }, { key: 'maker', header: 'Requested by', accessor: (r) => r.data?.maker },
      { key: 'amount', header: 'Amount', align: 'right', accessor: (r) => r.amount ?? 0, render: (r) => (r.amount ? formatMoneyFull(r.amount, { currency: r.currency ?? ctx.currency }) : '–') }]} /> },
  ledgerHealth: { id: 'ledgerHealth', kind: 'card', title: 'Ledger health', span: 1, perm: 'fi.report.read', to: '/finance/reconciliation', toLabel: 'Reconciliation',
    load: async (ctx) => ({ bs: await dash.balanceSheet(ctx.company, ctx.framework, ctx.asOf), chain: ctx.can('fi.integrity.read') ? await dash.integrity(ctx.company).catch(() => null) : null }),
    render: (d) => (
      <ul className="health-list">
        <li><StatusChip tone={d.bs.balanced ? 'success' : 'error'}>{d.bs.balanced ? 'Balanced' : 'Out of balance'}</StatusChip><span>Balance sheet assets equal equity and liabilities</span></li>
        {d.chain ? <li><StatusChip tone={d.chain.ok ? 'success' : 'error'}>{d.chain.ok ? 'Verified' : 'Broken'}</StatusChip><span>Hash chain: {d.chain.ok ? `${d.chain.checked} entries verified` : `${d.chain.reason} at ${d.chain.brokenAt}`}</span></li>
          : <li><StatusChip tone="warning">Not checked</StatusChip><span>Hash chain needs the integrity permission (fi.integrity.read)</span></li>}
      </ul>) },
};
W.psLedgerRecon = { id: 'psLedgerRecon', kind: 'card', title: 'Project cost: Project System against the ledger', span: 3, perm: 'ps.reconciliation.read', to: '/dashboards/drill', toLabel: 'Drill down', load: (ctx) => dash.reconPortfolio(ctx.company),
  isEmpty: (d) => !(d.projects ?? []).length, emptyText: 'No projects to reconcile.',
  render: (d, ctx) => (
    <>
      <p className="small muted">{d.banner} {d.projectsToReview ? `${d.projectsToReview} project(s) need review.` : 'Every project agrees with the ledger.'}</p>
      <DataTable label="Project to ledger reconciliation" paginated={d.projects.length > 8} pageSize={8} chooser={false} rows={d.projects} rowKey={(r) => r.project} to={(r) => `/dashboards/drill/${encodeURIComponent(r.project)}`}
        columns={[
          { key: 'project', header: 'Project', mono: true }, { key: 'name', header: 'Name' },
          { key: 'psTotal', header: 'Project System', align: 'right', render: (r) => short(r.psTotal, { currency: r.currency ?? ctx.currency }) },
          { key: 'ledgerTotal', header: 'Ledger', align: 'right', render: (r) => short(r.ledgerTotal, { currency: r.currency ?? ctx.currency }) },
          { key: 'variance', header: 'Variance', align: 'right', render: (r) => short(r.variance, { currency: r.currency ?? ctx.currency }) },
          { key: 'reconciled', header: 'Status', render: (r) => <StatusChip tone={r.reconciled ? 'success' : 'warning'}>{r.reconciled ? 'Agrees' : `${r.itemsToReview} to review`}</StatusChip> },
        ]} />
    </>) };
export { lastMonths };
