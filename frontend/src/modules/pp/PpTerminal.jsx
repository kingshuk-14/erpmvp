import { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { AmberState } from '../../components/amber.jsx';
import { invalidate, useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { docs, BASES, pp } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import ModelViewer from '../../components/ModelViewer.jsx';

const dapi = docs(BASES.pp);
const big = { minHeight: 56, minWidth: 56, fontSize: '1.15rem' };
const qty = (v) => showValue({ type: 'QTY' }, (v ?? 0) / 1000);
const mins = (v) => `${((v ?? 0) / 1000).toFixed(1)} min`;
const hhmm = (iso) => (iso ? new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : '');

/** Terminal is off (pp.terminal.enabled): the server says so with a 422; show the amber state, never an empty screen. */
const switchedOff = (e) => (e?.errors ?? []).some((x) => /switched off/.test(x));

/**
 * Shop-floor terminal (PP-004, PP-008): scan first. A keyboard-wedge scanner types the order number (or order/operation printed on the traveller) and Enter into the focused field;
 * a typed code works the same. Start and stop an operation clock (the minutes are measured), record work-instruction steps, issue a scanned component, report a defect.
 * Large touch targets; every action goes through the ordinary production-order actions, so rules, permissions and postings are the desk ones.
 */
export default function Terminal() {
  const { can } = useAuth();
  const [plant, setPlant] = useState('1010');
  const [code, setCode] = useState('');
  const [ctx, setCtx] = useState(null);
  const [opNo, setOpNo] = useState(null);
  const [scan, scanSt] = useAction();
  const [act, actSt] = useAction();
  const [f, setF] = useState({ qty: '', scrap: '', scrapReason: '', minutes: '' });
  const [vals, setVals] = useState({});
  const [issue, setIssue] = useState({ component: '', qty: '' });
  const [defect, setDefect] = useState({ qty: '1', reason: '', disposition: 'REWORK' });
  const [shown, setShown] = useState(null);
  const input = useRef(null), qtyRef = useRef(null);
  const queue = useQuery(() => pp.terminalQueue(plant, ''), [plant]);
  const alerts = useQuery(() => dapi.list('ALERT'), [plant]);

  useEffect(() => { input.current?.focus(); }, [ctx]);
  useEffect(() => { const t = setInterval(() => invalidate(), 30000); return () => clearInterval(t); }, []);

  const load = useCallback(async (c, wantedOp) => {
    const r = await pp.terminalResolve(c);
    setCtx(r);
    const open = r.operations.find((o) => o.running) ?? r.operations.find((o) => o.confirmedMinutesMilli < o.plannedMinutesMilli) ?? r.operations[0];
    setOpNo(wantedOp ?? r.selectedOperation ?? open?.no ?? null);
    return r;
  }, []);

  const onScan = async (e) => {
    e.preventDefault();
    const c = code.trim();
    setCode('');
    if (!c) return;
    // a scanned component of the loaded order fills the issue form instead of loading another order
    if (ctx && ctx.components.some((x) => x.component === c)) { setIssue({ component: c, qty: '' }); setTimeout(() => qtyRef.current?.focus(), 0); return; }
    await scan(() => load(c), `Loaded ${c}.`);
  };
  const after = (msg) => async () => { await act(async () => { const r = await msg(); await load(ctx.order, opNo); return r; }, 'Done.'); };
  const op = ctx?.operations.find((o) => o.no === opNo);
  const off = switchedOff(queue.error) || switchedOff({ errors: scanSt.errors });
  const openAlerts = (alerts.data ?? []).filter((a) => a.status === 'OPEN' && a.data.plant === plant);

  if (off) return (
    <>
      <PageHeader title="Shop-floor terminal" subtitle="Scan an order or operation, start and stop the operation clock, record work-instruction steps." />
      <Card><AmberState state="NOT_CONFIGURED" reason="The shop-floor terminal is switched off (configuration pp.terminal.enabled). Scanner hardware, tablets and offline use stay out of scope: typed or scanned-as-text input only (A-505, A-906)." /></Card>
    </>
  );

  return (
    <>
      <PageHeader title="Shop-floor terminal" subtitle="Scan or type an order number, or order/operation as printed on the traveller. A keyboard-wedge scanner needs nothing else: keep the scan field focused." />
      {openAlerts.length > 0 && <div className="alert" role="status"><strong>{openAlerts.length}</strong> open alert{openAlerts.length > 1 ? 's' : ''} in plant {plant}: {openAlerts.slice(0, 3).map((a) => a.data.message).join(' | ')} <Link to="/pp/alerts">Alerts</Link></div>}
      <Card>
        <form onSubmit={onScan} aria-label="Scan" className="form-grid">
          <label>Scan or type a code<input ref={input} style={{ ...big, fontSize: '1.4rem' }} aria-label="Scan or type a code" autoComplete="off" autoCapitalize="off" spellCheck="false" value={code} onChange={(e) => setCode(e.target.value)} /></label>
          <label>Plant<input style={big} aria-label="Terminal plant" value={plant} onChange={(e) => setPlant(e.target.value)} /></label>
          <div className="self-end"><button className="btn primary" style={big} disabled={scanSt.busy}>Load</button></div>
        </form>
        <Feedback state={scanSt} />
      </Card>

      {ctx && (
        <>
          <Card title={`Order ${ctx.order}`}>
            <Feedback state={actSt} />
            <p role="status" style={{ fontSize: '1.1rem' }}>
              <strong className="mono">{ctx.order}</strong> {ctx.material} x {qty(ctx.qtyMilli)} (received {qty(ctx.receivedMilli)}), due {ctx.dueDate ?? 'not set'}.{' '}
              <span className="badge">{ctx.status}</span>{ctx.orderType === 'REWORK' && <> <span className="badge neg">Rework</span></>}{' '}
              <Link to={`/pp/prodorder/${ctx.order}`}>Open at the desk</Link>
            </p>
            {!ctx.canWork && <div className="alert" role="alert">This order is {ctx.status}: nothing can be booked on it from the terminal.</div>}
            <div role="list" aria-label="Operations" style={{ display: 'flex', flexWrap: 'wrap', gap: 12 }}>
              {ctx.operations.map((o) => (
                <button key={o.no} role="listitem" className={`btn${o.no === opNo ? ' primary' : ''}`} style={{ ...big, minHeight: 72, flex: '1 1 240px', textAlign: 'left' }} onClick={() => setOpNo(o.no)} aria-pressed={o.no === opNo}>
                  {o.no} {o.description} ({o.workCentre})<br /><span className="small">{mins(o.confirmedMinutesMilli)} of {mins(o.plannedMinutesMilli)}{o.running ? ` | running since ${hhmm(o.running.startedAt)} (${o.running.by})` : ''}{o.stepsPending > 0 ? ` | ${o.stepsPending} step(s) open` : ''}</span>
                </button>
              ))}
            </div>
          </Card>

          {op && ctx.canWork && (
            <Card title={`Operation ${op.no} ${op.description}`}>
              {can('pp.prodorder.confirm') && !op.running && (
                <button className="btn primary" style={{ ...big, minHeight: 72 }} disabled={actSt.busy} onClick={after(() => dapi.act('PRODORDER', ctx.order, 'op_start', { operation: op.no }))}>Start operation {op.no}</button>
              )}
              {can('pp.prodorder.confirm') && op.running && (
                <form className="form-grid" aria-label="Stop and confirm" onSubmit={(e) => { e.preventDefault(); after(() => dapi.act('PRODORDER', ctx.order, 'op_stop', { operation: op.no, qty: f.qty || undefined, scrap: f.scrap || undefined, scrapReason: f.scrapReason || undefined, minutes: f.minutes || undefined }))(); }}>
                  <p role="status" style={{ gridColumn: '1 / -1' }}>Running since <strong>{hhmm(op.running.startedAt)}</strong> ({op.running.by}). The minutes are measured when you stop.</p>
                  <label>Pieces produced (good and scrap)<input style={big} inputMode="decimal" aria-label="Pieces produced" value={f.qty} onChange={(e) => setF({ ...f, qty: e.target.value })} /></label>
                  <label>Of which scrap<input style={big} inputMode="decimal" aria-label="Scrap pieces" value={f.scrap} onChange={(e) => setF({ ...f, scrap: e.target.value })} /></label>
                  <label>Scrap reason<input style={big} aria-label="Scrap reason" value={f.scrapReason} onChange={(e) => setF({ ...f, scrapReason: e.target.value })} /></label>
                  <label>Minutes (blank = measured)<input style={big} inputMode="decimal" aria-label="Minutes override" value={f.minutes} onChange={(e) => setF({ ...f, minutes: e.target.value })} /></label>
                  <div className="self-end"><button className="btn primary" style={{ ...big, minHeight: 72 }} disabled={actSt.busy}>Stop and confirm</button></div>
                  <div className="self-end"><button type="button" className="btn" style={big} disabled={actSt.busy} onClick={after(() => dapi.act('PRODORDER', ctx.order, 'op_clear_clock', { operation: op.no }))}>Clear the clock</button></div>
                </form>
              )}
              <h3>Work instruction</h3>
              {op.steps.length === 0 ? <Empty>No released work instruction for this operation.</Empty> : (
                <div role="list" aria-label="Work-instruction steps">
                  {op.steps.map((s) => {
                    const key = `${op.no}.${s.step}`;
                    return (
                      <div role="listitem" key={key} style={{ display: 'flex', gap: 12, alignItems: 'center', flexWrap: 'wrap', padding: '8px 0', borderBottom: '1px solid var(--line, #ddd)' }}>
                        <div style={{ flex: '1 1 260px', fontSize: '1.1rem' }}><strong>Step {s.step}</strong>{s.required ? ' (required)' : ''}<br />{s.text}{s.type === 'MEASURE' ? ` (${s.min ?? '-'} to ${s.max ?? '-'})` : ''}
                          {s.document && <> <button type="button" className="btn ghost" aria-label={`View document ${s.document} for step ${key}`} onClick={() => setShown(s.document)}>View {s.document}</button></>}</div>
                        <div data-testid={`tstep-${key}`}>{s.recorded ? (s.ok ? <span className="badge">Done {s.value}</span> : <span className="badge neg">Out of limits {s.value}</span>) : <span className="muted">Open</span>}</div>
                        {can('pp.prodorder.step') && (s.type === 'MEASURE'
                          ? <><input style={big} inputMode="decimal" aria-label={`Measured value ${key}`} value={vals[key] ?? ''} onChange={(e) => setVals({ ...vals, [key]: e.target.value })} /><button className="btn" style={big} disabled={actSt.busy} onClick={after(() => dapi.act('PRODORDER', ctx.order, 'record_step', { operation: op.no, step: s.step, value: vals[key] ?? '' }))}>Record {key}</button></>
                          : <button className="btn" style={big} disabled={actSt.busy} onClick={after(() => dapi.act('PRODORDER', ctx.order, 'record_step', { operation: op.no, step: s.step, done: true }))}>Done {key}</button>)}
                      </div>
                    );
                  })}
                </div>
              )}
              {shown && <ModelViewer document={shown} rev="latest" onClose={() => setShown(null)} />}
            </Card>
          )}

          {ctx.canWork && can('pp.prodorder.issue') && (
            <Card title="Issue components">
              <p className="muted small">Scan a component of this order, or pick it, enter the quantity (blank = everything still open) and issue. Components flagged for backflush are issued at receipt when pp.backflush.enabled is on.</p>
              <table className="tbl compact" aria-label="Components"><thead><tr><th>Component</th><th className="r">Planned</th><th className="r">Issued</th><th className="r">Open</th><th>Backflush</th></tr></thead>
                <tbody>{ctx.components.map((c) => <tr key={c.component}><td className="mono">{c.component}</td><td className="r num">{qty(c.plannedMilli)}</td><td className="r num">{qty(c.issuedMilli)}</td><td className="r num">{qty(c.openMilli)}</td><td>{c.backflush ? 'yes' : 'no'}</td></tr>)}</tbody></table>
              <form className="form-grid" aria-label="Issue a component" onSubmit={(e) => { e.preventDefault(); after(() => dapi.act('PRODORDER', ctx.order, 'issue', { component: issue.component || undefined, qty: issue.qty || undefined }))(); }}>
                <label>Component<select style={big} aria-label="Component to issue" value={issue.component} onChange={(e) => setIssue({ ...issue, component: e.target.value })}><option value="">Everything still open</option>{ctx.components.map((c) => <option key={c.component} value={c.component}>{c.component}</option>)}</select></label>
                <label>Quantity<input ref={qtyRef} style={big} inputMode="decimal" aria-label="Quantity to issue" value={issue.qty} onChange={(e) => setIssue({ ...issue, qty: e.target.value })} /></label>
                <div className="self-end"><button className="btn primary" style={big} disabled={actSt.busy}>Issue</button></div>
              </form>
            </Card>
          )}

          {ctx.canWork && can('pp.prodorder.defect') && op && (
            <Card title="Report a defect">
              <form className="form-grid" aria-label="Report a defect" onSubmit={(e) => { e.preventDefault(); after(() => pp.defect(ctx.order, { operation: op.no, qty: defect.qty, reason: defect.reason, disposition: defect.disposition }))(); }}>
                <label>Defective quantity<input style={big} inputMode="decimal" aria-label="Defective pieces" value={defect.qty} onChange={(e) => setDefect({ ...defect, qty: e.target.value })} /></label>
                <label>Reason<input style={big} aria-label="Defect reason at the terminal" value={defect.reason} onChange={(e) => setDefect({ ...defect, reason: e.target.value })} /></label>
                <label>Disposition<select style={big} aria-label="Defect disposition" value={defect.disposition} onChange={(e) => setDefect({ ...defect, disposition: e.target.value })}><option>REWORK</option><option>SCRAP</option></select></label>
                <div className="self-end"><button className="btn" style={big} disabled={actSt.busy}>Report defect on operation {op.no}</button></div>
              </form>
            </Card>
          )}
        </>
      )}

      <Card title={`Queue in plant ${plant}`}>
        <Async q={queue}>{(rows) => rows.length === 0 ? <Empty>No released orders with open operations.</Empty> : (
          <table className="tbl compact" aria-label="Operation queue"><thead><tr><th>Order</th><th>Operation</th><th>Work centre</th><th className="r">Confirmed / planned</th><th>Start</th><th>Due</th><th /></tr></thead>
            <tbody>{rows.map((r) => (
              <tr key={`${r.order}/${r.operation}`}>
                <td className="mono">{r.order}{r.rework ? ' (rework)' : ''}</td><td>{r.operation} {r.description}</td><td>{r.workCentre}</td>
                <td className="r num">{mins(r.confirmedMinutesMilli)} / {mins(r.plannedMinutesMilli)}</td><td>{r.schedStart ?? ''}</td><td>{r.late ? <span className="badge neg">Late {r.dueDate}</span> : r.dueDate ?? ''}{r.running ? <> <span className="badge">Running ({r.running.by})</span></> : ''}</td>
                <td><button className="btn" style={{ minHeight: 44 }} onClick={() => scan(() => load(r.code), `Loaded ${r.code}.`)}>Open {r.code}</button></td>
              </tr>
            ))}</tbody></table>
        )}</Async>
      </Card>
    </>
  );
}
