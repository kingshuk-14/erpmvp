import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, Route, Routes, useParams } from 'react-router-dom';
import { RequireAuth, useAuth } from '../../platform/Auth.jsx';
import { BASES, docs, wm } from '../../docs/docApi.js';
import { binOf, isBinLabel, parseGs1 } from './gs1.js';
import { clientRef, enqueue, flush, logOutcome, queue, readCache, writeCache } from './scanQueue.js';

const wmDocs = docs(BASES.wm);
const isNetwork = (e) => !e || e.status === 0 || e.status === undefined;
const PROCESS = { INBOUND: 'Receive and put away', OUTBOUND: 'Pick and issue', COUNT: 'Cycle count' };

function useSync(onSynced) {
  const [online, setOnline] = useState(typeof navigator === 'undefined' ? true : navigator.onLine);
  const [waiting, setWaiting] = useState(queue().length);
  const sync = useCallback(async () => {
    const r = await flush(async (e) => (await wm.scans(e.session, [{ clientRef: e.id, code: e.code, bin: e.bin, qty: e.qty, source: e.source, at: e.at, epcs: e.epcs }]))[0]);
    setWaiting(r.remaining);
    if (r.sent + r.rejected > 0) onSynced?.();
    return r;
  }, [onSynced]);
  useEffect(() => {
    const up = () => { setOnline(true); sync(); };
    const down = () => setOnline(false);
    window.addEventListener('online', up); window.addEventListener('offline', down);
    if (navigator.onLine && queue().length > 0) sync();
    return () => { window.removeEventListener('online', up); window.removeEventListener('offline', down); };
  }, [sync]);
  return { online, waiting, setWaiting, sync };
}

function Banner({ s }) {
  return (
    <div role="status" aria-label="Sync status" className="card" style={{ padding: '.5rem .75rem', margin: '.5rem 0', background: s.online ? '#eef6ee' : '#fdf1e3' }}>
      <strong>{s.online ? 'Online' : 'Offline'}</strong>
      {s.waiting > 0 ? <> - {s.waiting} scan(s) waiting to be sent. {s.online && <button className="btn" onClick={s.sync}>Sync now</button>}</> : <> - all scans sent.</>}
    </div>
  );
}

function SessionList() {
  const { me, logout } = useAuth();
  const [rows, setRows] = useState(readCache().sessions);
  const [stale, setStale] = useState(false);
  const load = useCallback(async () => {
    try {
      const all = await wmDocs.list('SCANSESSION', { status: 'OPEN' });
      setRows(all); setStale(false);
      const c = readCache(); c.sessions = all; writeCache(c);
    } catch (e) { if (isNetwork(e)) setStale(true); }
  }, []);
  useEffect(() => { load(); }, [load]);
  const s = useSync(load);
  return (
    <main className="mobile" style={{ maxWidth: 520, margin: '0 auto', padding: '.75rem' }}>
      <header style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}><h1 style={{ fontSize: '1.2rem' }}>Warehouse scanning</h1><button className="btn" onClick={logout}>Sign out</button></header>
      <p className="muted">{me?.displayName ?? me?.username}</p>
      <Banner s={s} />
      {stale && <p role="note">Showing the list saved on this phone.</p>}
      {rows.length === 0 ? <p>No open scan sessions. Create one in the warehouse module (Scan sessions).</p> : (
        <ul aria-label="Open scan sessions" style={{ listStyle: 'none', padding: 0 }}>
          {rows.map((o) => (
            <li key={o.number} className="card" style={{ padding: '.75rem', margin: '.5rem 0' }}>
              <Link to={`/m/scan/${o.number}`} style={{ fontWeight: 600 }}>{o.number}</Link> - {PROCESS[o.data.process] ?? o.data.process}<br />
              <span className="muted">{o.data.plant}/{o.data.storageLocation}{o.data.reference ? ` - ${o.data.reference}` : ''}</span>
            </li>
          ))}
        </ul>
      )}
      <p><Link to="/m">Maintenance orders</Link> | <Link to="/wm/visibility">Full warehouse module</Link></p>
    </main>
  );
}

function Session() {
  const { number } = useParams();
  const [session, setSession] = useState(readCache().sessions.find((x) => x.number === number) ?? null);
  const [log, setLog] = useState(readCache().log[number] ?? []);
  const [bin, setBin] = useState('');
  const [input, setInput] = useState('');
  const [qty, setQty] = useState('');
  const [note, setNote] = useState('');
  const [sim, setSim] = useState({ gtin: '', count: '' });
  const field = useRef(null);
  const refresh = useCallback(async () => {
    setLog(readCache().log[number] ?? []);
    try { setSession(await wmDocs.get('SCANSESSION', number)); } catch { /* offline: keep the cached copy */ }
  }, [number]);
  useEffect(() => { refresh(); }, [refresh]);
  const s = useSync(refresh);
  useEffect(() => { field.current?.focus(); }, [bin, log.length]);

  const submit = async (entry) => {
    const full = { id: clientRef(), session: number, source: 'SCANNER', at: new Date().toISOString(), ...entry };
    logOutcome(number, full.id, { code: full.code ?? '(RFID batch)', bin: full.bin, qty: full.qty, status: 'QUEUED', message: '' });
    const queued = () => { s.setWaiting(enqueue(full)); setLog(readCache().log[number] ?? []); };
    if (!navigator.onLine) { queued(); return; }
    try {
      const r = (await wm.scans(number, [{ clientRef: full.id, code: full.code, bin: full.bin, qty: full.qty, source: full.source, at: full.at, epcs: full.epcs }]))[0];
      logOutcome(number, full.id, { status: r.status, message: r.message });
      setLog(readCache().log[number] ?? []);
      refresh();
    } catch (e) {
      if (isNetwork(e)) queued(); else { logOutcome(number, full.id, { status: 'REJECTED', message: e.message }); setLog(readCache().log[number] ?? []); }
    }
  };

  const onScan = (e) => {
    e.preventDefault();
    const v = input.trim();
    if (!v) return;
    setInput(''); setNote('');
    if (isBinLabel(v)) { setBin(binOf(v)); return; }
    const p = parseGs1(v);
    if (!p.ok) { setNote(p.errors.join(' ')); return; }
    if (!bin) { setNote('Scan a bin label first (BIN:code).'); return; }
    submit({ code: v, bin, qty: qty.trim() || undefined });
    setQty('');
  };

  if (!session) return <main className="mobile" style={{ padding: '.75rem' }}><Banner s={s} /><p>Session not available on this phone yet.</p><Link to="/m/scan">Back</Link></main>;
  const open = session.status === 'OPEN';
  return (
    <main className="mobile" style={{ maxWidth: 520, margin: '0 auto', padding: '.75rem' }}>
      <p><Link to="/m/scan">Back to sessions</Link></p>
      <h1 style={{ fontSize: '1.2rem' }}>{session.number} <small>{session.status}</small></h1>
      <p>{PROCESS[session.data.process]} at {session.data.plant}/{session.data.storageLocation}{session.data.reference ? `, ${session.data.reference}` : ''}</p>
      <Banner s={s} />
      {open && (
        <section aria-label="Scan">
          <p>Current bin: <strong aria-label="Current bin">{bin || 'none - scan a bin label'}</strong>{bin && <> <button className="btn" onClick={() => setBin('')}>Change bin</button></>}</p>
          <form onSubmit={onScan}>
            <input ref={field} aria-label="Scan input" autoComplete="off" value={input} onChange={(e) => setInput(e.target.value)} placeholder="Scan a bin (BIN:A1) or an item barcode" style={{ fontSize: '1.1rem', padding: '.6rem', width: '100%' }} />
            <input aria-label="Quantity" inputMode="decimal" value={qty} onChange={(e) => setQty(e.target.value)} placeholder="Quantity (default: from the barcode, else 1)" style={{ fontSize: '1.1rem', padding: '.6rem', width: '100%', marginTop: '.4rem' }} />
            <button className="btn primary" style={{ marginTop: '.4rem' }}>Submit scan</button>
          </form>
          {note && <p role="alert">{note}</p>}
          {session.data.process !== 'OUTBOUND' && (
            <details style={{ marginTop: '.6rem' }}><summary>RFID batch (stub reader)</summary>
              <p className="muted small">Simulates the tags in front of a reader. A real reader posts its batch to the same endpoint.</p>
              <input aria-label="RFID simulate GTIN" value={sim.gtin} onChange={(e) => setSim({ ...sim, gtin: e.target.value })} placeholder="GTIN" />{' '}
              <input aria-label="RFID simulate count" value={sim.count} onChange={(e) => setSim({ ...sim, count: e.target.value })} placeholder="Tags" style={{ width: 70 }} />{' '}
              <button className="btn" disabled={!bin || !sim.gtin || !sim.count || !navigator.onLine} onClick={async () => {
                try { const reads = await wm.rfidRead({ reader: 'STUB', zone: bin, simulated: [{ gtin14: sim.gtin, count: Number(sim.count) }] }); submit({ epcs: reads.map((r) => r.epc), source: 'RFID', bin }); } catch (e) { setNote(e.message ?? String(e)); }
              }}>Read tags</button>
            </details>
          )}
        </section>
      )}
      <section aria-label="Scans on this phone">
        <h2 style={{ fontSize: '1rem' }}>Scans on this phone</h2>
        {log.length === 0 ? <p>Nothing scanned yet.</p> : (
          <ul style={{ listStyle: 'none', padding: 0 }}>
            {[...log].reverse().map((x) => (
              <li key={x.id} className="card" style={{ padding: '.4rem .6rem', margin: '.3rem 0', background: x.status === 'REJECTED' ? '#fbeaea' : x.status === 'QUEUED' ? '#fdf1e3' : '#eef6ee' }}>
                <strong>{x.status}</strong> {x.code} @ {x.bin} {x.qty ? `x ${x.qty}` : ''}<br /><span className="small">{x.message}</span>
              </li>
            ))}
          </ul>
        )}
      </section>
    </main>
  );
}

export default function ScanApp() {
  return (
    <RequireAuth permission="wm.scan.submit">
      <Routes>
        <Route index element={<SessionList />} />
        <Route path=":number" element={<Session />} />
      </Routes>
    </RequireAuth>
  );
}
