import { useEffect, useState } from 'react';
import { Navigate, Route, Routes, useNavigate } from 'react-router-dom';
import { Async, Badge, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { RequireAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { wm } from '../../docs/docApi.js';

import { W4_NAV, W4_KIND_NAV, W4_ACTION_NAV } from '../w4/specs.js';
import { w4Routes } from '../w4/pages.jsx';
const W4_ROUTES = w4Routes('wm');

const NAV = [
  ['/wm/binstock', 'Stock per bin', 'wm.binstock.read'],
  ['/wm/visibility', 'Live visibility', 'wm.visibility.read'],
  ['/wm/replenishment', 'Replenishment', 'wm.replen.read'],
  ['/wm/slotting', 'Slotting', 'wm.slotting.read'],
  ['/wm/kitting', 'Production kitting', 'wm.kit.read'],
  ['/wm/wave', 'Pick waves', 'wm.wave.read'],
  ['/wm/crossdock', 'Cross-dock candidates and dwell', 'wm.slotting.read'],
  ['/wm/xdock', 'Cross-dock', 'wm.xdock.read'],
  ['/wm/scansession', 'Scan sessions', 'wm.scansession.read'],
  ['/wm/cyclecount', 'Cycle count due', 'wm.scan.submit'],
  ['/wm/task', 'Transfer tasks', 'wm.task.read'],
  ['/wm/bin', 'Storage bins', 'wm.bin.read'],
  ['/wm/putaway', 'Putaway suggestion', 'wm.binstock.read'],
  ['/wm/picking', 'Picking', 'wm.pick.plan'],
  ...W4_NAV.wm.map(([p, l, perm]) => [p, l, perm]),
  ...(W4_ACTION_NAV.wm ?? []).map(([p, l, perm]) => [p, l, perm]),
  ...W4_KIND_NAV.wm,
];
const R = '/wm';

function Kitting() {
  const nav = useNavigate();
  const [order, setOrder] = useState('');
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  const q = (m) => (m == null ? '' : m / 1000);
  const tone = { ISSUED: 'gray', STAGED: 'green', PICKING: 'brown', PARTIALLY_KITTED: 'brown', NOT_KITTED: 'red' };
  return (
    <>
      <PageHeader title="Production kitting" subtitle="Stage a released production order's components in the issue bin: a pick wave is created for what is still missing, picked on the floor, and the order then issues the staged stock." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Kit lookup" onSubmit={async (e) => { e.preventDefault(); setRes(await run(() => wm.kitStatus(order), 'Loaded.')); }}>
          <label>Production order<input value={order} onChange={(e) => setOrder(e.target.value)} placeholder="PRD-0000001" /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !order}>Show kit status</button></div>
        </form>
      </Card>
      {res && (
        <Card title={`Order ${res.order} (${res.status}), ${res.plant}/${res.storageLocation}${res.managed ? '' : ' (no bins: kitting not possible)'}`}>
          <table className="tbl compact" aria-label="Kit status"><thead><tr><th>Component</th><th className="r">Planned</th><th className="r">Kitted</th><th className="r">Picked</th><th className="r">Issued</th><th className="r">Still to kit</th><th>State</th></tr></thead>
            <tbody>{res.lines.map((l) => <tr key={l.component}><td className="mono">{l.component}</td><td className="r num">{q(l.plannedMilli)}</td><td className="r num">{q(l.kittedMilli)}</td><td className="r num">{q(l.pickedMilli)}</td><td className="r num">{q(l.issuedMilli)}</td><td className="r num">{q(l.toKitMilli)}</td><td><Badge tone={tone[l.state]}>{l.state}</Badge></td></tr>)}</tbody></table>
          <p role="status" aria-label="Kit result">{res.kitComplete ? 'The kit is complete and staged: issue the components from the production order.' : 'The kit is not complete.'}</p>
          {res.lines.some((l) => l.toKitMilli > 0) && <button className="btn primary" disabled={st.busy} onClick={async () => { const w = await run(() => wm.kitWave(order), 'Kit wave created.'); if (w) nav(`${R}/wave/${w.number}`); }}>Create kit wave for the missing components</button>}
        </Card>
      )}
    </>
  );
}

function BinStock() {
  const [f, setF] = useState({ plant: '', storageLocation: '', material: '' });
  const q = useQuery(() => wm.binStock(f.plant, f.storageLocation, f.material), [f.plant, f.storageLocation, f.material]);
  return (
    <>
      <PageHeader title="Stock per bin" subtitle="Quantities in each storage bin, with what open tasks have reserved." />
      <Card>
        <div className="actions">
          {['plant', 'storageLocation', 'material'].map((k) => (
            <label key={k} className="inline"><span className="muted">{k === 'storageLocation' ? 'Storage location' : k[0].toUpperCase() + k.slice(1)}</span><input value={f[k]} onChange={(e) => setF({ ...f, [k]: e.target.value })} aria-label={`${k} filter`} /></label>
          ))}
        </div>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No stock in warehouse-managed locations.</Empty> : (
          <table className="tbl compact" aria-label="Bin stock">
            <thead><tr><th>Plant</th><th>Location</th><th>Bin</th><th>Role</th><th>Material</th><th className="r">Quantity</th><th className="r">Reserved out</th><th className="r">Available</th></tr></thead>
            <tbody>{rows.map((r) => (
              <tr key={`${r.plant}|${r.storageLocation}|${r.bin}|${r.material}`}><td>{r.plant}</td><td>{r.storageLocation}</td><td className="mono">{r.bin}</td><td><Badge>{r.role}</Badge></td><td className="mono">{r.material}</td>
                <td className="r num">{r.qtyMilli / 1000}</td><td className="r num">{r.reservedOutMilli / 1000}</td><td className="r num">{r.availableMilli / 1000}</td></tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

function Putaway() {
  const [f, setF] = useState({ plant: '', storageLocation: '', material: '', qty: '' });
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  return (
    <>
      <PageHeader title="Putaway suggestion" subtitle="Which storage bin(s) the configured putaway strategies would choose for a quantity: one bin, or the quantity split over several when none can take it all (nothing is written)." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Putaway" onSubmit={async (e) => { e.preventDefault(); setRes(await run(() => wm.putawayPlan(f.plant, f.storageLocation, f.material, f.qty), 'Plan ready.')); }}>
          <label>Plant<input value={f.plant} onChange={(e) => setF({ ...f, plant: e.target.value })} /></label>
          <label>Storage location<input value={f.storageLocation} onChange={(e) => setF({ ...f, storageLocation: e.target.value })} /></label>
          <label>Material<input value={f.material} onChange={(e) => setF({ ...f, material: e.target.value })} /></label>
          <label>Quantity<input className="amt" value={f.qty} onChange={(e) => setF({ ...f, qty: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy}>Suggest</button></div>
        </form>
        {res && (
          <table className="tbl compact" aria-label="Putaway plan">
            <thead><tr><th>Bin</th><th className="r">Quantity</th><th>Strategy</th><th>Why</th></tr></thead>
            <tbody>{res.map((l, i) => <tr key={i}><td className="mono">{l.bin || 'no bin'}</td><td className="r num">{l.qtyMilli / 1000}</td><td>{l.strategy}</td><td>{l.reason}</td></tr>)}</tbody>
          </table>
        )}
      </Card>
    </>
  );
}

function Picking() {
  const [f, setF] = useState({ plant: '', storageLocation: '', material: '', qty: '', reference: '' });
  const [run, st] = useAction();
  const [plan, setPlan] = useState(null);
  const [tasks, setTasks] = useState(null);
  const body = { plant: f.plant, storageLocation: f.storageLocation, material: f.material, qty: f.qty, reference: f.reference };
  return (
    <>
      <PageHeader title="Picking" subtitle="Plan which bins to pick from (FIFO or largest first, per storage type), then create the pick tasks. Confirm each task under Transfer tasks." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Pick" onSubmit={async (e) => { e.preventDefault(); setTasks(null); setPlan(await run(() => wm.pickPlan(body), 'Plan ready.')); }}>
          <label>Plant<input value={f.plant} onChange={(e) => setF({ ...f, plant: e.target.value })} /></label>
          <label>Storage location<input value={f.storageLocation} onChange={(e) => setF({ ...f, storageLocation: e.target.value })} /></label>
          <label>Material<input value={f.material} onChange={(e) => setF({ ...f, material: e.target.value })} /></label>
          <label>Quantity<input className="amt" value={f.qty} onChange={(e) => setF({ ...f, qty: e.target.value })} /></label>
          <label>Reference<input value={f.reference} onChange={(e) => setF({ ...f, reference: e.target.value })} placeholder="delivery or order" /></label>
          <div className="self-end"><button className="btn" disabled={st.busy}>Plan pick</button></div>
        </form>
        {plan && (
          <>
            <table className="tbl compact" aria-label="Pick plan"><thead><tr><th>From bin</th><th className="r">Quantity</th><th>Strategy</th></tr></thead>
              <tbody>{plan.map((l) => <tr key={l.fromBin}><td className="mono">{l.fromBin}</td><td className="r num">{l.qtyMilli / 1000}</td><td>{l.strategy}</td></tr>)}</tbody></table>
            <button className="btn primary" disabled={st.busy} onClick={async () => setTasks(await run(() => wm.pick(body), 'Pick tasks created.'))}>Create pick tasks</button>
          </>
        )}
        {tasks && <p role="status">Created {tasks.map((t) => t.number).join(', ')}.</p>}
      </Card>
    </>
  );
}


const Where = ({ f, setF }) => (
  <>
    {[['plant', 'Plant'], ['storageLocation', 'Storage location']].map(([k, l]) => <label key={k}>{l}<input value={f[k]} onChange={(e) => setF({ ...f, [k]: e.target.value })} /></label>)}
  </>
);
const q = (n) => (n / 1000).toString();

function Visibility() {
  const [f, setF] = useState({ plant: '', storageLocation: '', material: '' });
  const [live, setLive] = useState(false);
  const [data, setData] = useState(null);
  const [err, setErr] = useState('');
  const load = () => wm.visibility(f.plant, f.storageLocation, f.material).then((d) => { setData(d); setErr(''); }).catch((e) => setErr(e.message ?? String(e)));
  useEffect(() => { load(); }, [f.plant, f.storageLocation, f.material]);
  useEffect(() => { if (!live) return undefined; const t = setInterval(load, 3000); return () => clearInterval(t); }, [live, f.plant, f.storageLocation, f.material]);
  return (
    <>
      <PageHeader title="Live inventory visibility" subtitle="Quantities by receiving, storage and issue bin, computed from the bin stock on every refresh, with the latest confirmed movements." />
      <Card>
        <div className="actions">
          {['plant', 'storageLocation', 'material'].map((k) => (
            <label key={k} className="inline"><span className="muted">{k === 'storageLocation' ? 'Storage location' : k[0].toUpperCase() + k.slice(1)}</span><input value={f[k]} onChange={(e) => setF({ ...f, [k]: e.target.value })} aria-label={`${k} filter`} /></label>
          ))}
          <label className="inline"><input type="checkbox" checked={live} onChange={(e) => setLive(e.target.checked)} aria-label="Live refresh" /> Live (refresh every 3 s)</label>
          <button className="btn" onClick={load}>Refresh now</button>
        </div>
        {err && <p role="alert">{err}</p>}
        {data && <p className="muted" aria-label="As of">As of {data.asOf}</p>}
        {data && (data.positions.length === 0 ? <Empty>No stock in warehouse-managed locations.</Empty> : (
          <table className="tbl compact" aria-label="Inventory positions">
            <thead><tr><th>Plant</th><th>Location</th><th>Material</th><th className="r">Receiving</th><th className="r">Storage</th><th className="r">Issue staging</th><th className="r">On hand</th><th className="r">Reserved out</th><th className="r">Available</th></tr></thead>
            <tbody>{data.positions.map((r) => <tr key={`${r.plant}|${r.storageLocation}|${r.material}`}><td>{r.plant}</td><td>{r.storageLocation}</td><td className="mono">{r.material}</td><td className="r num">{q(r.receivingMilli)}</td><td className="r num">{q(r.storageMilli)}</td><td className="r num">{q(r.issuingMilli)}</td><td className="r num">{q(r.onHandMilli)}</td><td className="r num">{q(r.reservedOutMilli)}</td><td className="r num">{q(r.availableMilli)}</td></tr>)}</tbody>
          </table>
        ))}
        {data && data.recent.length > 0 && (
          <>
            <h3>Latest movements</h3>
            <table className="tbl compact" aria-label="Recent movements"><thead><tr><th>Task</th><th>Type</th><th>Material</th><th className="r">Quantity</th><th>From</th><th>To</th><th>When</th></tr></thead>
              <tbody>{data.recent.map((m) => <tr key={m.task}><td className="mono">{m.task}</td><td>{m.type}</td><td className="mono">{m.material}</td><td className="r num">{q(m.qtyMilli)}</td><td>{m.fromBin}</td><td>{m.toBin}</td><td>{m.at}</td></tr>)}</tbody></table>
          </>
        )}
      </Card>
    </>
  );
}

function Replenishment() {
  const [f, setF] = useState({ plant: '', storageLocation: '' });
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  const [made, setMade] = useState(null);
  const [company, setCompany] = useState('1000');
  const [pr, setPr] = useState(null);
  return (
    <>
      <PageHeader title="Replenishment suggestions" subtitle="Demand-driven: reorder point from the mean and spread of daily picks (statistical baseline; a forecast provider can be selected in the configuration), and refills of fixed pick-face bins from reserve bins. Nothing is ordered or moved until you create tasks." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Replenishment" onSubmit={async (e) => { e.preventDefault(); setMade(null); setRes(await run(() => wm.replenishment(f.plant, f.storageLocation), 'Suggestions ready.')); }}>
          <Where f={f} setF={setF} />
          <div className="self-end"><button className="btn primary" disabled={st.busy}>Suggest</button></div>
        </form>
        {res && (
          <>
            <p className="muted">Provider {res.provider}, {res.lookbackDays} days of demand. {res.notes.join(' ')}</p>
            {res.suggestions.length === 0 ? <Empty>Nothing needs replenishing.</Empty> : (
              <table className="tbl compact" aria-label="Replenishment suggestions">
                <thead><tr><th>Kind</th><th>Material</th><th className="r">Position</th><th className="r">Reorder point</th><th className="r">Suggested</th><th>From</th><th>To</th><th>Why</th></tr></thead>
                <tbody>{res.suggestions.map((s, i) => <tr key={i}><td>{s.kind}</td><td className="mono">{s.material}</td><td className="r num">{q(s.positionMilli)}</td><td className="r num">{s.kind === 'REORDER' ? q(s.reorderPointMilli) : ''}</td><td className="r num">{q(s.suggestedQtyMilli)}</td><td>{s.fromBin}</td><td>{s.toBin}</td><td className="small">{s.rationale}</td></tr>)}</tbody>
              </table>
            )}
            {res.suggestions.some((s) => s.kind === 'PICKFACE') && <button className="btn" disabled={st.busy} onClick={async () => setMade(await run(() => wm.refill({ plant: f.plant, storageLocation: f.storageLocation }), 'Refill tasks created.'))}>Create refill transfer tasks</button>}
            {made && <p role="status">Created {made.map((t) => t.number).join(', ')}. Confirm them under Transfer tasks.</p>}
            {res.suggestions.some((s) => s.kind === 'REORDER') && <>{' '}<input aria-label="Requisition company code" value={company} onChange={(e) => setCompany(e.target.value)} placeholder="Company code" size={6} /> <button className="btn" disabled={st.busy || !company} onClick={async () => { const d = await run(() => wm.requisition({ plant: f.plant, storageLocation: f.storageLocation, companyCode: company }), 'Requisition created.'); if (d) setPr(d.number); }}>Create purchase requisition</button></>}
            {pr && <p role="status">Draft purchase requisition {pr} created; a buyer approves it in Materials Management.</p>}
          </>
        )}
      </Card>
    </>
  );
}

function Slotting() {
  const [f, setF] = useState({ plant: '', storageLocation: '' });
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  const [done, setDone] = useState(null);
  return (
    <>
      <PageHeader title="Slotting recommendations" subtitle="Fast movers (class A: the first 80 % of picks) belong in the bins nearest the issue area. Based on confirmed picks in the look-back window and the bin sequence. The moves are carried out by transfer tasks that you create here and confirm on the floor." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Slotting" onSubmit={async (e) => { e.preventDefault(); setRes(await run(() => wm.slotting(f.plant, f.storageLocation), 'Recommendations ready.')); }}>
          <Where f={f} setF={setF} />
          <div className="self-end"><button className="btn primary" disabled={st.busy}>Recommend</button></div>
        </form>
        {res && (
          <>
            <p className="muted">{res.pickTasks} confirmed pick tasks in the last {res.lookbackDays} days. {res.notes.join(' ')}</p>
            {res.recommendations.length === 0 ? <Empty>No material needs a different bin.</Empty> : (
              <table className="tbl compact" aria-label="Slotting recommendations">
                <thead><tr><th>Material</th><th>Class</th><th className="r">Picks</th><th>Now in</th><th>Better bin</th><th>Action</th><th>Why</th></tr></thead>
                <tbody>{res.recommendations.map((r) => <tr key={r.material}><td className="mono">{r.material}</td><td><Badge>{r.abcClass}</Badge></td><td className="r num">{r.picks}</td><td>{r.currentBin}</td><td>{r.suggestedBin}</td><td>{r.action}{r.occupant ? ` with ${r.occupant}` : ''}</td><td className="small">{r.reason}</td></tr>)}</tbody>
              </table>
            )}
            {res.recommendations.some((r) => r.action === 'MOVE' || r.action === 'SWAP') && <button className="btn" disabled={st.busy} onClick={async () => setDone(await run(() => wm.slottingExecute({ plant: f.plant, storageLocation: f.storageLocation, materials: [] }), 'Slotting tasks created.'))}>Create the transfer tasks for these moves</button>}
            {done && <p role="status">Created {done.tasks.join(', ')}{done.skipped.length ? `; skipped ${done.skipped.length}` : ''}. Confirm them under Transfer tasks, in the order listed.</p>}
          </>
        )}
      </Card>
    </>
  );
}

function CrossDockInsight() {
  const [f, setF] = useState({ plant: '', storageLocation: '' });
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  return (
    <>
      <PageHeader title="Cross-dock candidates and dwell" subtitle="Goods waiting for putaway that an open pick wave needs (candidates), and allocated cross-docks whose dock-to-dock move is still open past the dwell limit. Outbound demand is read from open pick waves only." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Cross-dock insight" onSubmit={async (e) => { e.preventDefault(); const [c, d] = await Promise.all([run(() => wm.crossDockCandidates(f.plant, f.storageLocation), 'Loaded.'), wm.crossDockDwell(f.plant, f.storageLocation)]); setRes({ c, d }); }}>
          <Where f={f} setF={setF} />
          <div className="self-end"><button className="btn primary" disabled={st.busy}>Show</button></div>
        </form>
        {res && (
          <>
            {res.c.length === 0 ? <Empty>No waiting receipt matches an open wave.</Empty> : (
              <table className="tbl compact" aria-label="Cross-dock candidates"><thead><tr><th>Material</th><th>Receipt</th><th>Outbound</th><th>Wave</th><th className="r">Quantity</th></tr></thead>
                <tbody>{res.c.map((x, i) => <tr key={i}><td className="mono">{x.material}</td><td>{x.inboundRef}</td><td>{x.outboundRef}</td><td>{x.wave}</td><td className="r num">{q(x.qtyMilli)}</td></tr>)}</tbody></table>
            )}
            <p role="status">{res.d.open} allocated cross-dock(s) waiting for the move; {res.d.overdue} over the limit of {res.d.limitHours} h.</p>
            {res.d.rows.length > 0 && <table className="tbl compact" aria-label="Cross-dock dwell"><thead><tr><th>Cross-dock</th><th>Task</th><th>Material</th><th>Outbound</th><th className="r">Hours open</th><th>State</th></tr></thead>
              <tbody>{res.d.rows.map((x) => <tr key={x.crossDock}><td>{x.crossDock}</td><td>{x.task}</td><td className="mono">{x.material}</td><td>{x.outbound}</td><td className="r">{x.ageHours}</td><td>{x.overdue ? 'OVERDUE' : 'ok'}</td></tr>)}</tbody></table>}
          </>
        )}
      </Card>
    </>
  );
}

function CycleCount() {
  const [f, setF] = useState({ plant: '', storageLocation: '' });
  const [run, st] = useAction();
  const [rows, setRows] = useState(null);
  return (
    <>
      <PageHeader title="Cycle count due" subtitle="Storage bins not counted within the configured interval, oldest first. Count them with the scanner screen (/m/scan) in a COUNT scan session." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Count due" onSubmit={async (e) => { e.preventDefault(); setRows(await run(() => wm.countDue(f.plant, f.storageLocation), 'Loaded.')); }}>
          <Where f={f} setF={setF} />
          <div className="self-end"><button className="btn primary" disabled={st.busy}>Show</button></div>
        </form>
        {rows && (rows.length === 0 ? <Empty>No bin is due.</Empty> : (
          <table className="tbl compact" aria-label="Bins due"><thead><tr><th>Bin</th><th>Last counted</th><th className="r">Days since</th></tr></thead>
            <tbody>{rows.map((r) => <tr key={r.bin}><td className="mono">{r.bin}</td><td>{r.lastCounted || 'never'}</td><td className="r num">{r.daysSince < 0 ? '' : r.daysSince}</td></tr>)}</tbody></table>
        ))}
      </Card>
    </>
  );
}

const Table = ({ label, rows, cols }) => (
  <Card title={label}>
    <table className="tbl compact" aria-label={label}>
      <thead><tr>{cols.map(([, h]) => <th key={h}>{h}</th>)}</tr></thead>
      <tbody>{rows.map((r, i) => <tr key={i}>{cols.map(([k, , fmt]) => <td key={k}>{fmt ? fmt(r[k]) : String(r[k] ?? '')}</td>)}</tr>)}</tbody>
    </table>
  </Card>
);

function extras(doc) {
  const d = doc.data ?? {};
  return (
    <>
      {Array.isArray(d.events) && d.events.length > 0 && <Table label="Scan events" rows={d.events} cols={[['at', 'At'], ['source', 'Source'], ['bin', 'Bin'], ['material', 'Material'], ['qty', 'Qty'], ['result', 'Result'], ['message', 'Message']]} />}
      {Array.isArray(d.variances) && <Table label="Count variances" rows={d.variances} cols={[['bin', 'Bin'], ['material', 'Material'], ['bookMilli', 'Book', q], ['countedMilli', 'Counted', q], ['diffMilli', 'Difference', q], ['diffBp', 'Difference bp'], ['status', 'Status']]} />}
      {Array.isArray(d.route) && <Table label="Pick route" rows={d.route} cols={[['sequence', 'Sequence'], ['bin', 'Bin'], ['material', 'Material'], ['qty', 'Quantity'], ['task', 'Task']]} />}
      {Array.isArray(d.sortList) && <Table label="Sort list" rows={d.sortList} cols={[['reference', 'Order or delivery'], ['material', 'Material'], ['qty', 'Quantity']]} />}
    </>
  );
}

export default function WmApp() {
  return (
    <RequireAuth permission="wm.module.access">
      <Routes>
        <Route element={<ModuleShell title="Warehouse (WM)" tag="Bins, putaway, picking, transfer tasks" module="wm" nav={NAV} />}>
          <Route index element={<Navigate to="binstock" replace />} />
          <Route path="binstock" element={<BinStock />} />
          <Route path="putaway" element={<Putaway />} />
          <Route path="picking" element={<Picking />} />
          <Route path="visibility" element={<Visibility />} />
          <Route path="replenishment" element={<Replenishment />} />
          <Route path="slotting" element={<Slotting />} />
          <Route path="crossdock" element={<CrossDockInsight />} />
          <Route path="kitting" element={<Kitting />} />
          <Route path="cyclecount" element={<CycleCount />} />
          {W4_ROUTES.map(([p, Page]) => <Route key={p} path={p} element={<Page />} />)}
          <Route path=":kind" element={<DocList module="wm" route={R} />} />
          <Route path=":kind/new" element={<DocForm module="wm" route={R} />} />
          <Route path=":kind/:number" element={<DocDetail module="wm" route={R} extras={extras} />} />
          <Route path=":kind/:number/edit" element={<DocForm module="wm" route={R} />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
