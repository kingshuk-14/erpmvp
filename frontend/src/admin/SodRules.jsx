import { useState } from 'react';
import { Async, Badge, Card, Empty, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { iam } from '../platform/platformApi.js';
import { sod } from '../docs/docApi.js';
import { Feedback, useAction } from './common.jsx';

export default function SodRules() {
  const { can } = useAuth();
  const rules = useQuery(sod.rules, []);
  const viol = useQuery(sod.violations, []);
  const perms = useQuery(iam.permissions, []);
  const [run, st] = useAction();
  const blank = { code: '', permissionA: '', permissionB: '', description: '' };
  const [f, setF] = useState(blank);
  const options = (perms.data ?? []).map((p) => <option key={p.code} value={p.code}>{p.code}</option>);
  return (
    <>
      <PageHeader title="Segregation of duties" subtitle="Pairs of permissions one person (or one role) must not hold together. Granting both is refused; the access review below lists anyone who already does." />
      <Feedback state={st} />
      <Card title="Rules">
        <Async q={rules}>{(rows) => rows.length === 0 ? <Empty>No rules.</Empty> : (
          <table className="tbl compact" aria-label="SoD rules">
            <thead><tr><th>Rule</th><th>Permission A</th><th>Permission B</th><th>Description</th><th>Status</th><th /></tr></thead>
            <tbody>{rows.map((r) => (
              <tr key={r.number}><td className="mono">{r.number}</td><td className="mono">{r.data.permissionA}</td><td className="mono">{r.data.permissionB}</td><td>{r.data.description}</td>
                <td><Badge tone={r.status === 'ACTIVE' ? 'green' : 'gray'}>{r.status}</Badge></td>
                <td className="r">{can('iam.sod.update') && <button className="btn ghost" onClick={() => run(() => sod.setActive(r.number, r.status !== 'ACTIVE'), `${r.number} updated.`)}>{r.status === 'ACTIVE' ? 'Switch off' : 'Switch on'}</button>}</td></tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
      {can('iam.sod.update') && (
        <Card title="New rule">
          <form className="form-grid" aria-label="New SoD rule" onSubmit={async (e) => { e.preventDefault(); if (await run(() => sod.create({ ...f, active: true }), 'Rule created.')) setF(blank); }}>
            <label>Code<input value={f.code} onChange={(e) => setF({ ...f, code: e.target.value.toUpperCase() })} placeholder="SOD-PO-RELEASE" /></label>
            <label>Permission A<select value={f.permissionA} onChange={(e) => setF({ ...f, permissionA: e.target.value })}><option value="">Select…</option>{options}</select></label>
            <label>Permission B<select value={f.permissionB} onChange={(e) => setF({ ...f, permissionB: e.target.value })}><option value="">Select…</option>{options}</select></label>
            <label className="span2">Description<input value={f.description} onChange={(e) => setF({ ...f, description: e.target.value })} /></label>
            <div className="self-end"><button className="btn primary" disabled={st.busy || !f.code || !f.permissionA || !f.permissionB}>Create rule</button></div>
          </form>
        </Card>
      )}
      <Card title="Access review: who violates an active rule">
        <Async q={viol}>{(rows) => rows.length === 0 ? <Empty>No user or role violates an active rule.</Empty> : (
          <table className="tbl compact" aria-label="SoD violations">
            <thead><tr><th>Type</th><th>Subject</th><th>Rule</th><th>Permissions</th><th>Note</th></tr></thead>
            <tbody>{rows.map((v, i) => <tr key={i}><td>{v.subjectType}</td><td>{v.subject}</td><td className="mono">{v.rule}</td><td className="mono small">{v.permissionA} + {v.permissionB}</td><td className="small">{v.note}</td></tr>)}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}
