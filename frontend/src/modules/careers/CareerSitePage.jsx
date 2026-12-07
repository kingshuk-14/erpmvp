import { useEffect, useRef, useState } from 'react';
import { useParams } from 'react-router-dom';

// Public career page and application form (HCM-009). Anonymous: it never sends or reads the signed-in session. All text comes from the server as plain text and is rendered as text.
const HEX = /^#[0-9a-fA-F]{6}$/;
const Text = ({ children }) => <p style={{ whiteSpace: 'pre-line', margin: '8px 0' }}>{children}</p>;

async function call(path, init) {
  const r = await fetch(path, { ...init, headers: { 'Content-Type': 'application/json' }, credentials: 'omit' });
  const body = await r.json().catch(() => null);
  return { status: r.status, body };
}

function Section({ s, color, onApply }) {
  const lines = (s.body ?? '').split('\n').map((x) => x.trim()).filter(Boolean);
  return (
    <section aria-label={s.title} style={{ margin: '28px 0' }}>
      <h2 style={{ color }}>{s.title}</h2>
      {s.type === 'HERO' || s.type === 'TEXT' || s.type === 'CONTACT' ? <Text>{s.body}</Text> : null}
      {(s.type === 'VALUES' || s.type === 'BENEFITS') && <ul>{lines.map((l, i) => <li key={i}>{l}</li>)}</ul>}
      {s.type === 'FAQ' && <dl>{lines.map((l, i) => { const [q, ...a] = l.split('|'); return <div key={i}><dt style={{ fontWeight: 600 }}>{q.trim()}</dt><dd style={{ margin: '0 0 8px 16px' }}>{a.join('|').trim()}</dd></div>; })}</dl>}
      {s.type === 'JOBS' && (s.jobs.length === 0 ? <p>There are no open roles right now.</p> : (
        <ul style={{ listStyle: 'none', padding: 0 }}>{s.jobs.map((j) => (
          <li key={j.id} style={{ display: 'flex', justifyContent: 'space-between', gap: 12, padding: '10px 0', borderBottom: '1px solid #ddd' }}>
            <span><strong>{j.title}</strong> <span style={{ color: '#666' }}>{String(j.employmentType ?? '').replace('_', ' ').toLowerCase()}</span>{j.description && <Text>{j.description}</Text>}</span>
            <button type="button" className="btn" style={{ background: color, color: '#fff' }} aria-label={`Apply for ${j.title}`} onClick={() => onApply(j.id)}>Apply</button>
          </li>
        ))}</ul>
      ))}
    </section>
  );
}

function ApplyForm({ site, jobs, job, setJob }) {
  const shown = useRef(Date.now());
  const [f, setF] = useState({ name: '', email: '', phone: '', coverNote: '', consent: false, website: '' });
  const [state, setState] = useState({ busy: false, errors: [], done: false });
  const color = HEX.test(site.brandColor) ? site.brandColor : '#5a1020';
  const set = (k) => (e) => setF({ ...f, [k]: e.target.type === 'checkbox' ? e.target.checked : e.target.value });
  const submit = async (e) => {
    e.preventDefault();
    setState({ busy: true, errors: [], done: false });
    const r = await call(`/api/public/careers/${encodeURIComponent(site.slug)}/apply`, { method: 'POST', body: JSON.stringify({ requisition: job, ...f, phone: f.phone || undefined, coverNote: f.coverNote || undefined, formAgeMs: Date.now() - shown.current }) });
    if (r.status === 200) setState({ busy: false, errors: [], done: true });
    else setState({ busy: false, done: false, errors: r.body?.errors ?? [r.status === 429 ? 'Too many applications. Please try again later.' : 'Something went wrong. Please try again.'] });
  };
  if (state.done) return <div role="status" style={{ padding: 16, border: `2px solid ${color}`, borderRadius: 8 }}><strong>Thank you.</strong> Your application was received. If it is a match, the hiring team will contact you.</div>;
  return (
    <form aria-label="Application form" onSubmit={submit} style={{ display: 'grid', gap: 10, maxWidth: 520 }} noValidate>
      <label>Job *<select value={job} onChange={(e) => setJob(e.target.value)} required><option value="">Choose a job</option>{jobs.map((j) => <option key={j.id} value={j.id}>{j.title}</option>)}</select></label>
      <label>Your name *<input value={f.name} onChange={set('name')} maxLength={100} autoComplete="name" required /></label>
      <label>Email *<input type="email" value={f.email} onChange={set('email')} maxLength={254} autoComplete="email" required /></label>
      <label>Phone<input value={f.phone} onChange={set('phone')} maxLength={20} autoComplete="tel" /></label>
      <label>A few words about you<textarea value={f.coverNote} onChange={set('coverNote')} maxLength={2000} rows={4} /></label>
      {/* honeypot: people never see or fill this field */}
      <div aria-hidden="true" style={{ position: 'absolute', left: '-10000px', height: 0, overflow: 'hidden' }}><label>Website<input tabIndex={-1} autoComplete="off" value={f.website} onChange={set('website')} /></label></div>
      <details open><summary>Privacy notice</summary><Text>{site.privacyNotice}</Text></details>
      <label style={{ display: 'flex', gap: 8, alignItems: 'flex-start' }}><input type="checkbox" checked={f.consent} onChange={set('consent')} /> <span>{site.consentText} *</span></label>
      {state.errors.length > 0 && <ul role="alert" style={{ color: '#9b1c1c', margin: 0 }}>{state.errors.map((x, i) => <li key={i}>{x}</li>)}</ul>}
      <div><button className="btn" style={{ background: color, color: '#fff' }} disabled={state.busy || !job}>Send application</button></div>
    </form>
  );
}

export default function CareerSitePage() {
  const { slug } = useParams();
  const [state, setState] = useState({ loading: true });
  const [job, setJob] = useState('');
  useEffect(() => {
    let dead = false;
    call(`/api/public/careers/${encodeURIComponent(slug)}`).then((r) => { if (!dead) setState(r.status === 200 ? { site: r.body } : { error: r.status === 429 ? 'Too many requests. Please try again in a minute.' : 'This page is not available.' }); });
    return () => { dead = true; };
  }, [slug]);
  if (state.loading) return <p role="status" style={{ padding: 24 }}>Loading.</p>;
  if (state.error) return <main style={{ padding: 24 }}><h1>{state.error}</h1></main>;
  const s = state.site, color = HEX.test(s.brandColor) ? s.brandColor : '#5a1020';
  const jobs = s.sections.filter((x) => x.type === 'JOBS').flatMap((x) => x.jobs);
  return (
    <main style={{ maxWidth: 820, margin: '0 auto', padding: '24px 16px', fontFamily: 'system-ui, sans-serif' }} data-testid="career-site">
      <header style={{ borderBottom: `4px solid ${color}`, paddingBottom: 12 }}>
        <div style={{ color, fontWeight: 700 }}>{s.name}</div>
        <h1 style={{ margin: '4px 0' }}>{s.headline}</h1>
        {s.intro && <Text>{s.intro}</Text>}
      </header>
      {s.structuredData?.length > 0 && <script type="application/ld+json" data-testid="jobposting-jsonld">{JSON.stringify(s.structuredData).replace(/</g, '\\u003c')}</script>}
      {s.sections.map((x, i) => <Section key={i} s={x} color={color} onApply={(id) => { setJob(id); document.getElementById('apply')?.scrollIntoView?.(); }} />)}
      {jobs.length > 0 && <section id="apply" aria-label="Apply" style={{ margin: '28px 0' }}><h2 style={{ color }}>Apply</h2><ApplyForm site={s} jobs={jobs} job={job} setJob={setJob} /></section>}
      {s.contactEmail && <footer style={{ color: '#555', marginTop: 32 }}>Questions? Write to {s.contactEmail}.</footer>}
    </main>
  );
}
