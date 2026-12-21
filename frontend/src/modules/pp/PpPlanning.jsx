import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Async, Card, Empty } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { pp } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import Barcode from './Barcode.jsx';

const money = (v) => showValue({ type: 'MONEY' }, v);
const qty = (v) => showValue({ type: 'QTY' }, (v ?? 0) / 1000);
const min = (v) => `${((v ?? 0) / 1000).toFixed(1)}`;
const TYPE_TEXT = { CANCEL: 'Cancel', RESCHEDULE_IN: 'Bring forward', RESCHEDULE_OUT: 'Push out' };

/** MRP exception messages of a run (pp.mrp.exceptions_enabled). Messages only: no order is changed from here. */
export function ExceptionsCard({ doc }) {
  const ex = doc.data.exceptions;
  if (!Array.isArray(ex)) return null;
  return (
    <Card title="Exception messages">
      <p className="muted small">What a planner should look at for supply that already exists. Nothing was changed; the need date is the earliest date the product is needed in the plant.</p>
      {ex.length === 0 ? <Empty>No exception: existing supply matches the requirements.</Empty> : (
        <table className="tbl compact" aria-label="MRP exception messages">
          <thead><tr><th>Message</th><th>Supply</th><th>Product</th><th className="r">Open qty</th><th>Dated</th><th>Needed</th><th>Proposed</th></tr></thead>
          <tbody>{ex.map((x) => (
            <tr key={`${x.supplyNumber}/${x.type}/${x.material}`}>
              <td><span className={`badge${x.type === 'CANCEL' ? ' neg' : ''}`}>{TYPE_TEXT[x.type] ?? x.type}</span></td>
              <td className="mono">{x.supplyKind === 'Production order' ? <Link to={`/pp/prodorder/${x.supplyNumber}`}>{x.supplyNumber}</Link> : x.supplyKind === 'Firmed planned order' ? <Link to={`/pp/planorder/${x.supplyNumber}`}>{x.supplyNumber}</Link> : <Link to={`/mm/po/${x.supplyNumber}`}>{x.supplyNumber}</Link>}</td>
              <td className="mono">{x.material}</td><td className="r num">{qty(x.openQtyMilli)}</td><td>{x.supplyDate}</td><td>{x.needDate}</td><td>{x.proposedDate ?? ''}</td>
            </tr>
          ))}</tbody>
        </table>
      )}
    </Card>
  );
}

/** Collective conversion of the firmed (and optionally every open) planned order of a plant into production orders. */
export function ConvertAllCard({ plant }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  const [onlyFirmed, setOnlyFirmed] = useState(true);
  if (!can('pp.planorder.convert')) return null;
  return (
    <Card title="Convert planned orders together">
      <Feedback state={st} />
      <p className="muted small">Turns every firmed planned order of plant {plant} (and, if you untick the box, every open proposal of an MRP run) into a production order. Nothing is released, issued or posted by this step.</p>
      <label className="inline"><input type="checkbox" checked={onlyFirmed} onChange={(e) => setOnlyFirmed(e.target.checked)} aria-label="Only firmed planned orders" /> Only firmed planned orders</label>{' '}
      <button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => pp.convertAll(plant, onlyFirmed), 'Production orders created.'); if (r && r.length === 1) nav(`/pp/prodorder/${r[0].number}`); else if (r) nav('/pp/prodorder'); }}>Convert planned orders</button>
    </Card>
  );
}

/** Capacity levelling suggestions: which booking of which order could move to a day with room. Suggestions only (A-907). */
export function LevellingCard({ plant }) {
  const q = useQuery(() => pp.levelling(plant, '', 10), [plant]);
  return (
    <Async q={q}>{(d) => (
      <Card title="Levelling suggestions">
        <p className="muted small">For every overloaded work-centre day, the order that is due last gives way first. {d.note}</p>
        {d.suggestions.length === 0 && d.unresolved.length === 0 ? <Empty>No overloaded day in the next ten working days.</Empty> : (
          <>
            {d.suggestions.length > 0 && (
              <table className="tbl compact" aria-label="Levelling suggestions">
                <thead><tr><th>Work centre</th><th>Order</th><th>Operation</th><th>Move from</th><th>To</th><th className="r">Minutes</th><th>Due</th><th>Risk</th></tr></thead>
                <tbody>{d.suggestions.map((s) => (
                  <tr key={`${s.order}/${s.operation}/${s.fromDate}/${s.toDate}`}><td>{s.workCentre}</td><td className="mono"><Link to={`/pp/prodorder/${s.order}`}>{s.order}</Link></td><td>{s.operation}</td><td>{s.fromDate}</td><td>{s.toDate}</td><td className="r num">{min(s.minutesMilli)}</td><td>{s.dueDate ?? ''}</td><td>{s.lateRisk ? <span className="badge neg">Finishes after the due date</span> : ''}</td></tr>
                ))}</tbody>
              </table>
            )}
            {d.unresolved.length > 0 && (
              <table className="tbl compact" aria-label="Overload that could not be levelled">
                <caption>No room found within ten working days after the window</caption>
                <thead><tr><th>Work centre</th><th>Date</th><th className="r">Over by (min)</th></tr></thead>
                <tbody>{d.unresolved.map((u) => <tr key={`${u.workCentre}/${u.date}`}><td>{u.workCentre}</td><td>{u.date}</td><td className="r num neg">{min(u.overMilli)}</td></tr>)}</tbody>
              </table>
            )}
          </>
        )}
      </Card>
    )}</Async>
  );
}

/** Cost sheet of a production order: planned against actual, value, work in progress, scrap estimate and consistency findings (read only). */
export function CostSheetCard({ doc }) {
  if (doc.status === 'CREATED') return null;
  return <CostSheet doc={doc} />;
}

function CostSheet({ doc }) {
  const q = useQuery(() => pp.orderCost(doc.number), [doc.number, doc.version]);
  return (
    <Async q={q}>{(c) => (
      <Card title="Cost sheet">
        <p role="status">Material <span className="num">{money(c.materialValue)}</span> + activity <span className="num">{money(c.activityValue)}</span> = cost to date <strong className="num">{money(c.costToDate)}</strong>. Received value <span className="num">{money(c.receivedValue)}</span>, work in progress <span className="num">{money(c.wipValue)}</span>.{c.reversedConfirmations > 0 ? ` ${c.reversedConfirmations} confirmation(s) reversed.` : ''}</p>
        {c.scrapCostEstimate != null && <p role="status">Scrap {qty(c.scrapMilli)} carries about <strong className="num">{money(c.scrapCostEstimate)}</strong> (estimate: cost to date spread over everything produced; no separate scrap posting exists, A-902).</p>}
        <table className="tbl compact" aria-label="Components planned against actual">
          <thead><tr><th>Component</th><th className="r">Planned</th><th className="r">Issued</th><th className="r">Difference</th><th className="r">Value</th></tr></thead>
          <tbody>{c.components.map((x) => <tr key={x.component}><td className="mono">{x.component}</td><td className="r num">{qty(x.plannedMilli)}</td><td className="r num">{qty(x.issuedMilli)}</td><td className={`r num${x.varianceMilli > 0 ? ' neg' : ''}`}>{qty(x.varianceMilli)}</td><td className="r num">{money(x.issuedValue)}</td></tr>)}</tbody>
        </table>
        {c.operations.length > 0 && (
          <table className="tbl compact" aria-label="Operations planned against actual">
            <thead><tr><th>Operation</th><th>Work centre</th><th className="r">Planned min</th><th className="r">Confirmed min</th><th className="r">Difference</th><th className="r">Activity value</th></tr></thead>
            <tbody>{c.operations.map((o) => <tr key={o.no}><td>{o.no} {o.description}</td><td>{o.workCentre}</td><td className="r num">{min(o.plannedMinutesMilli)}</td><td className="r num">{min(o.confirmedMinutesMilli)}</td><td className="r num">{min(o.varianceMinutesMilli)}</td><td className="r num">{money(o.activityValue)}</td></tr>)}</tbody>
          </table>
        )}
        {c.findings.length > 0 && <ul aria-label="Consistency findings">{c.findings.map((f) => <li key={f}>{f}</li>)}</ul>}
        {c.settlement && <p className="muted small">Settlement {c.settlement}: material variance <span className="num">{money(c.materialVariance)}</span>, activity variance <span className="num">{money(c.activityVariance)}</span>{c.hadStandard ? '' : ' (no released estimate)'}.</p>}
      </Card>
    )}</Async>
  );
}

/** Printable traveller: one barcode per operation (order/operation), scanned at the terminal. */
export function TravellerCard({ doc }) {
  const ops = doc.data.operations ?? [];
  if (ops.length === 0) return null;
  return (
    <Card title="Traveller">
      <div className="no-print"><button className="btn" onClick={() => window.print()}>Print traveller</button> <span className="muted small">Scan the order code, or an operation code, at the shop-floor terminal.</span></div>
      <div className="traveller">
        <p><strong>{doc.number}</strong> {doc.data.material} x {qty(doc.data.qtyMilli)}, due {doc.data.dueDate ?? 'not set'}</p>
        <Barcode value={doc.number} />
        <table className="tbl compact" aria-label="Traveller operations">
          <thead><tr><th>Operation</th><th>Work centre</th><th className="r">Planned min</th><th>Scan</th></tr></thead>
          <tbody>{ops.map((o) => <tr key={o.no}><td>{o.no} {o.description}</td><td>{o.workCentre}</td><td className="r num">{min(o.plannedMinutesMilli)}</td><td><Barcode value={`${doc.number}/${o.no}`} unit={1.5} height={40} /></td></tr>)}</tbody>
        </table>
      </div>
    </Card>
  );
}
