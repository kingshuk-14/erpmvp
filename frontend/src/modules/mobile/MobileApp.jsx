import { useCallback, useEffect, useState } from 'react';
import { Link, Route, Routes, useNavigate, useParams } from 'react-router-dom';
import { RequireAuth, useAuth } from '../../platform/Auth.jsx';
import { BASES, docs } from '../../docs/docApi.js';
import { applyLocal, clientRef, enqueue, flush, queue, readCache, writeCache } from './offlineQueue.js';

const pm = docs(BASES.pm);
const isNetwork = (e) => !e || e.status === 0 || e.status === undefined;

/** Online state and the number of changes waiting; flushes the queue when the connection returns. */
function useSync(onSynced) {
  const [online, setOnline] = useState(typeof navigator === 'undefined' ? true : navigator.onLine);
  const [waiting, setWaiting] = useState(queue().length);
  const [notes, setNotes] = useState([]);
  const sync = useCallback(async () => {
    const r = await flush((e) => pm.act('MAINTORDER', e.number, e.action, e.params));
    setWaiting(r.remaining);
    if (r.rejected.length > 0) setNotes(r.rejected.map((x) => `${x.entry.number} ${x.entry.action}: ${x.message}`));
    if (r.sent.length > 0 || r.rejected.length > 0) onSynced?.();
    return r;
  }, [onSynced]);
  useEffect(() => {
    const up = () => { setOnline(true); sync(); };
    const down = () => setOnline(false);
    window.addEventListener('online', up); window.addEventListener('offline', down);
    if (navigator.onLine && queue().length > 0) sync();
    return () => { window.removeEventListener('online', up); window.removeEventListener('offline', down); };
  }, [sync]);
  return { online, waiting, setWaiting, notes, sync };
}

function Banner({ s }) {
  return (
    <div role="status" aria-label="Sync status" className="card" style={{ padding: '.5rem .75rem', margin: '.5rem 0', background: s.online ? '#eef6ee' : '#fdf1e3' }}>
      <strong>{s.online ? 'Online' : 'Offline'}</strong>
      {s.waiting > 0 ? <> - {s.waiting} change(s) waiting to be sent. {s.online && <button className="btn" onClick={s.sync}>Sync now</button>}</> : <> - all changes sent.</>}
      {s.notes.map((n) => <div key={n} role="alert">Refused by the server: {n}</div>)}
    </div>
  );
}

function List() {
  const { me, logout } = useAuth();
  const [rows, setRows] = useState(readCache().list);
  const [stale, setStale] = useState(false);
  const load = useCallback(async () => {
    try {
      const all = await pm.list('MAINTORDER', { status: 'RELEASED' });
      setRows(all); setStale(false);
      const c = readCache(); c.list = all; all.forEach((o) => { c.orders[o.number] = o; }); writeCache(c);
    } catch (e) { if (isNetwork(e)) setStale(true); }
  }, []);
  useEffect(() => { load(); }, [load]);
  const s = useSync(load);
  return (
    <main className="mobile" style={{ maxWidth: 520, margin: '0 auto', padding: '.75rem' }}>
      <header style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}><h1 style={{ fontSize: '1.2rem' }}>My maintenance orders</h1><button className="btn" onClick={logout}>Sign out</button></header>
      <p className="muted">{me?.displayName ?? me?.username}</p>
      <Banner s={s} />
      {stale && <p role="note">Showing the list saved on this phone.</p>}
      {rows.length === 0 ? <p>No released orders.</p> : (
        <ul aria-label="Released orders" style={{ listStyle: 'none', padding: 0 }}>
          {rows.map((o) => (
            <li key={o.number} className="card" style={{ padding: '.75rem', margin: '.5rem 0' }}>
              <Link to={`/m/${o.number}`} style={{ fontWeight: 600 }}>{o.number}</Link> - {o.data.description}<br />
              <span className="muted">{o.data.equipment} - planned {o.data.plannedDate}</span>
            </li>
          ))}
        </ul>
      )}
      <p><Link to="/pm/maintorder">Open the full maintenance module</Link></p>
    </main>
  );
}

function Order() {
  const { number } = useParams();
  const nav = useNavigate();
  const [order, setOrder] = useState(readCache().orders[number] ?? null);
  const [err, setErr] = useState(null);
  const [minutes, setMinutes] = useState('');
  const [name, setName] = useState('');
  const [findings, setFindings] = useState('');
  const refresh = useCallback(async () => {
    try {
      const o = await pm.get('MAINTORDER', number);
      // a change still waiting on this phone stays visible on top of the server copy
      const view = queue().filter((e) => e.number === number).reduce((acc, e) => applyLocal(acc, e), o);
      setOrder(view);
      const c = readCache(); c.orders[number] = view; writeCache(c);
    } catch (e) { if (!isNetwork(e)) setErr(e.message); }
  }, [number]);
  useEffect(() => { refresh(); }, [refresh]);
  const s = useSync(refresh);

  const perform = async (action, params) => {
    setErr(null);
    const entry = { id: clientRef(), number, action, params: {} };
    entry.params = { ...params, clientRef: entry.id };
    const local = applyLocal(order, entry);
    const queued = () => { s.setWaiting(enqueue(entry)); setOrder(local); const c = readCache(); c.orders[number] = local; writeCache(c); };
    if (!navigator.onLine) { queued(); return; }
    try {
      const saved = await pm.act('MAINTORDER', number, action, entry.params);
      setOrder(saved); const c = readCache(); c.orders[number] = saved; writeCache(c);
    } catch (e) {
      if (isNetwork(e)) queued(); else setErr(e.message);
    }
  };

  if (!order) return <main className="mobile" style={{ padding: '.75rem' }}><Banner s={s} /><p>{err ?? 'Order not available on this phone yet.'}</p><Link to="/m">Back</Link></main>;
  const items = order.data.checklistItems ?? [];
  const open = order.status === 'RELEASED';
  return (
    <main className="mobile" style={{ maxWidth: 520, margin: '0 auto', padding: '.75rem' }}>
      <p><Link to="/m">Back to my orders</Link></p>
      <h1 style={{ fontSize: '1.2rem' }}>Order {order.number} <small>{order.status}</small></h1>
      <p>{order.data.description}<br /><span className="muted">Equipment {order.data.equipment}</span></p>
      <Banner s={s} />
      {err && <p role="alert">{err}</p>}
      <section aria-label="Checklist">
        <h2 style={{ fontSize: '1rem' }}>Checklist</h2>
        {items.length === 0 ? <p>No checklist on this order.</p> : (
          <ul style={{ listStyle: 'none', padding: 0 }}>
            {items.map((i) => (
              <li key={i.no} style={{ margin: '.4rem 0' }}>
                <label style={{ display: 'flex', gap: '.6rem', alignItems: 'center', fontSize: '1.05rem' }}>
                  <input type="checkbox" style={{ width: 26, height: 26 }} checked={!!i.done} disabled={!open} aria-label={`Step ${i.no}: ${i.text}`} onChange={(e) => perform('tick', { item: i.no, done: e.target.checked ? 'YES' : 'NO' })} />
                  <span>{i.text}</span>
                </label>
              </li>
            ))}
          </ul>
        )}
      </section>
      {open && (
        <>
          <section aria-label="Labour">
            <h2 style={{ fontSize: '1rem' }}>Labour</h2>
            <p>Booked so far: {((order.data.labourMinutesMilli ?? 0) / 1000)} minutes</p>
            <input aria-label="Minutes worked" inputMode="decimal" value={minutes} onChange={(e) => setMinutes(e.target.value)} placeholder="Minutes" style={{ fontSize: '1.1rem', padding: '.5rem' }} />{' '}
            <button className="btn primary" disabled={!minutes} onClick={() => { perform('confirm_labour', { minutes }); setMinutes(''); }}>Confirm labour</button>
          </section>
          <section aria-label="Sign-off">
            <h2 style={{ fontSize: '1rem' }}>Sign-off</h2>
            {order.data.signOff ? <p>Signed by {order.data.signOff.name}{order.data.signOff.local ? ' (waiting to be sent)' : ''}.</p> : (
              <><input aria-label="Name for sign-off" value={name} onChange={(e) => setName(e.target.value)} placeholder="Your name" style={{ fontSize: '1.1rem', padding: '.5rem' }} />{' '}
                <button className="btn primary" disabled={!name} onClick={() => { perform('sign_off', { name }); setName(''); }}>Sign off</button></>
            )}
          </section>
          <section aria-label="Complete">
            <h2 style={{ fontSize: '1rem' }}>Complete</h2>
            <textarea aria-label="Findings" value={findings} onChange={(e) => setFindings(e.target.value)} placeholder="Findings and work done" style={{ width: '100%', fontSize: '1.05rem' }} />
            <button className="btn primary" disabled={!findings} onClick={async () => { await perform('complete', { findings }); }}>Complete order</button>
          </section>
        </>
      )}
      {!open && <p role="status">This order is {order.status}.</p>}
    </main>
  );
}

export default function MobileApp() {
  return (
    <RequireAuth permission="pm.module.access">
      <Routes>
        <Route index element={<List />} />
        <Route path=":number" element={<Order />} />
      </Routes>
    </RequireAuth>
  );
}
