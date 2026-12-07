import { useState } from 'react';
import { Async, Badge, Card, Empty, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { configItems } from '../docs/docApi.js';
import { Feedback, useAction } from './common.jsx';

/** Text from the input to the typed value of a configuration key (NUMBER, BOOLEAN, STRING, STRING_LIST). */
export function parseConfigValue(type, text) {
  const s = String(text ?? '').trim();
  switch (type) {
    case 'NUMBER': if (!/^-?\d+(\.\d+)?$/.test(s)) throw new Error('Enter a number.'); return Number(s);
    case 'BOOLEAN': if (s !== 'true' && s !== 'false') throw new Error('Choose true or false.'); return s === 'true';
    case 'STRING_LIST': return s.split(',').map((x) => x.trim()).filter(Boolean);
    default: return s;
  }
}

function Key({ k }) {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [scope, setScope] = useState('');
  const [value, setValue] = useState('');
  const [comment, setComment] = useState('');
  const [hist, setHist] = useState(null);
  const active = k.current.filter((c) => c.status === 'ACTIVE');
  const drafts = k.current.filter((c) => c.status === 'DRAFT');
  const draft = () => run(async () => { await configItems.draft({ key: k.key, scope: scope || null, value: parseConfigValue(k.type, value), comment }); }, 'Draft saved. Activate it to take effect.');
  return (
    <Card title={<span className="mono">{k.key}</span>} right={<Badge>{k.type}</Badge>}>
      <p className="muted small">{k.description}</p>
      <p className="small">Default: <span className="mono">{JSON.stringify(k.defaultValue)}</span>{active.map((a) => <span key={a.scope ?? '*'}> · {a.scope ?? 'all'}: <strong className="mono">{JSON.stringify(a.value)}</strong> (v{a.version})</span>)}</p>
      {drafts.map((d) => (
        <p key={d.scope ?? '*'} className="small"><Badge tone="orange">Draft v{d.version}</Badge> {d.scope ?? 'all'}: <span className="mono">{JSON.stringify(d.value)}</span> {d.comment}
          {can('config.item.activate') && <button className="btn ghost" onClick={() => run(() => configItems.activate({ key: k.key, scope: d.scope, version: d.version }), 'Activated.')}>Activate</button>}
          {can('config.item.draft') && <button className="btn ghost" onClick={() => run(() => configItems.discard({ key: k.key, scope: d.scope }), 'Draft discarded.')}>Discard</button>}</p>
      ))}
      <Feedback state={st} />
      {can('config.item.draft') && (
        <form className="form-grid" aria-label={`Change ${k.key}`} onSubmit={(e) => { e.preventDefault(); draft(); }}>
          <label>Scope (company code, blank = all)<input value={scope} onChange={(e) => setScope(e.target.value)} /></label>
          <label>New value{k.type === 'BOOLEAN' ? <select value={value} onChange={(e) => setValue(e.target.value)}><option value="">Select…</option><option>true</option><option>false</option></select> : <input value={value} onChange={(e) => setValue(e.target.value)} />}</label>
          <label>Comment<input value={comment} onChange={(e) => setComment(e.target.value)} /></label>
          <div className="self-end"><button className="btn" disabled={st.busy || value === ''}>Save draft</button> <button type="button" className="btn ghost" onClick={async () => setHist(await configItems.history(k.key, scope || undefined).catch(() => []))}>History</button></div>
        </form>
      )}
      {hist && (hist.length === 0 ? <p className="muted small">No history.</p> : (
        <table className="tbl compact" aria-label={`History of ${k.key}`}><thead><tr><th>Version</th><th>Status</th><th>Value</th><th>By</th><th>Comment</th></tr></thead>
          <tbody>{hist.map((h) => <tr key={`${h.scope}-${h.version}`}><td>v{h.version}</td><td>{h.status}</td><td className="mono">{JSON.stringify(h.value)}</td><td>{h.createdBy}</td><td>{h.comment}</td></tr>)}</tbody></table>
      ))}
    </Card>
  );
}

export default function ConfigItems() {
  const q = useQuery(configItems.keys, []);
  const [filter, setFilter] = useState('');
  return (
    <>
      <PageHeader title="Configuration items" subtitle="Tolerances, weights and defaults the modules read at run time. A change is saved as a draft, then activated (versioned and audited); nothing is hard-coded." />
      <label className="inline"><span className="muted">Filter</span><input value={filter} onChange={(e) => setFilter(e.target.value)} aria-label="Filter keys" /></label>
      <Async q={q}>{(keys) => { const shown = keys.filter((k) => k.key.includes(filter.trim())); return shown.length === 0 ? <Empty>No keys match.</Empty> : shown.map((k) => <Key key={k.key} k={k} />); }}</Async>
    </>
  );
}
