import { useState } from 'react';
import { Async, Badge, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { useQuery } from '../../api.js';
import { showValue } from '../../docs/fields.js';
import { sdExt } from './sdExt.js';

const money = (v) => showValue({ type: 'MONEY' }, v);
const qty = (m) => (m == null ? '' : m / 1000);

/** Call-off tracking of a contract: target, called off, delivered, billed and remaining, with the call-off orders (SD-003). */
export function ContractStatus({ doc }) {
  const q = useQuery(() => (doc.status === 'DRAFT' ? Promise.resolve(null) : sdExt.contractStatus(doc.number)), [doc.number, doc.status, doc.version]);
  if (doc.status === 'DRAFT') return null;
  return (
    <Card title="Call-off tracking">
      <Async q={q}>{(s) => s && (
        <>
          <p role="status" aria-label="Contract summary">
            {s.kind === 'VALUE' ? 'Value contract' : 'Quantity contract'}: target <strong className="num">{money(s.targetValue)}</strong> {s.currency}, called off <strong className="num">{money(s.calledOffValue)}</strong> ({(s.utilisationBp / 100).toFixed(1)}%),
            delivered <span className="num">{money(s.deliveredValue)}</span>, billed <span className="num">{money(s.billedValue)}</span>, remaining <strong className="num">{money(s.remainingValue)}</strong>.
            {s.expired && <> <Badge tone="red">Validity ended {s.validTo}</Badge></>}
          </p>
          <table className="tbl compact" aria-label="Contract lines">
            <thead><tr><th>Material</th><th className="r">Target</th><th className="r">Called off</th><th className="r">Delivered</th><th className="r">Billed</th><th className="r">Remaining</th></tr></thead>
            <tbody>{s.lines.map((l) => (
              <tr key={l.material}><td className="mono">{l.material}</td><td className="r num">{qty(l.targetMilli)}</td><td className="r num">{qty(l.calledOffMilli)}</td><td className="r num">{qty(l.deliveredMilli)}</td><td className="r num">{qty(l.billedMilli)}</td><td className="r num">{qty(l.remainingMilli)}</td></tr>
            ))}</tbody>
          </table>
          {s.orders.length === 0 ? <Empty>No call-off orders yet. Create a sales order and name this contract.</Empty> : (
            <table className="tbl compact" aria-label="Call-off orders">
              <thead><tr><th>Order</th><th>Status</th><th className="r">Value</th><th>Counts</th></tr></thead>
              <tbody>{s.orders.map((o) => <tr key={o.order}><td className="mono">{o.order}</td><td><Badge>{o.status}</Badge></td><td className="r num">{money(o.amount)}</td><td>{o.counted ? 'yes' : 'draft'}</td></tr>)}</tbody>
            </table>
          )}
        </>
      )}</Async>
    </Card>
  );
}

/** Quote costing: a suggested price from the cost and margin of past deliveries (SD-010). Advice only; nothing is saved. */
export function QuoteCosting() {
  const [f, setF] = useState({ material: '', customer: '', qty: '', grade: '', company: '1000' });
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  return (
    <>
      <PageHeader title="Quote costing" subtitle="A suggested unit price from the cost and the margins of past sales (statistical baseline, not a trained model). Goods lines use the cost of goods of past deliveries; give a grade for an hourly service line and the cost is the cost rate of that grade. It is advice: review it before quoting." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Quote costing" onSubmit={async (e) => { e.preventDefault(); setRes(await run(() => sdExt.costing(f.material, f.customer, f.qty, f.grade, f.grade ? f.company : ''), 'Suggestion calculated.')); }}>
          <label>Material<input value={f.material} onChange={(e) => setF({ ...f, material: e.target.value })} /></label>
          <label>Customer (optional)<input value={f.customer} onChange={(e) => setF({ ...f, customer: e.target.value })} /></label>
          <label>Quantity (optional)<input className="amt" value={f.qty} onChange={(e) => setF({ ...f, qty: e.target.value })} /></label>
          <label>Grade (hourly service line; blank = goods)<input aria-label="Costing grade" value={f.grade} onChange={(e) => setF({ ...f, grade: e.target.value })} /></label>
          {f.grade && <label>Company code<input aria-label="Costing company" value={f.company} onChange={(e) => setF({ ...f, company: e.target.value })} /></label>}
          <div className="self-end"><button className="btn primary" disabled={st.busy || !f.material}>Suggest</button></div>
        </form>
        {res && (
          <>
            {res.status === 'NO_HISTORY' ? <p role="status" aria-label="Costing result"><Badge tone="gray">NO HISTORY</Badge> {res.notes.join(' ')}</p> : (
              <p role="status" aria-label="Costing result">Suggested unit price <strong className="num">{money(res.suggestedUnitPrice)}</strong> (range {money(res.lowUnitPrice)} to {money(res.highUnitPrice)}), unit cost <span className="num">{money(res.unitCost)}</span>,
                expected margin {(res.expectedMarginBp / 100).toFixed(1)}%. Cost basis {res.costBasis === 'GRADE_COST_RATE' ? `cost rate of grade ${res.grade} per hour` : 'cost of goods'}. Basis {res.basis}, {res.samples} past sale(s), confidence <Badge tone={res.confidence === 'HIGH' ? 'green' : 'brown'}>{res.confidence}</Badge>. {res.notes.join(' ')}</p>
            )}
            {res.history.length > 0 && (
              <table className="tbl compact" aria-label="Costing history">
                <thead><tr><th>Order</th><th>Customer</th><th className="r">Quantity</th><th className="r">Unit price</th><th className="r">Unit cost</th></tr></thead>
                <tbody>{res.history.map((h, i) => <tr key={i}><td className="mono">{h.order}</td><td className="mono">{h.customer}</td><td className="r num">{qty(h.qtyMilli)}</td><td className="r num">{money(h.unitPrice)}</td><td className="r num">{money(h.unitCost)}</td></tr>)}</tbody>
              </table>
            )}
          </>
        )}
      </Card>
    </>
  );
}

/** Periods of a recurring billing plan: billed (with the invoice), skipped, and what is still due (SD-004). */
export function SubscriptionPeriods({ doc }) {
  const periods = doc.data?.periods ?? [];
  if (doc.status === 'DRAFT') return null;
  return (
    <Card title="Billing periods">
      {periods.length === 0 ? <Empty>Nothing billed yet. Use "Bill the periods due".</Empty> : (
        <table className="tbl compact" aria-label="Billing periods">
          <thead><tr><th>Period</th><th>From</th><th>To</th><th>Status</th><th className="r">Net</th><th className="r">Tax</th><th>Invoice</th></tr></thead>
          <tbody>{periods.map((p) => (
            <tr key={p.index}><td className="num">{p.index + 1}</td><td>{p.from}</td><td>{p.to}{p.partial ? ' (part period)' : ''}</td><td><Badge tone={p.status === 'BILLED' ? 'green' : 'gray'}>{p.status}</Badge></td>
              <td className="r num">{money(p.net)}</td><td className="r num">{money(p.tax)}</td><td className="mono">{p.invoice ?? ''}</td></tr>
          ))}</tbody>
        </table>
      )}
    </Card>
  );
}

/** Bills every active plan with periods due (SD-004): the same action a scheduled job runs. */
export function RecurringRun() {
  const [asOf, setAsOf] = useState(new Date().toISOString().slice(0, 10));
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  return (
    <>
      <PageHeader title="Recurring billing run" subtitle="Invoices every active plan for the periods that start on or before the date. A period is never billed twice; each plan succeeds or fails on its own." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Recurring run" onSubmit={async (e) => { e.preventDefault(); setRes(await run(() => sdExt.runRecurring(asOf), 'Run finished.')); }}>
          <label>Bill periods starting on or before<input value={asOf} onChange={(e) => setAsOf(e.target.value)} placeholder="YYYY-MM-DD" /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !asOf}>Run billing</button></div>
        </form>
        {res && (res.length === 0 ? <p role="status" aria-label="Run result">Nothing was due.</p> : (
          <table className="tbl compact" aria-label="Run result">
            <thead><tr><th>Plan</th><th className="r">Periods billed</th><th>Outcome</th></tr></thead>
            <tbody>{res.map((r) => <tr key={r.plan}><td className="mono">{r.plan}</td><td className="r num">{r.invoices}</td><td>{r.error ? <Badge tone="red">{r.error}</Badge> : <Badge tone="green">Billed</Badge>}</td></tr>)}</tbody>
          </table>
        ))}
      </Card>
    </>
  );
}
