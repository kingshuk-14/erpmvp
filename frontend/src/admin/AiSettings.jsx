import { useEffect, useState } from 'react';
import { Async, Badge, Card, PageHeader } from '../components/ui.jsx';
import { invalidate, useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { aiAdmin } from '../platform/platformApi.js';
import { Feedback, useAction } from './common.jsx';

const EMPTY = { id: '', kind: 'OPENAI_COMPATIBLE', endpoint: '', model: '', credentialRef: '', dataClasses: [], region: '', project: '', apiVersion: '', timeoutSeconds: 30, maxRetries: 2, callsPerMinute: 30, tokensPerDay: 200000 };

export default function AiSettings() {
  const { can } = useAuth();
  const q = useQuery(aiAdmin.settings, []);
  const usage = useQuery(() => aiAdmin.usage(50), []);
  const [run, st] = useAction();
  const [form, setForm] = useState(EMPTY);
  const [rules, setRules] = useState([]);
  useEffect(() => { if (q.data) setRules(q.data.redactionRules.map((r) => ({ ...r }))); }, [q.data]);
  const editable = can('ai.settings.update');
  const reload = () => { q.reload?.(); usage.reload?.(); };
  const act = async (fn, msg) => { if ((await run(fn, msg)) !== undefined) reload(); };
  const save = () => act(() => aiAdmin.saveProvider(form.id, { ...form, tokensPerDay: Number(form.tokensPerDay) }), 'Provider saved. It stays switched off until you enable it.');
  const toggleClass = (c) => setForm({ ...form, dataClasses: form.dataClasses.includes(c) ? form.dataClasses.filter((x) => x !== c) : [...form.dataClasses, c] });
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value });
  return (
    <>
      <PageHeader title="AI settings" subtitle="Default-deny: no data leaves this installation until you enable a provider and the data classes it may receive. Credentials are never entered here; give environment variable references." />
      <Feedback state={st} />
      <Async q={q}>{(s) => (
        <>
          <div className={`alert ${s.providers.some((p) => p.enabled) ? 'warn' : 'ok'}`} role="note">
            {s.providers.some((p) => p.enabled) ? 'At least one external AI provider is enabled. Data of the enabled classes can leave this installation for routed use cases.' : 'No external AI provider is enabled. Nothing leaves this installation; the built-in local assistant answers.'}
          </div>
          <Card title="Egress policy (set by the deployment, not editable here)" right={s.egressPolicy.overrideActive ? <Badge tone="maroon">OVERRIDE ACTIVE</Badge> : <Badge tone="gray">default policy</Badge>}>
            <p className="small" aria-label="Egress policy summary">Allowed to leave this installation: <strong>{s.egressPolicy.allowedDataClasses.join(', ')}</strong>, to <strong>one</strong> external provider only.
              Blocked: <strong>{s.egressPolicy.blockedDataClasses.join(', ') || '(none)'}</strong>. Plain http:// is accepted only for a loopback or private-network endpoint.</p>
            {s.egressPolicy.overrideActive && <div className="alert warn" role="alert">A deployment override allows {s.egressPolicy.overrideDataClasses.join(', ')} to be sent to an external provider (AI_EGRESS_OVERRIDE_DATA_CLASSES). Every use is audited as POLICY OVERRIDE.</div>}
          </Card>
          <Card title="Providers">
            <table className="tbl compact" aria-label="AI providers">
              <thead><tr><th>Id</th><th>Kind</th><th>Model</th><th>Credentials</th><th>Data classes</th><th>Budget</th><th>Status</th><th /></tr></thead>
              <tbody>{s.providers.length === 0 && <tr><td colSpan={8}>No provider configured.</td></tr>}
                {s.providers.map((p) => (
                  <tr key={p.id}>
                    <td className="mono">{p.id}</td><td>{p.kind}</td><td>{p.model}</td>
                    <td><span className="mono">{p.credentialRef || '(none)'}</span> {p.credentialAvailable ? <Badge tone="green">set in environment</Badge> : <Badge tone="maroon">missing in environment</Badge>}</td>
                    <td>{p.dataClasses.join(', ') || '(none)'}</td>
                    <td className="small">{p.callsPerMinute}/min, {p.tokensPerDay} tokens/day</td>
                    <td>{p.enabled ? <Badge tone="maroon">enabled</Badge> : <Badge tone="gray">disabled</Badge>}</td>
                    <td>{editable && <>
                      <button className="btn" onClick={() => act(() => aiAdmin.setEnabled(p.id, !p.enabled), p.enabled ? 'Provider disabled.' : 'Provider enabled.')}>{p.enabled ? 'Disable' : 'Enable'} {p.id}</button>{' '}
                      <button className="btn" onClick={() => setForm({ ...EMPTY, ...Object.fromEntries(Object.entries(p).map(([k, v]) => [k, v ?? ''])) })}>Edit {p.id}</button></>}</td>
                  </tr>))}</tbody>
            </table>
          </Card>
          {editable && <Card title="Add or edit a provider">
            <div className="form-grid">
              <label>Provider id<input aria-label="Provider id" value={form.id} onChange={set('id')} /></label>
              <label>Kind<select aria-label="Kind" value={form.kind} onChange={set('kind')}>{s.kinds.map((k) => <option key={k}>{k}</option>)}</select></label>
              <label>Endpoint<input aria-label="Endpoint" value={form.endpoint} onChange={set('endpoint')} placeholder="https://..." /></label>
              <label>Model or deployment<input aria-label="Model" value={form.model} onChange={set('model')} /></label>
              <label>Credential reference<input aria-label="Credential reference" value={form.credentialRef} onChange={set('credentialRef')} placeholder="env:OPENAI_API_KEY" /></label>
              <label>Region<input aria-label="Region" value={form.region} onChange={set('region')} /></label>
              <label>Project (Vertex)<input aria-label="Project" value={form.project} onChange={set('project')} /></label>
              <label>Calls per minute<input aria-label="Calls per minute" type="number" value={form.callsPerMinute} onChange={set('callsPerMinute')} /></label>
              <label>Tokens per day<input aria-label="Tokens per day" type="number" value={form.tokensPerDay} onChange={set('tokensPerDay')} /></label>
            </div>
            <fieldset><legend>Data classes this provider may receive</legend>
              {s.dataClasses.map((c) => { const allowed = s.egressPolicy.allowedDataClasses.includes(c); return (
                <label key={c} className="inline"><input type="checkbox" aria-label={c} disabled={!allowed} checked={allowed && form.dataClasses.includes(c)} onChange={() => toggleClass(c)} /> {c}{!allowed && ' (blocked by the egress policy)'}</label>); })}
            </fieldset>
            <div className="actions"><button className="btn primary" disabled={st.busy} onClick={save}>Save provider</button></div>
          </Card>}
          <Card title="Routing per use case">
            <table className="tbl compact" aria-label="AI routes"><tbody>{s.useCases.map((u) => (
              <tr key={u}><td className="mono">{u}</td><td>
                <select aria-label={`Route ${u}`} disabled={!editable} value={s.routes[u] ?? ''} onChange={(e) => act(() => aiAdmin.setRoute(u, e.target.value || null), 'Route saved.')}>
                  <option value="">Built-in local assistant</option>{s.providers.map((p) => <option key={p.id} value={p.id}>{p.id}</option>)}
                </select></td></tr>))}</tbody></table>
          </Card>
          <Card title="Redaction rules" right={s.redactionIsDefault ? <Badge tone="gray">product defaults</Badge> : <Badge tone="maroon">customised</Badge>}>
            <p className="small" role="note"><Badge tone="maroon">Best effort, not a control</Badge> {s.egressPolicy.redactionLabel} Applied to every prompt and tool result before it is sent; the defaults are starting points: review them for your data.</p>
            <table className="tbl compact" aria-label="Redaction rules"><thead><tr><th>On</th><th>Name</th><th>Pattern (regex)</th><th>Replacement</th></tr></thead>
              <tbody>{rules.map((r, i) => (
                <tr key={i}>
                  <td><input type="checkbox" aria-label={`Rule ${r.name} enabled`} disabled={!editable} checked={r.enabled} onChange={(e) => setRules(rules.map((x, j) => j === i ? { ...x, enabled: e.target.checked } : x))} /></td>
                  <td>{r.name}</td><td className="mono">{r.pattern}</td><td className="mono">{r.replacement}</td>
                </tr>))}</tbody></table>
            {editable && <div className="actions"><button className="btn primary" onClick={() => act(() => aiAdmin.saveRules(rules), 'Redaction rules saved.')}>Save redaction rules</button></div>}
          </Card>
        </>
      )}</Async>
      <Card title="Usage log (latest 50)" right={<button className="btn" onClick={invalidate}>Refresh usage log</button>}>
        <Async q={usage}>{(u) => (
          <table className="tbl compact" aria-label="AI usage log">
            <thead><tr><th>When</th><th>Provider</th><th>Use case</th><th>User</th><th>Status</th><th>Tokens in/out</th><th>Redactions</th><th>Detail</th></tr></thead>
            <tbody>{u.length === 0 && <tr><td colSpan={8}>No external AI call has been made.</td></tr>}
              {u.map((r, i) => <tr key={i}><td>{String(r.at)}</td><td>{r.providerId}</td><td>{r.useCase}</td><td>{r.username}</td><td>{r.status}</td><td>{r.tokensIn}/{r.tokensOut}</td><td>{r.redactions}</td><td className="small">{r.detail}</td></tr>)}</tbody>
          </table>)}</Async>
      </Card>
    </>
  );
}
