import { useEffect, useState } from 'react';
import { Link, Navigate, Route, Routes, useNavigate } from 'react-router-dom';
import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { RequireAuth, useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { BASES, docs, pp, qm } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import ModelViewer from '../../components/ModelViewer.jsx';
import Terminal from './PpTerminal.jsx';
import { ConvertAllCard, CostSheetCard, ExceptionsCard, LevellingCard, TravellerCard } from './PpPlanning.jsx';
import { OeeCharts } from './PpDashboard.jsx';
import './pp.css';

import { a1Page } from '../a1/A1Reports.jsx';
const PpStockRequirements = a1Page('pp-stock-requirements'), PpScheduleAdherence = a1Page('pp-schedule-adherence');
const NAV = [
  ['/pp/overview', 'Overview', 'pp.summary.read'],
  ['/pp/mrp', 'MRP run', 'pp.mrp.run'],
  ['/pp/mrprun', 'MRP results', 'pp.mrprun.read'],
  ['/pp/planorder', 'Planned orders', 'pp.planorder.read'],
  ['/pp/prodorder', 'Production orders', 'pp.prodorder.read'],
  ['/pp/capacity', 'Capacity and load', 'pp.capacity.read'],
  ['/pp/stock-requirements', 'Stock and requirements list', 'pp.stockreq.read'],
  ['/pp/schedule-adherence', 'Schedule adherence', 'pp.report.read'],
  ['/pp/sequencing', 'Sequencing', 'pp.capacity.read'],
  ['/pp/mps', 'Master schedule', 'pp.mps.read'],
  ['/pp/oee', 'OEE and bottlenecks', 'pp.capacity.read'],
  ['/pp/alerts', 'Alerts', 'pp.alert.read'],
  ['/pp/terminal', 'Terminal (scan)', 'pp.prodorder.read'],
  ['/pp/shopfloor', 'Shop floor', 'pp.prodorder.read'],
  ['/pp/workinstr', 'Work instructions', 'pp.workinstr.read'],
  ['/pp/downtime', 'Downtime', 'pp.downtime.read'],
];
const dapi = docs(BASES.pp);
const pct = (bp) => `${(bp / 100).toFixed(1)}%`;
const big = { minHeight: 44, minWidth: 44, fontSize: '1rem' };
const R = '/pp';
const money = (v) => showValue({ type: 'MONEY' }, v);
const qty = (v) => showValue({ type: 'QTY' }, v / 1000);
const today = () => new Date().toISOString().slice(0, 10);

function Overview() {
  const q = useQuery(() => pp.summary(), []);
  return (
    <>
      <PageHeader title="Production overview" subtitle="Production orders by status and the value currently in work in progress." />
      <Card>
        <Async q={q}>{(s) => (
          <>
            <p role="status">Open planned orders <strong>{s.openPlannedOrders}</strong>. Work in progress <strong className="num">{money(s.wipValue)}</strong>.</p>
            {Object.keys(s.ordersByStatus).length === 0 ? <Empty>No production orders yet.</Empty> : (
              <table className="tbl compact" aria-label="Orders by status"><thead><tr><th>Status</th><th className="r">Orders</th></tr></thead>
                <tbody>{Object.entries(s.ordersByStatus).map(([k, v]) => <tr key={k}><td>{k}</td><td className="r">{v}</td></tr>)}</tbody></table>
            )}
          </>
        )}</Async>
      </Card>
    </>
  );
}

function MrpRun() {
  const nav = useNavigate();
  const [run, st] = useAction();
  const [f, setF] = useState({ plant: '1010', companyCode: '1000', storageLocation: '0001', horizonDays: '' });
  const [more, setMore] = useState('');
  const horizon = f.horizonDays === '' ? null : Number(f.horizonDays);
  return (
    <>
      <PageHeader title="MRP run" subtitle="Net requirements for a plant: open sales orders plus safety stock, less stock and open supply, exploded through the released bills of material. Planned orders replace the open proposals of the previous run." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="MRP run" onSubmit={async (e) => { e.preventDefault(); const extra = more.split(',').map((x) => x.trim()).filter(Boolean);
          if (extra.length) { const r = await run(() => pp.runPlants({ plants: [f.plant, ...extra].map((p) => ({ plant: p, companyCode: f.companyCode, storageLocation: f.storageLocation })), horizonDays: horizon }), 'MRP run complete for every plant.'); if (r) nav(`${R}/mrprun`); return; }
          const r = await run(() => pp.runMrp({ ...f, horizonDays: horizon }), 'MRP run complete.'); if (r) nav(`${R}/mrprun/${r.number}`); }}>
          <label>Plant *<input value={f.plant} onChange={(e) => setF({ ...f, plant: e.target.value })} /></label>
          <label>Company code *<input value={f.companyCode} onChange={(e) => setF({ ...f, companyCode: e.target.value })} /></label>
          <label>Storage location for the products *<input value={f.storageLocation} onChange={(e) => setF({ ...f, storageLocation: e.target.value })} /></label>
          <label>Planning horizon (calendar days, blank = setting)<input type="number" min="0" aria-label="Planning horizon" value={f.horizonDays} onChange={(e) => setF({ ...f, horizonDays: e.target.value })} /></label>
          <label>Also plan these plants (comma separated)<input aria-label="Further plants" value={more} onChange={(e) => setMore(e.target.value)} placeholder="1020, 1030" /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy}>Run MRP</button></div>
        </form>
        <p className="muted small">Safety stock and lot-size multiples are set per product in the Admin Console (Module configuration, MRP parameters). Lead times (in MRP parameters) date every proposal on the plant calendar; released master production schedules count as demand; demand beyond the planning horizon is left for a later run. Each plant is planned on its own.</p>
      </Card>
    </>
  );
}

function RunExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  const planned = doc.data.planned ?? [], purchases = doc.data.purchases ?? [], notes = doc.data.notes ?? [];
  const table = (title, rows, link) => (
    <Card title={title}>
      {rows.length === 0 ? <Empty>None.</Empty> : (
        <table className="tbl compact" aria-label={title}>
          <thead><tr><th>Material</th><th className="r">Gross</th><th className="r">Safety</th><th className="r">Stock</th><th className="r">Open supply</th><th className="r">Net</th><th className="r">Proposal</th>{link && <th>Planned order</th>}</tr></thead>
          <tbody>{rows.map((r) => <tr key={r.material}><td className="mono">{r.material}</td><td className="r num">{qty(r.grossMilli)}</td><td className="r num">{qty(r.safetyMilli)}</td><td className="r num">{qty(r.stockMilli)}</td><td className="r num">{qty(r.openSupplyMilli)}</td><td className="r num">{qty(r.netMilli)}</td><td className="r num">{qty(r.proposalMilli)}</td>{link && <td><Link className="mono" to={`${R}/planorder/${r.plannedOrder}`}>{r.plannedOrder}</Link></td>}</tr>)}</tbody>
        </table>
      )}
    </Card>
  );
  return (
    <>
      <Feedback state={st} />
      {notes.map((n) => <div key={n} className="alert" role="status">{n}</div>)}
      <ExceptionsCard doc={doc} />
      {table('Planned orders (made in-house)', planned, true)}
      {table('Purchase proposals', purchases, false)}
      {can('pp.mrp.run') && purchases.length > 0 && !doc.data.requisition && <button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => pp.requisition(doc.number), 'Requisition created.'); if (r) nav(`/mm/pr/${r.number}`); }}>Create purchase requisition</button>}
      <ConvertAllCard plant={doc.data.plant} />
      {doc.data.requisition && <p className="muted small">Requisition <Link className="mono" to={`/mm/pr/${doc.data.requisition}`}>{doc.data.requisition}</Link> was created from this run.</p>}
    </>
  );
}

function PlanExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  if (!can('pp.planorder.convert') || doc.status !== 'OPEN') return null;
  return (
    <Card title="Convert to production order">
      <Feedback state={st} />
      <p className="muted small">Creates the production order with the components of the released bill of material and the operations of the released routing.</p>
      <button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => pp.convert(doc.number), 'Production order created.'); if (r) nav(`${R}/prodorder/${r.number}`); }}>Create production order</button>
    </Card>
  );
}

function StepsCard({ doc }) {
  const [run, st] = useAction();
  const [vals, setVals] = useState({});
  const [shown, setShown] = useState(null);
  const q = useQuery(() => dapi.list('WORKINSTR', { status: 'RELEASED' }), [doc.number]);
  const log = doc.data.stepLog ?? [];
  if (!['RELEASED', 'IN_PROGRESS'].includes(doc.status)) return null;
  const steps = (q.data ?? []).filter((w) => w.data.material === doc.data.material && w.data.plant === doc.data.plant).flatMap((w) => (w.data.lines ?? []).map((l) => ({ ...l, wi: w.number, title: w.data.title })));
  if (steps.length === 0) return null;
  const rec = (op, step) => log.find((x) => x.operation === op && x.step === step);
  return (
    <Card title="Work instruction">
      <Feedback state={st} />
      <div role="list" aria-label="Work-instruction steps">
        {steps.map((s) => {
          const key = `${s.operation}.${s.step}`, r = rec(s.operation, s.step);
          return (
            <div role="listitem" key={key} className="row" style={{ display: 'flex', gap: 12, alignItems: 'center', flexWrap: 'wrap', padding: '8px 0', borderBottom: '1px solid var(--line, #ddd)' }}>
              <div style={{ flex: '1 1 260px' }}><strong>Operation {s.operation}, step {s.step}</strong>{s.required ? ' (required)' : ''}<br />{s.text}{s.type === 'MEASURE' ? ` (${s.min ?? '-'} to ${s.max ?? '-'})` : ''}{s.document ? <> <span className="muted small">see {s.document}</span> <button className="btn ghost" aria-label={`View document ${s.document} for step ${s.operation}.${s.step}`} onClick={() => setShown(shown === s.document ? null : s.document)}>View</button></> : null}</div>
              <div data-testid={`step-${key}`}>{r ? (r.ok ? <span className="badge">Done {r.value}</span> : <span className="badge neg">Out of limits {r.value}</span>) : <span className="muted">Open</span>}</div>
              {s.type === 'MEASURE'
                ? <><input style={big} inputMode="decimal" aria-label={`Value ${key}`} value={vals[key] ?? ''} onChange={(e) => setVals({ ...vals, [key]: e.target.value })} /><button className="btn" style={big} disabled={st.busy} onClick={() => run(() => dapi.act('PRODORDER', doc.number, 'record_step', { operation: s.operation, step: s.step, value: vals[key] ?? '' }), `Step ${key} recorded.`)}>Record {key}</button></>
                : <button className="btn" style={big} disabled={st.busy} onClick={() => run(() => dapi.act('PRODORDER', doc.number, 'record_step', { operation: s.operation, step: s.step, done: true }), `Step ${key} recorded.`)}>Done {key}</button>}
            </div>
          );
        })}
      </div>
      {shown && <ModelViewer document={shown} rev="latest" onClose={() => setShown(null)} />}
    </Card>
  );
}

function DefectCard({ doc }) {
  const { can } = useAuth();
  const [run, st] = useAction();
  const ops = doc.data.operations ?? [];
  const [f, setF] = useState({ operation: ops[0]?.no ?? '', qty: '1', reason: '', disposition: 'REWORK' });
  const defects = doc.data.defects ?? [];
  if (!['RELEASED', 'IN_PROGRESS'].includes(doc.status) && defects.length === 0) return null;
  return (
    <Card title="Defects, rework and scrap">
      <Feedback state={st} />
      {defects.length > 0 && (
        <table className="tbl compact" aria-label="Defects"><thead><tr><th>Date</th><th>Operation</th><th className="r">Qty</th><th>Reason</th><th>Disposition</th><th>Follow-up</th></tr></thead>
          <tbody>{defects.map((x, i) => <tr key={i}><td>{x.date}</td><td>{x.operation}</td><td className="r num">{qty(x.qtyMilli)}</td><td>{x.reason}</td><td>{x.disposition}</td><td className="mono">{x.reworkOrder ? <Link to={`${R}/prodorder/${x.reworkOrder}`}>{x.reworkOrder}</Link> : x.replacement ?? ''}</td></tr>)}</tbody></table>
      )}
      {doc.data.parentOrder && <p className="muted small">Rework of <Link className="mono" to={`${R}/prodorder/${doc.data.parentOrder}`}>{doc.data.parentOrder}</Link> from operation {doc.data.reworkFromOp}.</p>}
      {can('pp.prodorder.defect') && ['RELEASED', 'IN_PROGRESS'].includes(doc.status) && (
        <form className="form-grid" aria-label="Report defect" onSubmit={async (e) => { e.preventDefault(); await run(() => pp.defect(doc.number, { operation: Number(f.operation), qty: f.qty, reason: f.reason, disposition: f.disposition }), f.disposition === 'REWORK' ? 'Rework order created and scheduled.' : 'Scrap recorded; replacement planned.'); }}>
          <label>Operation *<select style={big} aria-label="Defect operation" value={f.operation} onChange={(e) => setF({ ...f, operation: e.target.value })}>{ops.map((o) => <option key={o.no} value={o.no}>{o.no} {o.description}</option>)}</select></label>
          <label>Defective quantity *<input style={big} inputMode="decimal" aria-label="Defective quantity" value={f.qty} onChange={(e) => setF({ ...f, qty: e.target.value })} /></label>
          <label>Reason *<input style={big} aria-label="Defect reason" value={f.reason} onChange={(e) => setF({ ...f, reason: e.target.value })} /></label>
          <label>Disposition *<select style={big} aria-label="Disposition" value={f.disposition} onChange={(e) => setF({ ...f, disposition: e.target.value })}><option>REWORK</option><option>SCRAP</option></select></label>
          <div className="self-end"><button className="btn primary" style={big} disabled={st.busy}>Report defect</button></div>
        </form>
      )}
    </Card>
  );
}

function OrderExtras({ doc }) {
  const d = doc.data;
  const ops = d.operations ?? [], lines = d.lines ?? [];
  return (
    <>
      {d.mode && d.mode !== 'MTS' && <p role="status">Strategy <strong>{d.mode}</strong> for sales order <span className="mono">{d.salesOrder}</span>{d.mode === 'ETO' ? (d.engineeredBy ? `; engineering released by ${d.engineeredBy}` : '; engineering not yet released') : ''}.</p>}
      <StepsCard doc={doc} />
      <DefectCard doc={doc} />
      <Card title="Progress">
        <p role="status">Received <strong>{qty(d.receivedMilli ?? 0)}</strong> of {qty(d.qtyMilli ?? 0)}. Issued value <span className="num">{money(d.issuedValue ?? 0)}</span>, activity <span className="num">{money(d.activityValue ?? 0)}</span>, received value <span className="num">{money(d.receivedValue ?? 0)}</span>.{(d.inspectionLots ?? []).length > 0 && <> Inspection lots: {d.inspectionLots.map((l) => <Link key={l} className="mono" to={`/qm/insplot/${l}`}> {l}</Link>)}</>}</p>
        <table className="tbl compact" aria-label="Components"><thead><tr><th>Component</th><th className="r">Planned</th><th className="r">Issued</th><th className="r">Issued value</th></tr></thead>
          <tbody>{lines.map((l) => <tr key={l.component}><td className="mono">{l.component}{l.unplanned ? ' (unplanned)' : ''}</td><td className="r num">{qty(l.qtyMilli ?? 0)}</td><td className="r num">{qty(l.issuedMilli ?? 0)}</td><td className="r num">{money(l.issuedValue ?? 0)}</td></tr>)}</tbody></table>
        {ops.length > 0 && (
          <table className="tbl compact" aria-label="Operations"><thead><tr><th>Operation</th><th>Work centre</th><th>Cost centre</th><th className="r">Planned min</th><th className="r">Confirmed min</th><th className="r">Activity value</th></tr></thead>
            <tbody>{ops.map((o) => <tr key={o.no}><td>{o.no} {o.description}</td><td>{o.workCentre}</td><td>{o.costCentre}</td><td className="r num">{qty(o.plannedMinutesMilli)}</td><td className="r num">{qty(o.confirmedMinutesMilli)}</td><td className="r num">{money(o.activityValue)}</td></tr>)}</tbody></table>
        )}
        {doc.status === 'SETTLED' && <p className="muted small">Settled: material variance <span className="num">{money(d.materialVariance)}</span>, activity variance <span className="num">{money(d.activityVariance)}</span> against the standard cost{d.hadStandard ? '' : ' (no released estimate: no variance shown)'}. Work in progress cleared <span className="num">{money(d.wipCleared)}</span>.</p>}
      </Card>
    </>
  );
}

function Alerts() {
  const [plant, setPlant] = useState('1010');
  const [scan, st] = useAction();
  const q = useQuery(() => dapi.list('ALERT'), []);
  const [act, st2] = useAction();
  useEffect(() => {
    scan(() => pp.scanAlerts(plant), 'Checked.');
    const t = setInterval(() => scan(() => pp.scanAlerts(plant), 'Checked.'), 20000);
    return () => clearInterval(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [plant]);
  return (
    <>
      <PageHeader title="Shop-floor alerts" subtitle="Overloaded work centres, late and stalled orders, component shortages and open rework. The page checks every 20 seconds; a cleared condition closes its alert." />
      <Feedback state={st2} />
      <Card>
        <label className="inline"><span className="muted">Plant</span><input value={plant} onChange={(e) => setPlant(e.target.value)} aria-label="Alert plant" /></label>
        <button className="btn" disabled={st.busy} onClick={() => scan(() => pp.scanAlerts(plant), 'Checked.')}>Check now</button>
        <Async q={q}>{(rows) => {
          const open = rows.filter((a) => a.status !== 'CLOSED' && a.data.plant === plant);
          return open.length === 0 ? <Empty>No open alerts.</Empty> : (
            <table className="tbl compact" aria-label="Open alerts"><thead><tr><th>Severity</th><th>Rule</th><th>Subject</th><th>Message</th><th>Status</th><th>Told</th><th /></tr></thead>
              <tbody>{open.map((a) => <tr key={a.number}><td><span className={`badge${a.data.severity === 'CRITICAL' ? ' neg' : ''}`}>{a.data.severity}</span></td><td>{a.data.rule}</td><td className="mono">{/^PRD-/.test(a.data.subject) ? <Link to={`${R}/prodorder/${a.data.subject}`}>{a.data.subject}</Link> : a.data.subject}</td><td>{a.data.message}</td><td>{a.status}</td>
                <td>{a.data.escalated && <span className="badge neg">Escalated</span>} {[...new Set((a.data.notified || []).map((n) => n.to))].join(', ') || 'no one yet'}</td>
                <td>{a.status === 'OPEN' && <button className="btn" onClick={() => act(() => dapi.act('ALERT', a.number, 'acknowledge'), `${a.number} acknowledged.`)}>Acknowledge {a.number}</button>}</td></tr>)}</tbody></table>
          );
        }}</Async>
      </Card>
    </>
  );
}

function Oee() {
  const [plant, setPlant] = useState('1010');
  const [from, setFrom] = useState(() => new Date(Date.now() - 29 * 86400000).toISOString().slice(0, 10));
  const [to, setTo] = useState(today());
  const q = useQuery(() => pp.oee(plant, from, to), [plant, from, to]);
  const tq = useQuery(() => pp.oeeTrend(plant, from, to, 7), [plant, from, to]);
  return (
    <>
      <PageHeader title="OEE, downtime and bottlenecks" subtitle="Availability (capacity less downtime), performance (standard minutes earned over minutes confirmed) and quality (good over reported pieces) per work centre. The bottleneck is the most heavily booked work centre." />
      <Card>
        <div className="form-grid">
          <label>Plant<input aria-label="OEE plant" value={plant} onChange={(e) => setPlant(e.target.value)} /></label>
          <label>From<input type="date" aria-label="OEE from" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
          <label>To<input type="date" aria-label="OEE to" value={to} onChange={(e) => setTo(e.target.value)} /></label>
        </div>
        <Async q={q}>{(d) => (
          <>
            <OeeCharts d={d} trend={tq.data} />
            {d.workCentres.length === 0 ? <Empty>No work centres in this plant.</Empty> : (
              <table className="tbl compact" aria-label="OEE by work centre"><thead><tr><th>Work centre</th><th className="r">Availability</th><th className="r">Performance</th><th className="r">Quality</th><th className="r">OEE</th><th className="r">Utilisation</th><th className="r">Unplanned down (min)</th><th /></tr></thead>
                <tbody>{d.workCentres.map((w) => <tr key={w.workCentre}><td>{w.workCentre} {w.name}</td><td className="r num">{pct(w.availabilityBp)}</td><td className="r num">{w.performanceMeasured ? pct(w.performanceBp) : w.performanceBasis === 'STANDARD_RATE_ASSUMED' ? `${pct(w.performanceBp)} (standard rate assumed)` : 'not measured'}</td><td className="r num">{w.qualityMeasured ? pct(w.qualityBp) : w.qualityBasis === 'ESTIMATED_AT_STANDARD_RATE' ? `${pct(w.qualityBp)} (estimated at standard rate)` : 'not measured'}</td><td className="r num"><strong>{pct(w.oeeBp)}</strong></td><td className="r num">{pct(w.utilisationBp)}</td><td className="r num">{w.unplannedDowntimeMilli / 1000}</td><td>{w.bottleneck && <span className="badge neg">Bottleneck</span>}</td></tr>)}</tbody></table>
            )}
            <h3>Downtime by reason</h3>
            {d.downtimePareto.length === 0 ? <Empty>No unplanned downtime recorded in the period.</Empty> : (
              <table className="tbl compact" aria-label="Downtime Pareto"><thead><tr><th>Reason</th><th className="r">Minutes</th><th className="r">Cumulative</th></tr></thead>
                <tbody>{d.downtimePareto.map((x) => <tr key={x.reason}><td>{x.reason}</td><td className="r num">{x.minutesMilli / 1000}</td><td className="r num">{pct(x.cumulativeBp)}</td></tr>)}</tbody></table>
            )}
            <p className="muted small"><Link to={`${R}/downtime/new`}>Record downtime</Link>. Planned downtime reduces the time available but is not counted as a loss. Quantities are only measured when operations are confirmed with a quantity.</p>
          </>
        )}</Async>
      </Card>
    </>
  );
}

function ShopFloor() {
  const [sel, setSel] = useState(null);
  const q = useQuery(async () => [...await dapi.list('PRODORDER', { status: 'RELEASED' }), ...await dapi.list('PRODORDER', { status: 'IN_PROGRESS' })], []);
  const cur = sel && (q.data ?? []).find((o) => o.number === sel);
  return (
    <>
      <PageHeader title="Shop floor" subtitle="Orders ready to work on, with their work-instruction steps and defect reporting. Large touch targets for a tablet." />
      <Card>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No released orders.</Empty> : (
          <div role="list" aria-label="Orders to work on" style={{ display: 'flex', flexWrap: 'wrap', gap: 12 }}>
            {rows.map((o) => <button key={o.number} role="listitem" className={`btn${sel === o.number ? ' primary' : ''}`} style={{ ...big, minHeight: 64, flex: '1 1 220px', textAlign: 'left' }} onClick={() => setSel(o.number)}>{o.number}: {o.data.material} x {qty(o.data.qtyMilli ?? 0)}{o.data.orderType === 'REWORK' ? ' (rework)' : ''}</button>)}
          </div>
        )}</Async>
      </Card>
      {cur && <ShopOrder doc={cur} />}
    </>
  );
}

function ShopOrder({ doc }) {
  const [run, st] = useAction();
  const ops = doc.data.operations ?? [];
  const [f, setF] = useState({ operation: ops[0]?.no ?? '', minutes: '', qty: '' });
  return (
    <>
      <Card title={`Order ${doc.number}`}>
        <Feedback state={st} />
        <p>Link: <Link className="mono" to={`${R}/prodorder/${doc.number}`}>{doc.number}</Link>. {doc.data.scheduledFinish ? `Scheduled to finish ${doc.data.scheduledFinish}.` : ''}</p>
        <form className="form-grid" aria-label="Confirm operation" onSubmit={async (e) => { e.preventDefault(); await run(() => dapi.act('PRODORDER', doc.number, 'confirm', { operation: Number(f.operation), minutes: f.minutes, qty: f.qty || undefined }), 'Operation confirmed.'); }}>
          <label>Operation<select style={big} aria-label="Confirm operation number" value={f.operation} onChange={(e) => setF({ ...f, operation: e.target.value })}>{ops.map((o) => <option key={o.no} value={o.no}>{o.no} {o.description}</option>)}</select></label>
          <label>Minutes worked<input style={big} inputMode="decimal" aria-label="Minutes worked" value={f.minutes} onChange={(e) => setF({ ...f, minutes: e.target.value })} /></label>
          <label>Pieces produced<input style={big} inputMode="decimal" aria-label="Pieces produced" value={f.qty} onChange={(e) => setF({ ...f, qty: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" style={big} disabled={st.busy}>Confirm</button></div>
        </form>
      </Card>
      <StepsCard doc={doc} />
      <DefectCard doc={doc} />
    </>
  );
}

function Capacity() {
  const [plant, setPlant] = useState('1010');
  const q = useQuery(() => pp.capacity(plant, '', 10), [plant]);
  return (
    <>
      <PageHeader title="Capacity and load" subtitle="Booked minutes against the hours of each work centre over the next ten working days (Monday to Friday). Orders are booked with Schedule on the production order." />
      <Card>
        <label className="inline"><span className="muted">Plant</span><input value={plant} onChange={(e) => setPlant(e.target.value)} aria-label="Plant filter" /></label>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No work centres in this plant.</Empty> : rows.map((w) => (
          <table key={w.workCentre} className="tbl compact" aria-label={`Load ${w.workCentre}`}>
            <caption>{w.workCentre} {w.name}</caption>
            <thead><tr><th>Date</th><th className="r">Capacity (min)</th><th className="r">Load (min)</th><th className="r">Utilisation</th></tr></thead>
            <tbody>{w.days.map((d) => <tr key={d.date}><td>{d.date}</td><td className="r num">{d.capacityMilli / 1000}</td><td className="r num">{d.loadMilli / 1000}</td><td className={`r num${d.overloaded ? ' neg' : ''}`}>{(d.utilisationBp / 100).toFixed(0)}%</td></tr>)}</tbody>
          </table>
        ))}</Async>
      </Card>
      <LevellingCard plant={plant} />
      <ResourceLoad plant={plant} />
    </>
  );
}

function ResourceLoad({ plant }) {
  const q = useQuery(() => pp.resourceCapacity(plant, '', 10), [plant]);
  return (
    <Async q={q}>{(rows) => rows.length === 0 ? null : (
      <Card title="Labour pools and tools">
        {rows.map((r) => (
          <table key={r.resource} className="tbl compact" aria-label={`Resource ${r.resource}`}>
            <caption>{r.resource} ({r.type.toLowerCase()})</caption>
            <thead><tr><th>Date</th><th className="r">Available (min)</th><th className="r">Booked (min)</th><th className="r">Utilisation</th></tr></thead>
            <tbody>{r.days.map((d) => <tr key={d.date}><td>{d.date}</td><td className="r num">{d.capacityMilli / 1000}</td><td className="r num">{d.loadMilli / 1000}</td><td className={`r num${d.overloaded ? ' neg' : ''}`}>{(d.utilisationBp / 100).toFixed(0)}%</td></tr>)}</tbody>
          </table>
        ))}
      </Card>
    )}</Async>
  );
}

const RULE_TEXT = { FIFO: 'First in, first out (order number)', EDD: 'Earliest due date', SPT: 'Shortest processing time', CRITICAL_RATIO: 'Critical ratio (time left over time needed)' };

function Sequencing() {
  const { can } = useAuth();
  const [plant, setPlant] = useState('1010');
  const [rule, setRule] = useState('EDD');
  const [tick, setTick] = useState(0);
  const [run, st] = useAction();
  const cmp = useQuery(() => pp.compareRules(plant, ''), [plant, tick]);
  const seq = useQuery(() => pp.sequence(plant, rule, ''), [plant, rule, tick]);
  return (
    <>
      <PageHeader title="Sequencing" subtitle="Orders not yet started are put in order by a dispatching rule and booked one after the other against the capacity that orders in progress leave. Compare the rules by lateness, then store the one you choose." />
      <Feedback state={st} />
      <Card>
        <label className="inline"><span className="muted">Plant</span><input value={plant} onChange={(e) => setPlant(e.target.value)} aria-label="Plant filter" /></label>{' '}
        <label className="inline"><span className="muted">Rule</span><select value={rule} aria-label="Sequencing rule" onChange={(e) => setRule(e.target.value)}>{Object.entries(RULE_TEXT).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></label>
        <Async q={cmp}>{(c) => (
          <table className="tbl compact" aria-label="Rule comparison"><thead><tr><th>Rule</th><th className="r">Days late in total</th><th className="r">Late orders</th><th>Last order finishes</th></tr></thead>
            <tbody>{c.results.map((r) => <tr key={r.rule}><td>{RULE_TEXT[r.rule]}{c.best === r.rule ? ' (best)' : ''}</td><td className="r num">{r.totalTardinessDays}</td><td className="r num">{r.lateOrders}</td><td>{r.makespanEnd ?? '-'}</td></tr>)}</tbody></table>
        )}</Async>
      </Card>
      <Card title={`Sequence by ${RULE_TEXT[rule]}`}>
        <Async q={seq}>{(s) => s.orders.length === 0 ? <Empty>No unstarted orders with operations in this plant.</Empty> : (
          <table className="tbl compact" aria-label="Sequence"><thead><tr><th>#</th><th>Order</th><th>Product</th><th>Due</th><th>Start</th><th>Finish</th><th className="r">Days late</th></tr></thead>
            <tbody>{s.orders.map((o, i) => <tr key={o.order}><td>{i + 1}</td><td><Link to={`${R}/prodorder/${o.order}`}>{o.order}</Link></td><td>{o.material}</td><td>{o.dueDate ?? '-'}</td><td>{o.start}</td><td>{o.finish}</td><td className={`r num${o.tardinessDays ? ' neg' : ''}`}>{o.tardinessDays}</td></tr>)}</tbody></table>
        )}</Async>
        {can('pp.schedule.run') && <p><button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => pp.applySequence({ plant, rule, from: '' }), 'Sequence stored on the orders.'); if (r) setTick((t) => t + 1); }}>Store this sequence on the orders</button></p>}
      </Card>
    </>
  );
}

function ScheduleCard({ doc }) {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [done, setDone] = useState(null);
  if (!can('pp.schedule.run') || !['CREATED', 'RELEASED', 'IN_PROGRESS'].includes(doc.status)) return null;
  const d = done ?? doc;
  return (
    <Card title="Schedule">
      <Feedback state={st} />
      <p>{d.data.scheduledStart ? <>Scheduled {d.data.scheduledStart} to <strong>{d.data.scheduledFinish}</strong> ({d.data.leadTimeDays} working days){d.data.scheduleLate ? ' - later than the due date' : ''}.</> : 'Not scheduled yet.'}</p>
      {d.data.scheduleMode && <p className="muted small">Mode {d.data.scheduleMode}{d.data.startInPast ? ' - the start date is already in the past' : ''}.</p>}
      <button className="btn" disabled={st.busy} onClick={async () => { const r = await run(() => pp.schedule(doc.number, ''), 'Scheduled.'); if (r) setDone(r); }}>Schedule against capacity</button>{' '}
      <button className="btn" disabled={st.busy} onClick={async () => { const r = await run(() => pp.scheduleBackward(doc.number, ''), 'Scheduled backward from the due date.'); if (r) setDone(r); }}>Schedule backward from the due date</button>
    </Card>
  );
}

function YieldCard({ doc }) {
  const { can } = useAuth();
  const q = useQuery(() => (can('pp.summary.read') ? pp.yield(doc.number) : Promise.resolve(null)), [doc.number, doc.version]);
  return (
    <Async q={q}>{(y) => !y || y.rows.every((r) => r.yieldBp == null) ? null : (
      <Card title="Yield and scrap by operation">
        <table className="tbl compact" aria-label="Yield by operation"><thead><tr><th>Operation</th><th>Work centre</th><th className="r">Produced</th><th className="r">Scrap</th><th className="r">Good</th><th className="r">Yield %</th></tr></thead>
          <tbody>{y.rows.map((r) => <tr key={r.operation}><td>{r.operation} {r.description}</td><td>{r.workCentre}</td><td className="r num">{r.producedMilli / 1000}</td><td className="r num">{r.scrapMilli / 1000}</td><td className="r num">{r.goodMilli / 1000}</td><td className="r num">{r.yieldBp == null ? '-' : (r.yieldBp / 100).toFixed(1)}</td></tr>)}</tbody></table>
        <p role="status">Rolled throughput yield {y.throughputYieldBp == null ? '-' : (y.throughputYieldBp / 100).toFixed(1)} %.</p>
      </Card>
    )}</Async>
  );
}

function VisionCard({ doc }) {
  const { can } = useAuth();
  const q = useQuery(() => (can('qm.visionresult.read') ? qm.visionByOrder(doc.number) : Promise.resolve([])), [doc.number]);
  if (!can('qm.visionresult.read')) return null;
  return (
    <Card title="Vision checkpoints">
      <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No vision checks recorded against this order.</Empty> : (
        <table className="tbl compact" aria-label="Vision checks"><thead><tr><th>Result</th><th>Checkpoint</th><th>Step</th><th>Verdict</th><th>Final</th></tr></thead>
          <tbody>{rows.map((r) => <tr key={r.number}><td><a className="mono" href={`#/qm/visionresult/${r.number}`}>{r.number}</a></td><td className="mono">{r.data.checkpoint}</td><td>{r.data.operation ?? r.data.processStep ?? '-'}</td><td>{r.data.verdict}</td><td>{r.data.finalVerdict ?? 'awaiting review'}</td></tr>)}</tbody></table>
      )}</Async>
    </Card>
  );
}

function InstructionDoc({ doc }) {
  const [open, setOpen] = useState(false);
  const docs = [...new Set([doc.data.document, ...(doc.data.lines ?? []).map((l) => l.document)].filter(Boolean))];
  const [which, setWhich] = useState(null);
  if (docs.length === 0) return null;
  return (
    <Card title="Drawings and models for this instruction">
      <p className="muted small">Shown in the browser from the latest PLM revision; no CAD licence is needed. STL, OBJ, glTF, DXF, PDF and images can be shown.</p>
      {docs.map((d) => <button key={d} className="btn" aria-label={`Show ${d}`} onClick={() => { setOpen(true); setWhich(d); }}>{d}</button>)}
      {open && which && <ModelViewer document={which} rev="latest" onClose={() => setOpen(false)} />}
    </Card>
  );
}

const extras = (doc, type) => {
  if (type.kind === 'WORKINSTR') return <InstructionDoc doc={doc} />;
  if (type.kind === 'MRPRUN') return <RunExtras doc={doc} />;
  if (type.kind === 'PLANORDER') return <PlanExtras doc={doc} />;
  if (type.kind === 'PRODORDER') return <><ScheduleCard doc={doc} /><OrderExtras doc={doc} /><CostSheetCard doc={doc} /><YieldCard doc={doc} /><VisionCard doc={doc} /><TravellerCard doc={doc} /></>;
  return null;
};

export default function PpApp() {
  return (
    <RequireAuth permission="pp.module.access">
      <Routes>
        <Route element={<ModuleShell title="Production Planning (PP)" tag="MRP, planned and production orders, confirmation, settlement" module="pp" nav={NAV} />}>
          <Route index element={<Navigate to="overview" replace />} />
          <Route path="overview" element={<Overview />} />
          <Route path="mrp" element={<MrpRun />} />
          <Route path="capacity" element={<Capacity />} />
          <Route path="sequencing" element={<Sequencing />} />
          <Route path="oee" element={<Oee />} />
          <Route path="alerts" element={<Alerts />} />
          <Route path="terminal" element={<Terminal />} />
          <Route path="shopfloor" element={<ShopFloor />} />
          <Route path="stock-requirements" element={<PpStockRequirements />} />
          <Route path="schedule-adherence" element={<PpScheduleAdherence />} />
          <Route path=":kind" element={<DocList module="pp" route={R} />} />
          <Route path=":kind/new" element={<DocForm module="pp" route={R} defaults={() => ({ currency: 'INR', docDate: today(), companyCode: '1000', plant: '1010', storageLocation: '0001' })} />} />
          <Route path=":kind/:number" element={<DocDetail module="pp" route={R} extras={extras} hideActions={['PLANORDER.convert', 'PRODORDER.op_start', 'PRODORDER.op_stop', 'PRODORDER.op_clear_clock']} />} />
          <Route path=":kind/:number/edit" element={<DocForm module="pp" route={R} />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
