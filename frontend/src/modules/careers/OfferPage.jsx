import { useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';

// Public offer page (HCM-059). Anonymous: it never sends or reads the signed-in session. The one-time link is the only credential. All text comes from the server as plain text.
async function call(path, init) {
  const r = await fetch(path, { ...init, headers: { 'Content-Type': 'application/json' }, credentials: 'omit' });
  const body = await r.json().catch(() => null);
  return { status: r.status, body };
}

export default function OfferPage() {
  const { token } = useParams();
  const [offer, setOffer] = useState(null);
  const [state, setState] = useState({ loading: true, error: '', result: '' });
  const [name, setName] = useState('');
  const [confirm, setConfirm] = useState(false);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let live = true;
    call(`/api/public/offers/${encodeURIComponent(token)}`).then(({ status, body }) => {
      if (!live) return;
      if (status === 200) { setOffer(body); setState({ loading: false, error: '', result: '' }); }
      else setState({ loading: false, error: 'This link is not valid, has expired or has already been used. Please ask the recruiter for a new one.', result: '' });
    }).catch(() => live && setState({ loading: false, error: 'The page could not be loaded. Please try again later.', result: '' }));
    return () => { live = false; };
  }, [token]);

  const decide = async (decision) => {
    setBusy(true);
    const { status, body } = await call(`/api/public/offers/${encodeURIComponent(token)}`, { method: 'POST', body: JSON.stringify({ decision, typedName: name, confirm }) });
    setBusy(false);
    if (status === 200) setState({ loading: false, error: '', result: body.result });
    else setState((s) => ({ ...s, error: (body?.errors ?? [body?.message ?? 'The answer could not be saved.']).map((e) => (typeof e === 'string' ? e : e.message ?? '')).filter(Boolean).join(' ') }));
  };

  return (
    <main style={{ maxWidth: 640, margin: '40px auto', padding: '0 16px' }} aria-label="Offer">
      <h1>Your offer</h1>
      {state.loading && <p>Loading.</p>}
      {state.error && <p role="alert" style={{ color: '#a01818' }}>{state.error}</p>}
      {state.result === 'ACCEPTED' && <p role="status">Thank you. Your acceptance has been recorded. The recruiter will contact you about the next steps.</p>}
      {state.result === 'DECLINED' && <p role="status">Your decision has been recorded. Thank you for your time.</p>}
      {offer && !state.result && (
        <>
          <dl>
            <dt>Candidate</dt><dd>{offer.candidateName}</dd>
            <dt>Position</dt><dd>{offer.jobTitle}</dd>
            <dt>Employment type</dt><dd>{String(offer.employmentType ?? '').replace('_', ' ').toLowerCase()}</dd>
            <dt>Annual base pay</dt><dd>{(Number(offer.annualBase) / 100).toFixed(2)} {offer.currency}</dd>
            <dt>Start date</dt><dd>{offer.startDate}</dd>
            <dt>Valid until</dt><dd>{offer.validUntil}</dd>
          </dl>
          <p>To accept, type your full name exactly as shown above and confirm. This records your acceptance electronically; it is not a qualified electronic signature.</p>
          <label>Your full name <input aria-label="Your full name" value={name} onChange={(e) => setName(e.target.value)} autoComplete="off" /></label>
          <p><label><input type="checkbox" aria-label="I accept this offer" checked={confirm} onChange={(e) => setConfirm(e.target.checked)} /> I accept this offer.</label></p>
          <button type="button" className="btn" disabled={busy} onClick={() => decide('ACCEPT')}>Accept offer</button>{' '}
          <button type="button" className="btn" disabled={busy} onClick={() => decide('DECLINE')}>Decline offer</button>
        </>
      )}
    </main>
  );
}
