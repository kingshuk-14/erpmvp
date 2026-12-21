import { useState } from 'react';
import { Link, Navigate, Route, Routes, useNavigate, useParams } from 'react-router-dom';
import { Async, Badge, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { RequireAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { showValue } from '../../docs/fields.js';
import { custPortal } from './sdExt.js';
import { auth } from '../../platform/platformApi.js';

const NAV = [
  ['/customer-portal/orders', 'My orders', 'sd.portal.orders'],
  ['/customer-portal/account', 'My account', 'sd.portal.account'],
  ['/customer-portal/tickets', 'Service tickets', 'sd.portal.tickets'],
];
const R = '/customer-portal';
const money = (v) => showValue({ type: 'MONEY' }, v);
const qty = (m) => (m == null ? '' : m / 1000);
const tone = (s) => (['SHIPPED', 'DELIVERED', 'CLOSED', 'PAID', 'RESOLVED'].includes(s) ? 'green' : ['CANCELLED'].includes(s) ? 'red' : ['OPEN', 'PARTIALLY_PAID', 'BEING_PICKED', 'PARTIALLY_DELIVERED', 'IN_PROGRESS'].includes(s) ? 'brown' : 'gray');

function ChangePassword({ required, onDone }) {
  const [cur, setCur] = useState('');
  const [next, setNext] = useState('');
  const [msg, setMsg] = useState(null);
  const submit = async (e) => {
    e.preventDefault();
    try { await auth.changePassword(cur, next); setCur(''); setNext(''); setMsg({ ok: true, text: 'Password changed.' }); onDone?.(); }
    catch (err) { setMsg({ ok: false, text: err?.message ?? 'The password was not changed.' }); }
  };
  return (
    <Card title={required ? 'Choose your own password' : 'Change password'}>
      {required && <p role="alert">The password you were given is for the first sign-in only. Choose your own password before you use the portal; until then no orders, invoices or tickets are shown.</p>}
      <form onSubmit={submit} aria-label="Change password">
        <label>Current password<input type="password" autoComplete="current-password" value={cur} onChange={(e) => setCur(e.target.value)} /></label>
        <label>New password<input type="password" autoComplete="new-password" value={next} onChange={(e) => setNext(e.target.value)} /></label>
        <button type="submit" className="btn primary">Change password</button>
      </form>
      {msg && <p role="status" className={msg.ok ? '' : 'err'}>{msg.text}</p>}
    </Card>
  );
}

function Home() {
  const q = useQuery(() => custPortal.me(), []);
  const [changed, setChanged] = useState(false);
  return (
    <>
      <PageHeader title="Customer portal" subtitle="Your orders and delivery tracking, invoices and account status, and service tickets. You see only your own company's documents." />
      <Async q={q}>{(me) => (
        <>
          <Card><p role="status">Signed in as <strong>{me.displayName}</strong> for customer <span className="mono">{me.customer}</span>.</p></Card>
          <ChangePassword required={me.passwordChangeRequired && !changed} onDone={() => setChanged(true)} />
        </>
      )}</Async>
    </>
  );
}

function Orders() {
  const q = useQuery(() => custPortal.orders(), []);
  return (
    <>
      <PageHeader title="My orders" subtitle="Confirmed orders with how much has been delivered and invoiced." />
      <Card><Async q={q}>{(rows) => rows.length === 0 ? <Empty>No orders yet.</Empty> : (
        <table className="tbl compact" aria-label="My orders">
          <thead><tr><th>Order</th><th>Status</th><th>Date</th><th>Your PO</th><th className="r">Value</th><th className="r">Ordered</th><th className="r">Delivered</th><th className="r">Invoiced</th></tr></thead>
          <tbody>{rows.map((o) => (
            <tr key={o.number}><td><Link className="mono" to={`${R}/orders/${o.number}`}>{o.number}</Link></td><td><Badge tone={tone(o.status)}>{o.status}</Badge></td><td>{o.orderDate}</td><td>{o.customerPO ?? ''}</td>
              <td className="r num">{money(o.amount)} {o.currency}</td><td className="r num">{qty(o.orderedMilli)}</td><td className="r num">{qty(o.deliveredMilli)}</td><td className="r num">{qty(o.billedMilli)}</td></tr>
          ))}</tbody>
        </table>
      )}</Async></Card>
    </>
  );
}

function OrderDetail() {
  const { number } = useParams();
  const q = useQuery(() => custPortal.order(number), [number]);
  return (
    <Async q={q}>{(o) => (
      <>
        <PageHeader title={`Order ${o.number}`} subtitle={`Status ${o.status}. Ordered ${o.orderDate}${o.requestedDate ? `, requested for ${o.requestedDate}` : ''}.`} />
        <Card title="Items">
          <table className="tbl compact" aria-label="Order items">
            <thead><tr><th>#</th><th>Material</th><th className="r">Quantity</th><th className="r">Unit price</th><th className="r">Amount</th><th className="r">Delivered</th><th className="r">Invoiced</th><th>Promised</th></tr></thead>
            <tbody>{o.lines.map((l) => <tr key={l.lineNo}><td>{l.lineNo}</td><td className="mono">{l.material}</td><td className="r num">{qty(l.qtyMilli)} {l.uom}</td><td className="r num">{money(l.unitPrice)}</td><td className="r num">{money(l.amount)}</td><td className="r num">{qty(l.deliveredMilli)}</td><td className="r num">{qty(l.billedMilli)}</td><td>{l.promisedDate ?? ''}</td></tr>)}</tbody>
          </table>
        </Card>
        <Card title="Delivery tracking">
          {o.deliveries.length === 0 ? <Empty>Nothing has been shipped yet.</Empty> : (
            <table className="tbl compact" aria-label="Deliveries">
              <thead><tr><th>Delivery</th><th>Status</th><th>Shipped</th><th>Carrier</th><th>Tracking</th><th>Expected arrival</th></tr></thead>
              <tbody>{o.deliveries.map((d) => <tr key={d.number}><td className="mono">{d.number}</td><td><Badge tone={tone(d.status)}>{d.status}</Badge></td><td>{d.shippedOn ?? ''}</td><td>{d.carrier ?? ''}</td><td className="mono">{d.trackingRef ?? ''}</td><td>{d.expectedArrival ?? ''}</td></tr>)}</tbody>
            </table>
          )}
        </Card>
        <Card title="Invoices">
          {o.invoices.length === 0 ? <Empty>No invoice yet.</Empty> : (
            <table className="tbl compact" aria-label="Order invoices">
              <thead><tr><th>Invoice</th><th>Date</th><th className="r">Amount</th><th>Payment</th></tr></thead>
              <tbody>{o.invoices.map((i) => <tr key={i.number}><td className="mono">{i.number}</td><td>{i.date}</td><td className="r num">{money(i.amount)} {i.currency}</td><td><Badge tone={tone(i.paymentStatus)}>{i.paymentStatus}</Badge></td></tr>)}</tbody>
            </table>
          )}
        </Card>
      </>
    )}</Async>
  );
}

function Account() {
  const q = useQuery(() => custPortal.account(), []);
  return (
    <>
      <PageHeader title="My account" subtitle="Your open balance and the payment status of your invoices." />
      <Async q={q}>{(a) => (
        <>
          <Card title="Open balance">
            {a.balances.length === 0 ? <Empty>No open items.</Empty> : (
              <table className="tbl compact" aria-label="Open balance">
                <thead><tr><th>Company code</th><th>Currency</th><th className="r">Open balance</th></tr></thead>
                <tbody>{a.balances.map((b) => <tr key={b.companyCode}><td>{b.companyCode}</td><td>{b.currency}</td><td className="r num">{money(b.openBalance)}</td></tr>)}</tbody>
              </table>
            )}
          </Card>
          <Card title="Invoices">
            {a.invoices.length === 0 ? <Empty>No invoices yet.</Empty> : (
              <table className="tbl compact" aria-label="Invoices">
                <thead><tr><th>Invoice</th><th>Date</th><th className="r">Amount</th><th className="r">Still open</th><th>Payment</th></tr></thead>
                <tbody>{a.invoices.map((i) => <tr key={i.number}><td className="mono">{i.number}</td><td>{i.date}</td><td className="r num">{money(i.amount)} {i.currency}</td><td className="r num">{money(i.open ?? 0)}</td><td><Badge tone={tone(i.paymentStatus)}>{i.paymentStatus}</Badge></td></tr>)}</tbody>
              </table>
            )}
          </Card>
        </>
      )}</Async>
    </>
  );
}

function Tickets() {
  const q = useQuery(() => custPortal.tickets(), []);
  const nav = useNavigate();
  const [run, st] = useAction();
  const [f, setF] = useState({ subject: '', description: '', priority: 'MEDIUM' });
  return (
    <>
      <PageHeader title="Service tickets" subtitle="Raise a question or a problem and follow the answers." />
      <Feedback state={st} />
      <Card title="New ticket">
        <form className="form-grid" aria-label="New ticket" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => custPortal.raise(f), 'Ticket raised.'); if (r) nav(`${R}/tickets/${r.number}`); }}>
          <label>Subject<input aria-label="Subject" value={f.subject} onChange={(e) => setF({ ...f, subject: e.target.value })} /></label>
          <label>Priority<select aria-label="Priority" value={f.priority} onChange={(e) => setF({ ...f, priority: e.target.value })}>{['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].map((p) => <option key={p}>{p}</option>)}</select></label>
          <label className="block">Description<textarea aria-label="Description" value={f.description} onChange={(e) => setF({ ...f, description: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !f.subject.trim()}>Raise ticket</button></div>
        </form>
      </Card>
      <Card title="My tickets"><Async q={q}>{(rows) => rows.length === 0 ? <Empty>No tickets.</Empty> : (
        <table className="tbl compact" aria-label="My tickets">
          <thead><tr><th>Ticket</th><th>Subject</th><th>Status</th><th>Priority</th><th>Opened</th></tr></thead>
          <tbody>{rows.map((t) => <tr key={t.number}><td><Link className="mono" to={`${R}/tickets/${t.number}`}>{t.number}</Link></td><td>{t.subject}</td><td><Badge tone={tone(t.status)}>{t.status}</Badge></td><td>{t.priority}</td><td>{(t.openedAt ?? '').slice(0, 10)}</td></tr>)}</tbody>
        </table>
      )}</Async></Card>
    </>
  );
}

function TicketDetail() {
  const { number } = useParams();
  const q = useQuery(() => custPortal.ticket(number), [number]);
  const [run, st] = useAction();
  const [text, setText] = useState('');
  return (
    <Async q={q}>{(t) => (
      <>
        <PageHeader title={`Ticket ${t.number}: ${t.subject}`} subtitle={`Status ${t.status}, priority ${t.priority}.`} />
        <Feedback state={st} />
        {t.description && <Card title="Description"><p>{t.description}</p></Card>}
        {t.resolution && <Card title="Resolution"><p>{t.resolution}</p></Card>}
        <Card title="Conversation">
          {t.thread.length === 0 ? <Empty>No messages yet.</Empty> : (
            <ul aria-label="Conversation" className="plain">{t.thread.map((m) => <li key={m.number}><strong>{m.from === 'AGENT' ? 'Support' : 'You'}</strong> <span className="muted small">{m.at.slice(0, 16).replace('T', ' ')}</span><br />{m.text}</li>)}</ul>
          )}
          {t.status !== 'CLOSED' && (
            <form className="form-grid" aria-label="Reply" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => custPortal.reply(number, text), 'Message sent.'); if (r) setText(""); }}>
              <label className="block">Your message<textarea aria-label="Your message" value={text} onChange={(e) => setText(e.target.value)} /></label>
              <div className="self-end"><button className="btn primary" disabled={st.busy || !text.trim()}>Send</button></div>
            </form>
          )}
        </Card>
      </>
    )}</Async>
  );
}

export default function CustomerPortalApp() {
  return (
    <RequireAuth permission="sd.portal.access">
      <Routes>
        <Route element={<ModuleShell title="Customer portal" tag="Orders, delivery tracking, account and tickets" nav={NAV} />}>
          <Route index element={<Home />} />
          <Route path="orders" element={<Orders />} />
          <Route path="orders/:number" element={<OrderDetail />} />
          <Route path="account" element={<Account />} />
          <Route path="tickets" element={<Tickets />} />
          <Route path="tickets/:number" element={<TicketDetail />} />
          <Route path="*" element={<Navigate to="." replace />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
