import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { BASES, co, docs } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';

const money = (v) => showValue({ type: 'MONEY' }, v);
const pct = (bp) => (bp == null ? '-' : (bp / 100).toFixed(1) + ' %');
const DIMS = ['product', 'customer', 'channel', 'project'];
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/** Green for a positive margin, red for a negative one; stronger with the margin (capped at 60 %). */
export const heat = (bp) => {
  if (bp == null) return '#eef0f3';
  const a = Math.min(1, Math.abs(bp) / 6000) * 0.65 + 0.1;
  return bp >= 0 ? `rgba(46,125,50,${a.toFixed(2)})` : `rgba(198,40,40,${a.toFixed(2)})`;
};

export function Profitability() {
  const [f, setF] = useState({ company: '1000', by: 'product', then: '', from: '', to: '' });
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const q = useQuery(() => co.profitability(f), [f.company, f.by, f.then, f.from, f.to]);
  return (
    <>
      <PageHeader title="Profitability analysis" subtitle="Contribution margin = revenue - cost of goods sold - project cost - labour cost (approved timesheet hours at the cost rate of the employee grade, while the margin basis is HOURS), from posted billing documents, credit memos, project invoices, project cost bookings and approved timesheets. Pick a second dimension for a heat-map." />
      <Card><div className="form-grid" role="group" aria-label="Filter">
        <label>Company code<input value={f.company} onChange={set('company')} /></label>
        <label>Analyse by<select aria-label="Analyse by" value={f.by} onChange={set('by')}>{DIMS.map((d) => <option key={d}>{d}</option>)}</select></label>
        <label>Then by (heat-map)<select aria-label="Then by" value={f.then} onChange={set('then')}><option value="">None</option>{DIMS.filter((d) => d !== f.by).map((d) => <option key={d}>{d}</option>)}</select></label>
        <label>From<input value={f.from} onChange={set('from')} placeholder="YYYY-MM-DD" /></label>
        <label>To<input value={f.to} onChange={set('to')} placeholder="YYYY-MM-DD" /></label>
      </div></Card>
      <Async q={q}>{(r) => (
        <>
          {(r.warnings ?? []).map((w, i) => <p key={i} role="alert" data-testid="profit-warning">{w}</p>)}
          <p role="note" data-testid="profit-basis">Margin basis: {r.basis ?? 'GOODS'}.</p>
          {r.totals.map((t) => <p key={t.currency} role="status" data-testid="profit-total">{t.currency}: revenue {money(t.revenue)}, cost of goods {money(t.cogs)}, project cost {money(t.projectCost)}, labour {money(t.labour ?? 0)}, contribution margin <strong>{money(t.margin)}</strong> ({pct(t.marginBp)}).</p>)}
          <Card title={`By ${r.by}`}>
            {r.rows.length === 0 ? <Empty>No sales or project cost in this selection.</Empty> : (
              <table className="tbl compact" aria-label="Profitability"><thead><tr><th>{r.by}</th><th>Currency</th><th className="r">Revenue</th><th className="r">Cost of goods</th><th className="r">Project cost</th><th className="r">Labour</th><th className="r">Margin</th><th className="r">Margin %</th></tr></thead>
                <tbody>{r.rows.map((x) => <tr key={x.currency + x.key}><td className="mono">{x.key}</td><td>{x.currency}</td><td className="r num">{money(x.revenue)}</td><td className="r num">{money(x.cogs)}</td><td className="r num">{money(x.projectCost)}</td><td className="r num">{money(x.labour ?? 0)}</td><td className="r num">{money(x.margin)}</td><td className="r">{pct(x.marginBp)}</td></tr>)}</tbody></table>
            )}
          </Card>
          {r.cells && <HeatMap r={r} />}
          <p role="note">{r.assumption}</p>
        </>
      )}</Async>
    </>
  );
}

export function HeatMap({ r }) {
  const rows = [...new Set(r.cells.map((c) => c.row))], cols = [...new Set(r.cells.map((c) => c.col))];
  const cell = (a, b) => r.cells.find((c) => c.row === a && c.col === b);
  return (
    <Card title={`Heat-map: ${r.by} by ${r.then} (margin %)`}>
      <table className="tbl compact" aria-label="Profitability heat-map" data-testid="heatmap"><thead><tr><th>{r.by} \ {r.then}</th>{cols.map((c) => <th key={c} className="r">{c}</th>)}</tr></thead>
        <tbody>{rows.map((a) => <tr key={a}><td className="mono">{a}</td>{cols.map((b) => { const c = cell(a, b); return <td key={b} className="r" data-margin-bp={c?.marginBp ?? ''} style={{ background: heat(c?.marginBp) }} title={c ? `${a} / ${b}: revenue ${money(c.revenue)}, margin ${money(c.margin)}` : 'no sales'}>{c ? pct(c.marginBp) : '-'}</td>; })}</tr>)}</tbody></table>
    </Card>
  );
}

function usePlans(company) {
  return useQuery(() => docs(BASES.co).list('COPLAN', { company }).then((l) => l.filter((p) => p.status !== 'SUPERSEDED')), [company]);
}

function PlanPicker({ plans, value, onChange }) {
  return (
    <label>Plan<select aria-label="Plan" value={value} onChange={(e) => onChange(e.target.value)}><option value="">Choose a plan</option>{plans.map((p) => <option key={p.number} value={p.number}>{p.number} {p.data?.name} ({p.data?.year}, {p.status})</option>)}</select></label>
  );
}

export function VarianceDashboard() {
  const [f, setF] = useState({ company: '1000', plan: '', from: '', to: '', costCentre: '' });
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const plans = usePlans(f.company);
  const q = useQuery(() => (f.plan ? co.varianceDashboard(f) : Promise.resolve(null)), [f.company, f.plan, f.from, f.to, f.costCentre]);
  return (
    <>
      <PageHeader title="Cost-centre variance dashboard" subtitle="Posted cost-centre actuals against the plan for the months chosen. Positive variance is an overspend; AMBER and RED follow the thresholds in the configuration." />
      <Card><div className="form-grid" role="group" aria-label="Filter">
        <label>Company code<input value={f.company} onChange={set('company')} /></label>
        <Async q={plans}>{(l) => <PlanPicker plans={l} value={f.plan} onChange={(v) => setF({ ...f, plan: v })} />}</Async>
        <label>From month<input value={f.from} onChange={set('from')} placeholder="YYYY-MM" /></label>
        <label>To month<input value={f.to} onChange={set('to')} placeholder="YYYY-MM" /></label>
      </div></Card>
      {!f.plan ? <Empty>Choose a plan to see the variance.</Empty> : (
        <Async q={q}>{(r) => (
          <>
            <p role="status" data-testid="variance-total">Months {r.fromMonth} to {r.toMonth} of {r.year}: budget {money(r.budget)}, actual {money(r.actual)}, variance <strong>{money(r.variance)}</strong>.</p>
            <Card title="Budget against actual by cost centre">
              <VarianceBars rows={r.rows} />
              <table className="tbl compact" aria-label="Variance by cost centre"><thead><tr><th>Cost centre</th><th className="r">Budget</th><th className="r">Actual</th><th className="r">Variance</th><th className="r">Variance %</th><th>Status</th><th /></tr></thead>
                <tbody>{r.rows.map((x) => <tr key={x.costCentre} data-status={x.status}><td className="mono">{x.costCentre}</td><td className="r num">{money(x.budget)}</td><td className="r num">{money(x.actual)}</td><td className="r num">{money(x.variance)}</td><td className="r">{pct(x.variancePct)}</td><td><span style={{ color: x.status === 'RED' ? '#c62828' : x.status === 'AMBER' ? '#b26a00' : '#2e7d32', fontWeight: 600 }}>{x.status}</span></td><td><button className="btn ghost" onClick={() => setF({ ...f, costCentre: x.costCentre })}>Drill down</button></td></tr>)}</tbody></table>
            </Card>
            <Card title="Budget against actual by profit centre">
              <table className="tbl compact" aria-label="Variance by profit centre"><thead><tr><th>Profit centre</th><th className="r">Budget</th><th className="r">Actual</th><th className="r">Variance</th><th className="r">Variance %</th><th>Status</th></tr></thead>
                <tbody>{r.profitCentres.map((x) => <tr key={x.profitCentre} data-pc={x.profitCentre} data-status={x.status}><td className="mono">{x.profitCentre}</td><td className="r num">{money(x.budget)}</td><td className="r num">{money(x.actual)}</td><td className="r num">{money(x.variance)}</td><td className="r">{pct(x.variancePct)}</td><td>{x.status}</td></tr>)}</tbody></table>
            </Card>
            <Card title={`Trend over ${r.year}${r.costCentre ? ` (${r.costCentre})` : ''}`}><TrendChart trend={r.trend} /></Card>
            {r.costCentre && (
              <Card title={`Cost elements of ${r.costCentre}`}>
                <table className="tbl compact" aria-label="Variance by cost element"><thead><tr><th>Cost element</th><th className="r">Budget</th><th className="r">Actual</th><th className="r">Variance</th><th className="r">Variance %</th></tr></thead>
                  <tbody>{r.elements.map((x) => <tr key={x.costElement}><td>{x.costElement}</td><td className="r num">{money(x.budget)}</td><td className="r num">{money(x.actual)}</td><td className="r num">{money(x.variance)}</td><td className="r">{pct(x.variancePct)}</td></tr>)}</tbody></table>
              </Card>
            )}
            <p role="note">{r.assumption}</p>
          </>
        )}</Async>
      )}
    </>
  );
}

function VarianceBars({ rows }) {
  const max = Math.max(1, ...rows.flatMap((r) => [r.budget, r.actual]));
  const W = 520, H = 22;
  return (
    <svg role="img" aria-label="Budget against actual bars" data-testid="variance-bars" width={W + 120} height={rows.length * (H * 2 + 10) + 6} style={{ maxWidth: '100%' }}>
      {rows.map((r, i) => {
        const y = i * (H * 2 + 10) + 4;
        const col = r.status === 'RED' ? '#c62828' : r.status === 'AMBER' ? '#b26a00' : '#2e7d32';
        return <g key={r.costCentre} data-cc={r.costCentre} data-status={r.status}>
          <text x="0" y={y + 15} fontSize="12">{r.costCentre}</text>
          <rect x="90" y={y} width={Math.max(1, (r.budget / max) * W)} height={H - 4} fill="#9aa6b8"><title>{`Budget ${money(r.budget)}`}</title></rect>
          <rect x="90" y={y + H - 2} width={Math.max(1, (r.actual / max) * W)} height={H - 4} fill={col}><title>{`Actual ${money(r.actual)}`}</title></rect>
        </g>;
      })}
    </svg>
  );
}

export function Forecast() {
  const { can } = useAuth();
  const [f, setF] = useState({ company: '1000', plan: '', asOf: '', scenario: '' });
  const [applied, setApplied] = useState(f);
  const [saved, setSaved] = useState(null);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const plans = usePlans(f.company);
  const q = useQuery(() => (applied.plan ? co.forecast(applied) : Promise.resolve(null)), [applied.company, applied.plan, applied.asOf, applied.scenario]);
  return (
    <>
      <PageHeader title="Rolling forecast workbench" subtitle="Months before the as-of month are posted actuals; from the as-of month the plan applies. Enter driver scenarios such as HEADCOUNT:+500 (basis points of the driver quantity) to see the effect. Nothing is stored." />
      <Card><div className="form-grid" role="group" aria-label="Forecast settings">
        <label>Company code<input value={f.company} onChange={set('company')} /></label>
        <Async q={plans}>{(l) => <PlanPicker plans={l} value={f.plan} onChange={(v) => setF({ ...f, plan: v })} />}</Async>
        <label>As of month<input value={f.asOf} onChange={set('asOf')} placeholder="YYYY-MM" /></label>
        <label>Driver scenario<input aria-label="Driver scenario" value={f.scenario} onChange={set('scenario')} placeholder="HEADCOUNT:+500, MACHINE_HRS:-1000" /></label>
      </div>
      <button className="btn primary" disabled={!f.plan || !can('co.forecast.read')} onClick={() => setApplied(f)}>Run forecast</button>
      {applied.plan && can('co.coplan.create') && <button className="btn" style={{ marginLeft: 8 }} onClick={async () => { setSaved(null); try { const d = await co.saveForecast({ company: applied.company, plan: applied.plan, asOf: applied.asOf || null, scenario: applied.scenario || null }); setSaved({ ok: d }); } catch (e) { setSaved({ err: e.message }); } }}>Save as forecast version</button>}
      {saved?.ok && <p role="status" data-testid="forecast-saved">Saved as draft <Link to={`/co/coplan/${saved.ok.number}`}>{saved.ok.number}</Link>{saved.ok.data.omittedCredits ? `; net credits of ${money(saved.ok.data.omittedCredits)} (allocations out) are not part of a plan version` : ''}. Approve it to make it the forecast of record.</p>}
      {saved?.err && <p role="alert">{saved.err}</p>}</Card>
      {!applied.plan ? <Empty>Choose a plan and run the forecast.</Empty> : (
        <Async q={q}>{(r) => (
          <>
            <p role="status" data-testid="forecast-total">Year {r.year}: budget {money(r.budget)}, latest estimate <strong>{money(r.estimate)}</strong>, difference {money(r.difference)}{Object.keys(r.scenario).length ? `; scenario ${Object.entries(r.scenario).map(([k, v]) => `${k} ${v > 0 ? '+' : ''}${v} bp`).join(', ')}` : ''}.</p>
            <Card title="Cost centre and element by month">
              <div style={{ overflowX: 'auto' }}>
                <table className="tbl compact" aria-label="Forecast"><thead><tr><th>Cost centre</th><th>Element</th>{MONTHS.map((m, i) => <th key={m} className="r" style={{ background: r.monthBasis[i] === 'ACTUAL' ? '#e8eef7' : undefined }}>{m}<br /><small>{r.monthBasis[i] === 'ACTUAL' ? 'actual' : 'forecast'}</small></th>)}<th className="r">Estimate</th><th className="r">Budget</th><th className="r">Diff.</th></tr></thead>
                  <tbody>{r.rows.map((x) => <tr key={x.costCentre + x.costElement}><td className="mono">{x.costCentre}</td><td>{x.costElement}</td>{x.months.map((v, i) => <td key={i} className="r num" style={{ background: r.monthBasis[i] === 'ACTUAL' ? '#e8eef7' : undefined }}>{money(v)}</td>)}<td className="r num">{money(x.estimate)}</td><td className="r num">{money(x.budget)}</td><td className="r num">{money(x.difference)}</td></tr>)}</tbody></table>
              </div>
            </Card>
            <p role="note">{r.assumption}</p>
          </>
        )}</Async>
      )}
    </>
  );
}

export function OrderExtras({ doc }) {
  const q = useQuery(() => co.orderPosition(doc.number), [doc.number, doc.version, doc.status]);
  if (doc.status === 'PLANNED') return null;
  return (
    <Card title="Cost position">
      <Async q={q}>{(r) => (
        <>
          <p role="status" data-testid="order-position">Budget {money(r.budget)}, collected {money(r.collected)}, remaining budget {money(r.remainingBudget)}; settled {money(r.settled)}, unsettled {money(r.unsettled)}.</p>
          {(doc.data.settlements ?? []).length > 0 && (
            <table className="tbl compact" aria-label="Settlements"><thead><tr><th>Date</th><th className="r">Amount</th><th>Receiver</th><th>Mode</th></tr></thead>
              <tbody>{doc.data.settlements.map((s, i) => <tr key={i}><td>{s.date}</td><td className="r num">{money(s.amount)}</td><td>{s.receiver}</td><td>{s.mode === 'ASSET_PENDING_CAPITALISATION' ? 'Asset: capitalisation pending (no ledger posting)' : 'Cost centre'}</td></tr>)}</tbody></table>
          )}
        </>
      )}</Async>
    </Card>
  );
}

export function HierarchyExtras({ doc }) {
  const [f, setF] = useState({ company: '1000', from: '', to: '' });
  const q = useQuery(() => co.hierarchyRollup(doc.number, f.company, f.from, f.to), [doc.number, doc.version, f.company, f.from, f.to]);
  const depth = (rows, node) => { let d = 0, p = rows.find((r) => r.node === node)?.parent; while (p && d < 20) { d++; p = rows.find((r) => r.node === p)?.parent; } return d; };
  return (
    <Card title="Roll-up of the actuals">
      <div className="form-grid" role="group" aria-label="Roll-up filter">
        <label>Company code<input value={f.company} onChange={(e) => setF({ ...f, company: e.target.value })} /></label>
        <label>From<input value={f.from} onChange={(e) => setF({ ...f, from: e.target.value })} placeholder="YYYY-MM-DD" /></label>
        <label>To<input value={f.to} onChange={(e) => setF({ ...f, to: e.target.value })} placeholder="YYYY-MM-DD" /></label>
      </div>
      <Async q={q}>{(r) => (
        <>
          <table className="tbl compact" aria-label="Hierarchy roll-up"><thead><tr><th>Node</th><th>{r.kind === 'COST_CENTRE' ? 'Cost centre' : 'Profit centre'}</th><th className="r">Own</th><th className="r">Total with sub-nodes</th></tr></thead>
            <tbody>{r.rows.map((x) => <tr key={x.node}><td style={{ paddingLeft: 8 + depth(r.rows, x.node) * 18 }}><span className="mono">{x.node}</span> {x.name}</td><td className="mono">{x.member}</td><td className="r num">{money(x.own)}</td><td className="r num" data-node-total={x.node}>{money(x.total)}</td></tr>)}</tbody></table>
          {r.notInHierarchy.length > 0 && <p role="note">Not in this hierarchy: {r.notInHierarchy.map((x) => `${x.member} ${money(x.amount)}`).join(', ')} (together {money(r.notInHierarchyTotal)}).</p>}
          <p role="status" data-testid="rollup-total">Hierarchy {money(r.hierarchyTotal)} + not in hierarchy {money(r.notInHierarchyTotal)} = {money(r.total)} (equals the actuals report).</p>
        </>
      )}</Async>
    </Card>
  );
}

export function AbcExtras({ doc }) {
  const rates = doc.data.rates ?? [];
  if (rates.length === 0) return null;
  return (
    <Card title="Rate per driver unit">
      <table className="tbl compact" aria-label="Activity rates"><thead><tr><th>Activity</th><th>Pool cost centre</th><th className="r">Pool cost</th><th className="r">Driver quantity</th><th className="r">Rate per unit (minor units)</th></tr></thead>
        <tbody>{rates.map((x) => <tr key={x.activity}><td className="mono">{x.activity}</td><td className="mono">{x.pool}</td><td className="r num">{money(x.poolCost)}</td><td className="r num">{x.driverQty}</td><td className="r num">{x.ratePerUnit}</td></tr>)}</tbody></table>
    </Card>
  );
}

export function CostRunExtras({ doc }) {
  const rows = doc.data.results ?? [];
  if (rows.length === 0) return null;
  return (
    <Card title="Result per product">
      <p role="status" data-testid="costrun-summary">{doc.data.costed} costed, {doc.data.failed} could not be costed.</p>
      <table className="tbl compact" aria-label="Costing run result"><thead><tr><th>Product</th><th>Status</th><th>Estimate</th><th className="r">Unit cost</th><th>Problems</th></tr></thead>
        <tbody>{rows.map((x) => <tr key={x.material}><td className="mono">{x.material}</td><td>{x.status}</td><td className="mono">{x.estimate ?? ''}</td><td className="r num">{x.totalUnit == null ? '' : money(x.totalUnit)}</td><td>{x.problems ?? ''}</td></tr>)}</tbody></table>
    </Card>
  );
}

export function AbcCostObjects() {
  const [f, setF] = useState({ company: '1000', from: '', to: '' });
  const q = useQuery(() => co.abcCostObjects(f.company, f.from, f.to), [f.company, f.from, f.to]);
  return (
    <>
      <PageHeader title="Activity-based cost per cost object" subtitle="Cost charged to each cost object (product, customer, order) by executed activity-based costing runs: pool cost by driver quantity." />
      <Card><div className="form-grid" role="group" aria-label="Filter">
        <label>Company code<input value={f.company} onChange={(e) => setF({ ...f, company: e.target.value })} /></label>
        <label>From<input value={f.from} onChange={(e) => setF({ ...f, from: e.target.value })} placeholder="YYYY-MM-DD" /></label>
        <label>To<input value={f.to} onChange={(e) => setF({ ...f, to: e.target.value })} placeholder="YYYY-MM-DD" /></label>
      </div></Card>
      <Async q={q}>{(r) => r.rows.length === 0 ? <Card><Empty>No activity-based costing run has been executed in this selection.</Empty></Card> : (
        <>
          <Card title={`Total ${money(r.total)}`}><table className="tbl compact" aria-label="By cost object"><thead><tr><th>Cost object</th><th className="r">Amount</th></tr></thead><tbody>{r.byCostObject.map((x) => <tr key={x.costObject}><td className="mono">{x.costObject}</td><td className="r num">{money(x.amount)}</td></tr>)}</tbody></table></Card>
          <Card title="By activity"><table className="tbl compact" aria-label="By activity"><thead><tr><th>Cost object</th><th>Activity</th><th className="r">Driver quantity</th><th className="r">Amount</th></tr></thead><tbody>{r.rows.map((x) => <tr key={x.costObject + x.activity}><td className="mono">{x.costObject}</td><td className="mono">{x.activity}</td><td className="r num">{x.driverQty}</td><td className="r num">{money(x.amount)}</td></tr>)}</tbody></table></Card>
        </>
      )}</Async>
    </>
  );
}

export function ActualCosts() {
  const [f, setF] = useState({ company: '1000', from: '', to: '' });
  const q = useQuery(() => co.actualCosts(f.company, f.from, f.to), [f.company, f.from, f.to]);
  return (
    <>
      <PageHeader title="Actual cost per product" subtitle="Actual unit cost from settled production orders against the released standard unit cost that applied. Positive difference = more expensive than the standard." />
      <Card><div className="form-grid" role="group" aria-label="Filter">
        <label>Company code<input value={f.company} onChange={(e) => setF({ ...f, company: e.target.value })} /></label>
        <label>From<input value={f.from} onChange={(e) => setF({ ...f, from: e.target.value })} placeholder="YYYY-MM-DD" /></label>
        <label>To<input value={f.to} onChange={(e) => setF({ ...f, to: e.target.value })} placeholder="YYYY-MM-DD" /></label>
      </div></Card>
      <Card><Async q={q}>{(r) => r.rows.length === 0 ? <Empty>No settled production orders in this selection.</Empty> : (
        <table className="tbl compact" aria-label="Actual cost per product"><thead><tr><th>Product</th><th className="r">Orders</th><th className="r">Quantity</th><th className="r">Actual unit cost</th><th className="r">Standard unit cost</th><th className="r">Difference</th></tr></thead>
          <tbody>{r.rows.map((x) => <tr key={x.material}><td className="mono">{x.material}</td><td className="r num">{x.orders}</td><td className="r num">{(x.qtyMilli / 1000).toLocaleString()}</td><td className="r num">{money(x.unitActual)}</td><td className="r num">{money(x.unitStandard)}</td><td className="r num">{pct(x.differenceBp)}</td></tr>)}</tbody></table>
      )}</Async></Card>
    </>
  );
}

/** Cumulative budget (line) against cumulative actual (line) and the monthly actual (bars); plain SVG, with a table behind it for screen readers and exact figures. */
export function TrendChart({ trend }) {
  const W = 640, H = 180, P = 28;
  const max = Math.max(1, ...trend.map((t) => Math.max(t.cumulativeBudget, t.cumulativeActual, t.actual, t.budget)));
  const x = (i) => P + (i + 0.5) * ((W - 2 * P) / 12), y = (v) => H - P - (v / max) * (H - 2 * P);
  const line = (key) => trend.map((t, i) => `${i === 0 ? 'M' : 'L'}${x(i).toFixed(1)},${y(t[key]).toFixed(1)}`).join(' ');
  return (
    <>
      <svg viewBox={`0 0 ${W} ${H}`} role="img" aria-label="Trend: monthly actual bars, cumulative budget and cumulative actual lines" data-testid="trend-chart" style={{ width: '100%', maxWidth: W }}>
        {trend.map((t, i) => <rect key={t.month} x={x(i) - 8} y={y(t.actual)} width={16} height={Math.max(0, H - P - y(t.actual))} fill="#9db7d9" />)}
        <path d={line('cumulativeBudget')} fill="none" stroke="#555" strokeWidth="2" strokeDasharray="5 3" />
        <path d={line('cumulativeActual')} fill="none" stroke="#c0392b" strokeWidth="2" />
        {trend.map((t, i) => <text key={t.month} x={x(i)} y={H - 8} fontSize="9" textAnchor="middle">{MONTHS[i]}</text>)}
      </svg>
      <p role="note">Bars: actual of the month. Dashed line: cumulative budget. Red line: cumulative actual.</p>
      <details><summary>Figures</summary>
        <table className="tbl compact" aria-label="Trend figures"><thead><tr><th>Month</th><th className="r">Budget</th><th className="r">Actual</th><th className="r">Cumulative budget</th><th className="r">Cumulative actual</th></tr></thead>
          <tbody>{trend.map((t) => <tr key={t.month} data-month={t.month}><td>{MONTHS[t.month - 1]}</td><td className="r num">{money(t.budget)}</td><td className="r num">{money(t.actual)}</td><td className="r num">{money(t.cumulativeBudget)}</td><td className="r num">{money(t.cumulativeActual)}</td></tr>)}</tbody></table>
      </details>
    </>
  );
}

/** Plan tools on a plan document: CSV export for a spreadsheet. */
export function PlanExtras({ doc }) {
  const [csv, setCsv] = useState(null);
  return (
    <Card title="Spreadsheet exchange">
      <button className="btn" onClick={async () => setCsv((await co.exportPlan(doc.number)).csv)}>Export lines as CSV</button>
      {csv && <textarea aria-label="Plan CSV" readOnly rows={Math.min(14, csv.split('\n').length + 1)} style={{ width: '100%', fontFamily: 'monospace', marginTop: 8 }} value={csv} />}
    </Card>
  );
}

const MONTH_FIELDS = ['fromMonth', 'toMonth'];

/** Plan import from CSV and top-down planning proposals; both end in a draft plan version created through the normal document API. */
export function PlanTools() {
  const { can } = useAuth();
  const y = String(new Date().getFullYear() + 1);
  const [h, setH] = useState({ name: '', companyCode: '1000', year: y, planKind: 'BUDGET', currency: 'INR' });
  const [csv, setCsv] = useState('costCentre,costElement,driver,driverQty,rate,fixed,fromMonth,toMonth\n');
  const [msg, setMsg] = useState(null);
  const [t, setT] = useState({ company: '1000', year: y, costElement: '', total: '', basis: 'PRIOR_YEAR', costCentres: '', weights: '', fromMonth: '1', toMonth: '12' });
  const [prop, setProp] = useState(null);
  const run = async (fn) => { setMsg(null); try { await fn(); } catch (e) { setMsg({ err: e.message }); } };
  return (
    <>
      <PageHeader title="Plan import and top-down planning" subtitle="Import plan lines from a spreadsheet (CSV in the export layout) or spread one total over cost centres and months. Both create a draft version that you review and approve." />
      <Card title="Import from CSV">
        <div className="form-grid" role="group" aria-label="Plan header">
          <label>Name<input value={h.name} onChange={(e) => setH({ ...h, name: e.target.value })} /></label>
          <label>Company code<input value={h.companyCode} onChange={(e) => setH({ ...h, companyCode: e.target.value })} /></label>
          <label>Year<input value={h.year} onChange={(e) => setH({ ...h, year: e.target.value })} /></label>
          <label>Kind<select value={h.planKind} onChange={(e) => setH({ ...h, planKind: e.target.value })}><option>BUDGET</option><option>FORECAST</option></select></label>
        </div>
        <label>CSV<textarea aria-label="CSV" rows={6} style={{ width: '100%', fontFamily: 'monospace' }} value={csv} onChange={(e) => setCsv(e.target.value)} /></label>
        <button className="btn primary" disabled={!can('co.coplan.create')} onClick={() => run(async () => { const d = await co.importPlan({ ...h, csv }); setMsg({ ok: d.number }); })}>Create draft from CSV</button>
        {msg?.ok && <p role="status" data-testid="import-result">Created draft <Link to={`/co/coplan/${msg.ok}`}>{msg.ok}</Link>.</p>}
        {msg?.err && <p role="alert">{msg.err}</p>}
      </Card>
      <Card title="Top-down proposal">
        <div className="form-grid" role="group" aria-label="Top-down">
          <label>Company code<input value={t.company} onChange={(e) => setT({ ...t, company: e.target.value })} /></label>
          <label>Year<input value={t.year} onChange={(e) => setT({ ...t, year: e.target.value })} /></label>
          <label>Cost element<input value={t.costElement} onChange={(e) => setT({ ...t, costElement: e.target.value })} /></label>
          <label>Total (minor units)<input value={t.total} onChange={(e) => setT({ ...t, total: e.target.value })} /></label>
          <label>Spread by<select value={t.basis} onChange={(e) => setT({ ...t, basis: e.target.value })}><option value="PRIOR_YEAR">Prior-year actual</option><option>EQUAL</option><option>WEIGHTS</option></select></label>
          <label>Cost centres (comma separated)<input value={t.costCentres} onChange={(e) => setT({ ...t, costCentres: e.target.value })} /></label>
          <label>Weights (CC:weight, comma separated)<input value={t.weights} onChange={(e) => setT({ ...t, weights: e.target.value })} /></label>
          {MONTH_FIELDS.map((k) => <label key={k}>{k === 'fromMonth' ? 'From month' : 'To month'}<input value={t[k]} onChange={(e) => setT({ ...t, [k]: e.target.value })} /></label>)}
        </div>
        <button className="btn" disabled={!can('co.forecast.read')} onClick={() => run(async () => {
          const weights = Object.fromEntries(t.weights.split(',').map((x) => x.trim()).filter(Boolean).map((x) => { const [k, v] = x.split(':'); return [k.trim(), Number(v)]; }));
          setProp(await co.topDown({ company: t.company, year: Number(t.year), costElement: t.costElement, total: Number(t.total), basis: t.basis, weights, costCentres: t.costCentres.split(',').map((x) => x.trim()).filter(Boolean), fromMonth: Number(t.fromMonth), toMonth: Number(t.toMonth) }));
        })}>Propose</button>
        {prop && (
          <>
            <p role="status" data-testid="topdown-basis">Basis used: {prop.basis}. {prop.lines.length} line(s) add up to {money(prop.total)}.</p>
            <table className="tbl compact" aria-label="Proposed lines"><thead><tr><th>Cost centre</th><th>Element</th><th className="r">Monthly amount</th><th>From</th><th>To</th></tr></thead>
              <tbody>{prop.lines.map((l, i) => <tr key={i}><td className="mono">{l.costCentre}</td><td>{l.costElement}</td><td className="r num">{money(l.fixed)}</td><td>{l.fromMonth}</td><td>{l.toMonth}</td></tr>)}</tbody></table>
            <button className="btn primary" disabled={!can('co.coplan.create')} onClick={() => run(async () => { const d = await co.importPlan({ ...h, name: h.name || `Top-down ${t.costElement}`, companyCode: t.company, year: t.year, csv: ['costCentre,costElement,driver,driverQty,rate,fixed,fromMonth,toMonth', ...prop.lines.map((l) => `${l.costCentre},${l.costElement},,,,${l.fixed},${l.fromMonth},${l.toMonth}`)].join('\n') }); setMsg({ ok: d.number }); })}>Create draft from proposal</button>
          </>
        )}
      </Card>
    </>
  );
}
