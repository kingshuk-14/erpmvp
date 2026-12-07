import { useState } from 'react';
import { Async, Card, Empty, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { audit } from '../docs/docApi.js';

export default function AuditViewer() {
  const [f, setF] = useState({ module: '', actor: '', objectType: '', objectId: '', limit: '100' });
  const q = useQuery(() => audit.events(f), [JSON.stringify(f)]);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  return (
    <>
      <PageHeader title="Audit log" subtitle="Who did what, when, with before and after values. Entries are append-only." />
      <Card>
        <div className="actions">
          {[['module', 'Module'], ['actor', 'User'], ['objectType', 'Object type'], ['objectId', 'Object id']].map(([k, l]) => (
            <label key={k} className="inline"><span className="muted">{l}</span><input value={f[k]} onChange={set(k)} aria-label={l} /></label>
          ))}
          <label className="inline"><span className="muted">Rows</span><select value={f.limit} onChange={set('limit')} aria-label="Rows"><option>50</option><option>100</option><option>500</option></select></label>
        </div>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No audit entries match.</Empty> : (
          <table className="tbl compact" aria-label="Audit events">
            <thead><tr><th>When</th><th>User</th><th>Module</th><th>Action</th><th>Object</th><th>Detail</th></tr></thead>
            <tbody>{rows.map((r) => (
              <tr key={r.id}><td className="small">{String(r.at).replace('T', ' ').slice(0, 19)}</td><td>{r.actor}</td><td>{r.module}</td><td className="mono small">{r.action}</td><td className="small">{r.objectType} <span className="mono">{r.objectId}</span></td>
                <td className="small">{r.detail}{(r.before || r.after) && <details><summary className="muted">before / after</summary><pre className="small">{JSON.stringify({ before: r.before, after: r.after }, null, 2)}</pre></details>}</td></tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}
