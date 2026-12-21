import { useState } from 'react';
import { Async, Button, Card, Empty, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { w3 } from '../docs/w3Api.js';
import { downloadCsv } from '../docs/csvDownload.js';
import { Feedback, useAction } from './common.jsx';
import { auditParams } from './w3Logic.js';

const PAGE = 50;

/** Admin Console > Audit log (PLATFORM-073 and the audit viewer): filter by module, user, object, action prefix and dates; page through; export the filtered trail as CSV. */
export default function AuditViewer() {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [f, setF] = useState({ module: '', actor: '', objectType: '', objectId: '', action: '', from: '', to: '', limit: '500' });
  const [page, setPage] = useState(0);
  const params = auditParams(f);
  const q = useQuery(() => w3.auditEvents(params), [JSON.stringify(params)]);
  const set = (k) => (e) => { setF({ ...f, [k]: e.target.value }); setPage(0); };
  const rows = q.data ?? [];
  const pages = Math.max(1, Math.ceil(rows.length / PAGE));
  const shown = rows.slice(page * PAGE, page * PAGE + PAGE);
  const exportCsv = () => run(async () => {
    const { limit, ...rest } = params; // the export takes every matching row (up to the server maximum)
    const r = await w3.auditExport(rest);
    downloadCsv(r.filename, new TextDecoder('utf-8').decode(Uint8Array.from(atob(r.base64), (c) => c.charCodeAt(0))));
  }, 'The audit trail was exported. The export itself is recorded in the audit log.');
  return (
    <>
      <PageHeader title="Audit log" subtitle="Who did what, when, with before and after values. Entries are append-only; only the retention job removes entries older than the retention period." />
      <Feedback state={st} />
      <Card>
        <div className="actions">
          {[['module', 'Module'], ['actor', 'User'], ['objectType', 'Object type'], ['objectId', 'Object id'], ['action', 'Action starts with']].map(([k, l]) => (
            <label key={k} className="inline"><span className="muted">{l}</span><input value={f[k]} onChange={set(k)} aria-label={l} /></label>
          ))}
          <label className="inline"><span className="muted">From</span><input type="date" value={f.from} onChange={set('from')} aria-label="From date" /></label>
          <label className="inline"><span className="muted">To</span><input type="date" value={f.to} onChange={set('to')} aria-label="To date" /></label>
          <label className="inline"><span className="muted">Rows</span><select value={f.limit} onChange={set('limit')} aria-label="Rows"><option>100</option><option>500</option><option>2000</option></select></label>
          {can('audit.event.export') && <Button busy={st.busy} onClick={exportCsv}>Export CSV</Button>}
        </div>
        <Async q={q}>{() => rows.length === 0 ? <Empty>No audit entries match.</Empty> : (
          <>
            <table className="tbl compact" aria-label="Audit events">
              <thead><tr><th>When</th><th>User</th><th>Module</th><th>Action</th><th>Object</th><th>Detail</th></tr></thead>
              <tbody>{shown.map((r) => (
                <tr key={r.id}><td className="small">{String(r.at).replace('T', ' ').slice(0, 19)}</td><td>{r.actor}</td><td>{r.module}</td><td className="mono small">{r.action}</td><td className="small">{r.objectType} <span className="mono">{r.objectId}</span></td>
                  <td className="small">{r.detail}{(r.before || r.after) && <details><summary className="muted">before / after</summary><pre className="small">{JSON.stringify({ before: r.before, after: r.after }, null, 2)}</pre></details>}</td></tr>
              ))}</tbody>
            </table>
            <div className="actions" role="navigation" aria-label="Audit pages">
              <Button size="sm" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</Button>
              <span className="small muted" role="status">Page {page + 1} of {pages} ({rows.length} entries)</span>
              <Button size="sm" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>Next</Button>
            </div>
          </>
        )}</Async>
      </Card>
    </>
  );
}
