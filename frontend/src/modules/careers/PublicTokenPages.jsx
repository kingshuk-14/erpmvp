import { useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';

// Public pages reached by a link: new-hire pre-boarding (HCM-063) and the opt-out of nurturing messages (HCM-062). Anonymous: the session is never sent. The token in the link is the only credential.
async function call(path, init) {
  const r = await fetch(path, { ...init, headers: { 'Content-Type': 'application/json' }, credentials: 'omit' });
  return { status: r.status, body: await r.json().catch(() => null) };
}
const bad = (body, fallback) => (body?.errors ?? [body?.message ?? fallback]).map((e) => (typeof e === 'string' ? e : e.message ?? '')).filter(Boolean).join(' ');
const INVALID = 'This link is not valid, has expired or was withdrawn. Please contact HR for a new one.';

export function PreboardingPage() {
  const { token } = useParams();
  const [view, setView] = useState(null);
  const [state, setState] = useState({ loading: true, error: '' });
  const [notes, setNotes] = useState({});
  const [busy, setBusy] = useState('');
  const load = () => call(`/api/public/preboarding/${encodeURIComponent(token)}`).then(({ status, body }) => {
    if (status === 200) { setView(body); setState({ loading: false, error: '' }); } else setState({ loading: false, error: INVALID });
  }).catch(() => setState({ loading: false, error: 'The page could not be loaded. Please try again later.' }));
  useEffect(() => { load(); }, [token]); // eslint-disable-line react-hooks/exhaustive-deps
  const done = async (task) => {
    setBusy(task);
    const { status, body } = await call(`/api/public/preboarding/${encodeURIComponent(token)}/complete`, { method: 'POST', body: JSON.stringify({ task, note: notes[task] ?? '' }) });
    setBusy('');
    if (status === 200) { setState({ loading: false, error: '' }); await load(); } else setState({ loading: false, error: bad(body, 'The task could not be saved.') });
  };
  return (
    <main style={{ maxWidth: 680, margin: '40px auto', padding: '0 16px' }} aria-label="Pre-boarding">
      <h1>Welcome</h1>
      {state.loading && <p>Loading.</p>}
      {state.error && <p role="alert" style={{ color: '#a01818' }}>{state.error}</p>}
      {view && (
        <>
          <p>Hello {view.firstName}. Your start date is {view.startDate}. Please complete the tasks below before then. This link works until {view.validTo}.</p>
          {view.tasks.length === 0 && <p>There is nothing for you to do right now.</p>}
          <ul style={{ listStyle: 'none', padding: 0 }}>
            {view.tasks.map((t) => (
              <li key={t.task} style={{ border: '1px solid #ccd', borderRadius: 6, padding: 12, marginBottom: 12 }}>
                <strong>{t.title}</strong>{t.dueDate ? <> (by {t.dueDate})</> : null}
                {t.done ? <p role="status">Done. Thank you.{t.note ? <> Your note: {t.note}</> : null}</p> : (
                  <>
                    <label style={{ display: 'block', marginTop: 8 }}>Note (optional) <input aria-label={`Note for ${t.title}`} value={notes[t.task] ?? ''} onChange={(e) => setNotes({ ...notes, [t.task]: e.target.value })} maxLength={500} /></label>
                    <button type="button" className="btn" disabled={busy === t.task} aria-label={`Mark ${t.title} as done`} onClick={() => done(t.task)}>Mark as done</button>
                  </>
                )}
              </li>
            ))}
          </ul>
        </>
      )}
    </main>
  );
}

export function OptOutPage() {
  const { token } = useParams();
  const [state, setState] = useState({ busy: false, error: '', done: false });
  const go = async () => {
    setState({ busy: true, error: '', done: false });
    const { status, body } = await call(`/api/public/nurture/optout/${encodeURIComponent(token)}`, { method: 'POST', body: '{}' }).catch(() => ({ status: 0, body: null }));
    setState(status === 200 ? { busy: false, error: '', done: true } : { busy: false, error: bad(body, INVALID), done: false });
  };
  return (
    <main style={{ maxWidth: 560, margin: '40px auto', padding: '0 16px' }} aria-label="Opt out">
      <h1>Stop career messages</h1>
      {!state.done && <p>If you no longer wish to receive career updates from us, confirm below. This does not affect any application you have made.</p>}
      {state.error && <p role="alert" style={{ color: '#a01818' }}>{state.error}</p>}
      {state.done ? <p role="status">You will not receive further career messages. Thank you.</p> : <button type="button" className="btn" disabled={state.busy} onClick={go}>Stop messages</button>}
    </main>
  );
}
