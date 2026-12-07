import { useState } from 'react';
import { Link, Navigate, Route, Routes, useNavigate } from 'react-router-dom';
import { Async, Badge, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { RequireAuth, useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { sd } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import { ContractStatus, QuoteCosting, RecurringRun, SubscriptionPeriods } from './SdExtPages.jsx';

const NAV = [
  ['/sd/open-orders', 'Open orders', 'sd.openorders.read'],
  ['/sd/quotation', 'Quotations', 'sd.quotation.read'],
  ['/sd/order', 'Sales orders', 'sd.order.read'],
  ['/sd/delivery', 'Deliveries', 'sd.delivery.read'],
  ['/sd/billing', 'Billing documents', 'sd.billing.read'],
  ['/sd/projbill', 'Project invoices', 'sd.projbill.read'],
  ['/sd/contract', 'Contracts', 'sd.contract.read'],
  ['/sd/subscription', 'Recurring billing plans', 'sd.subscription.read'],
  ['/sd/recurring-run', 'Recurring billing run', 'sd.subscription.bill'],
  ['/sd/return', 'Returns', 'sd.return.read'],
  ['/sd/credit_memo', 'Credit memos', 'sd.credit_memo.read'],
  ['/sd/condition', 'Pricing conditions', 'sd.condition.read'],
  ['/sd/pricing', 'Price simulator', 'sd.pricing.read'],
  ['/sd/costing', 'Quote costing', 'sd.costing.read'],
  ['/sd/credit', 'Credit exposure', 'sd.credit.read'],
  ['/sd/atp', 'Availability check', 'sd.atp.read'],
];
const R = '/sd';
const money = (v) => showValue({ type: 'MONEY' }, v);

function OpenOrders() {
  const q = useQuery(() => sd.openOrders(), []);
  return (
    <>
      <PageHeader title="Open orders" subtitle="Sales orders with quantity still to deliver or to bill." />
      <Card>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No open orders.</Empty> : (
          <table className="tbl compact" aria-label="Open orders">
            <thead><tr><th>Order</th><th>Status</th><th>Customer</th><th className="r">Value</th><th className="r">To deliver</th><th className="r">To bill</th><th>Credit</th></tr></thead>
            <tbody>{rows.map((o) => (
              <tr key={o.number}><td><Link className="mono" to={`${R}/order/${o.number}`}>{o.number}</Link></td><td><Badge>{o.status}</Badge></td><td className="mono">{o.customer}</td>
                <td className="r num">{money(o.amount)} {o.currency}</td><td className="r num">{o.toDeliverMilli / 1000}</td><td className="r num">{o.toBillMilli / 1000}</td>
                <td>{o.creditBlocked ? <Badge tone="red">Blocked</Badge> : <Badge tone="green">Clear</Badge>}</td></tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

function PriceSimulator() {
  const [f, setF] = useState({ material: '', customer: '', qty: '1', date: new Date().toISOString().slice(0, 10) });
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  return (
    <>
      <PageHeader title="Price simulator" subtitle="What the pricing conditions would give for a customer, material and quantity. Nothing is saved." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Simulate price" onSubmit={async (e) => { e.preventDefault(); setRes(await run(() => sd.simulate(f.material, f.customer, f.qty, f.date), 'Price calculated.')); }}>
          <label>Material<input value={f.material} onChange={(e) => setF({ ...f, material: e.target.value })} /></label>
          <label>Customer<input value={f.customer} onChange={(e) => setF({ ...f, customer: e.target.value })} /></label>
          <label>Quantity<input className="amt" value={f.qty} onChange={(e) => setF({ ...f, qty: e.target.value })} /></label>
          <label>Date<input value={f.date} onChange={(e) => setF({ ...f, date: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !f.material || !f.customer}>Simulate</button></div>
        </form>
        {res && (
          <>
            <p role="status">List price <strong className="num">{money(res.listUnitPrice)}</strong>, net price per unit <strong className="num">{money(res.netUnitPrice)}</strong>, line value <strong className="num">{money(res.lineValue)}</strong>.</p>
            {(res.steps ?? []).length > 0 && (
              <table className="tbl compact" aria-label="Pricing steps"><thead><tr><th>Step</th><th>Condition</th><th className="r">Per unit</th></tr></thead>
                <tbody>{res.steps.map((s, i) => <tr key={i}><td>{s.step}</td><td className="mono">{s.condition ?? ''}</td><td className="r num">{money(s.unitPrice ?? s.unitAmount ?? 0)}{s.basisPoints != null ? ` (${s.basisPoints / 100}%)` : ''}</td></tr>)}</tbody></table>
            )}
            {(res.considered ?? []).length > 0 && (
              <table className="tbl compact" aria-label="Conditions considered"><thead><tr><th>Condition</th><th>Type</th><th>Why</th></tr></thead>
                <tbody>{res.considered.map((c) => <tr key={c.condition}><td className="mono">{c.condition}</td><td>{c.type}</td><td>{c.result}</td></tr>)}</tbody></table>
            )}
          </>
        )}
      </Card>
    </>
  );
}

function CreditExposure() {
  const [f, setF] = useState({ customer: '', company: '1000' });
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  return (
    <>
      <PageHeader title="Credit exposure" subtitle="Receivable balance plus open orders against the credit limit set under Admin Console, Reference data (Credit profiles)." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Credit exposure" onSubmit={async (e) => { e.preventDefault(); setRes(await run(() => sd.credit(f.customer, f.company), 'Exposure calculated.')); }}>
          <label>Customer<input value={f.customer} onChange={(e) => setF({ ...f, customer: e.target.value })} /></label>
          <label>Company code<input value={f.company} onChange={(e) => setF({ ...f, company: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !f.customer}>Show</button></div>
        </form>
        {res && <table className="tbl compact" aria-label="Exposure"><tbody>{Object.entries(res).map(([k, v]) => <tr key={k}><th>{k}</th><td className="num">{typeof v === 'object' ? JSON.stringify(v) : String(v)}</td></tr>)}</tbody></table>}
      </Card>
    </>
  );
}

function Follow({ title, label, disabled, onGo, children, aria }) {
  const [run, st] = useAction();
  return (
    <Card title={title}>
      <Feedback state={st} />
      <form className="form-grid" aria-label={aria} onSubmit={async (e) => { e.preventDefault(); await onGo(run); }}>
        {children}
        <div className="self-end"><button className="btn" disabled={st.busy || disabled}>{label}</button></div>
      </form>
    </Card>
  );
}

function QuotationExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [sloc, setSloc] = useState('0001');
  if (!can('sd.flow.create') || !['SENT', 'ACCEPTED'].includes(doc.status)) return null;
  return (
    <Follow title="Follow-on documents" aria="Create sales order" label="Create sales order from this quotation" disabled={!sloc}
      onGo={async (run) => { const r = await run(() => sd.orderFromQuotation({ quotation: doc.number, storageLocation: sloc }), 'Sales order created.'); if (r) nav(`${R}/order/${r.number}`); }}>
      <label>Shipping storage location<input value={sloc} onChange={(e) => setSloc(e.target.value)} /></label>
    </Follow>
  );
}

function OrderExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [sloc, setSloc] = useState('');
  const d = doc.data ?? {};
  const deliverable = ['OPEN', 'PARTIALLY_DELIVERED'].includes(doc.status);
  return (
    <>
      {d.creditStatus && <div className={`alert ${d.creditBlocked ? 'error' : 'ok'}`} role="status">Credit check: <strong>{d.creditStatus}</strong>{d.creditExposure != null && <> · exposure {money(d.creditExposure)} against limit {money(d.creditLimit ?? 0)}</>}{d.creditBlocked && ' · delivery is blocked until the credit release is approved.'}</div>}
      {d.exportHold && <div className="alert error" role="status">Export hold: delivery is blocked until a compliance reviewer releases it ({(d.exportHits ?? []).map((h) => h.reason).join('; ')}).</div>}
      {d.atpShortage && <div className="alert error" role="status">Availability: at least one line is short of stock at confirmation.</div>}
      {can('sd.flow.create') && deliverable && (
        <Follow title="Follow-on documents" aria="Create delivery" label="Create delivery for the open quantity" disabled={false}
          onGo={async (run) => { const r = await run(() => sd.deliveryFromOrder({ order: doc.number, storageLocation: sloc || undefined }), 'Delivery created.'); if (r) nav(`${R}/delivery/${r.number}`); }}>
          <label>Storage location (blank = order's)<input value={sloc} onChange={(e) => setSloc(e.target.value)} /></label>
        </Follow>
      )}
    </>
  );
}

function DeliveryExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [tax, setTax] = useState('');
  if (!can('sd.flow.create') || doc.status !== 'POSTED') return null;
  const taxMinor = tax.trim() === '' ? undefined : Math.round(Number(tax) * 100);
  return (
    <Follow title="Follow-on documents" aria="Create billing" label="Create billing document for the unbilled quantity" disabled={false}
      onGo={async (run) => { const r = await run(() => sd.billingFromDelivery({ delivery: doc.number, taxAmount: taxMinor }), 'Billing document created.'); if (r) nav(`${R}/billing/${r.number}`); }}>
      <label>Output tax as entered (optional, not calculated)<input className="amt" value={tax} onChange={(e) => setTax(e.target.value)} placeholder="0.00" /></label>
    </Follow>
  );
}

function BillingExtras({ doc }) {
  const q = useQuery(() => (doc.status === 'POSTED' ? sd.paymentStatus(doc.number) : Promise.resolve(null)), [doc.number, doc.status, doc.version]);
  if (doc.status !== 'POSTED') return null;
  return (
    <Card title="Payment status">
      <Async q={q}>{(s) => s && <p role="status"><Badge tone={s.status === 'PAID' ? 'green' : s.status === 'PARTIALLY_PAID' ? 'brown' : 'gray'}>{s.status}</Badge> open <span className="num">{money(s.open)}</span> of <span className="num">{money(s.amount)}</span>. Apply customer receipts under Finance, Customer receipts.</p>}</Async>
    </Card>
  );
}

function ReturnExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [tax, setTax] = useState('');
  if (!can('sd.flow.create') || doc.status !== 'RECEIVED') return null;
  const taxMinor = tax.trim() === '' ? undefined : Math.round(Number(tax) * 100);
  return (
    <Follow title="Follow-on documents" aria="Create credit memo" label="Create credit memo for the returned goods" disabled={false}
      onGo={async (run) => { const r = await run(() => sd.creditMemoFromReturn({ returnDoc: doc.number, taxAmount: taxMinor }), 'Credit memo created.'); if (r) nav(`${R}/credit_memo/${r.number}`); }}>
      <label>Tax to credit as entered (optional)<input className="amt" value={tax} onChange={(e) => setTax(e.target.value)} placeholder="0.00" /></label>
    </Follow>
  );
}

const extras = (doc, type) => {
  if (type.kind === 'QUOTATION') return <QuotationExtras doc={doc} />;
  if (type.kind === 'ORDER') return <OrderExtras doc={doc} />;
  if (type.kind === 'DELIVERY') return <DeliveryExtras doc={doc} />;
  if (type.kind === 'BILLING') return <BillingExtras doc={doc} />;
  if (type.kind === 'RETURN') return <ReturnExtras doc={doc} />;
  if (type.kind === 'CONTRACT') return <ContractStatus doc={doc} />;
  if (type.kind === 'SUBSCRIPTION') return <SubscriptionPeriods doc={doc} />;
  return null;
};

function Atp() {
  const [f, setF] = useState({ material: '', plant: '1010', qty: '', requestedDate: '' });
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  return (
    <>
      <PageHeader title="Availability check" subtitle="When can a quantity be promised: now from free stock (stock minus reservations minus other open orders), on the date open purchase and production orders arrive, or when production could make it." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Availability" onSubmit={async (e) => { e.preventDefault(); setRes(await run(() => sd.atp(f.material, f.plant, f.qty, f.requestedDate), 'Checked.')); }}>
          <label>Material<input value={f.material} onChange={(e) => setF({ ...f, material: e.target.value })} /></label>
          <label>Plant<input value={f.plant} onChange={(e) => setF({ ...f, plant: e.target.value })} /></label>
          <label>Quantity<input className="amt" value={f.qty} onChange={(e) => setF({ ...f, qty: e.target.value })} /></label>
          <label>Requested date<input value={f.requestedDate} onChange={(e) => setF({ ...f, requestedDate: e.target.value })} placeholder="YYYY-MM-DD" /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !f.material || !f.qty}>Check</button></div>
        </form>
        {res && <p role="status" aria-label="Availability result"><Badge tone={res.status === 'SHORT' || res.status === 'LATE' ? 'red' : 'green'}>{res.status}</Badge> {res.date ? `Promise date ${res.date}.` : 'No date can be promised.'} Free now: {res.freeNowMilli / 1000}.{res.source ? ` Source: ${res.source}.` : ''}</p>}
      </Card>
    </>
  );
}

export default function SdApp() {
  return (
    <RequireAuth permission="sd.module.access">
      <Routes>
        <Route element={<ModuleShell title="Sales (SD)" tag="Pricing, orders, delivery, billing, returns" nav={NAV} />}>
          <Route index element={<Navigate to="open-orders" replace />} />
          <Route path="open-orders" element={<OpenOrders />} />
          <Route path="atp" element={<Atp />} />
          <Route path="atp" element={<Atp />} />
          <Route path="pricing" element={<PriceSimulator />} />
          <Route path="costing" element={<QuoteCosting />} />
          <Route path="recurring-run" element={<RecurringRun />} />
          <Route path="credit" element={<CreditExposure />} />
          <Route path=":kind" element={<DocList module="sd" route={R} />} />
          <Route path=":kind/new" element={<DocForm module="sd" route={R} defaults={() => ({ companyCode: '1000', currency: 'INR', docDate: new Date().toISOString().slice(0, 10) })} />} />
          <Route path=":kind/:number" element={<DocDetail module="sd" route={R} extras={extras} />} />
          <Route path=":kind/:number/edit" element={<DocForm module="sd" route={R} />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
