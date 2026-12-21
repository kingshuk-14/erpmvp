import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { w2 } from '../docs/w2Api.js';
import { Async, Badge, Card, Empty, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { Feedback, useAction } from '../admin/common.jsx';
import { workflow } from '../docs/docApi.js';
import { showValue } from '../docs/fields.js';
import { useAuth } from './Auth.jsx';
import Delegations from './Delegations.jsx';
import TopBar from './TopBar.jsx';

/** Where a document of an approval request is opened (document type key "module.KIND"). */
export function docRoute(docType, docId) {
  const [module, kind] = String(docType).split('.');
  const base = { fi: '/finance/docs', mm: '/mm', wm: '/wm', src: '/src' }[module];
  return base && kind ? `${base}/${kind.toLowerCase()}/${encodeURIComponent(docId)}` : null;
}

function Request({ r, onDone, gone }) {
  const [comment, setComment] = useState('');
  const [run, st] = useAction();
  const d = r.data;
  const step = (d.steps ?? []).find((s) => s.level === d.currentLevel);
  const decide = (approve) => run(async () => { await (approve ? workflow.approve(r.number, comment) : workflow.reject(r.number, comment)); onDone?.(r); }, approve ? 'Approved.' : 'Rejected.');
  const link = docRoute(d.docType, d.docId);
  return (
    <Card title={d.title} right={<Badge tone="orange">Level {d.currentLevel} of {(d.steps ?? []).length}</Badge>}>
      <p className="muted small">
        {d.docType} {link ? <Link to={link} className="mono">{d.docId}</Link> : <span className="mono">{d.docId}</span>} · requested by {d.maker}
        {r.amount ? <> · <span className="num">{showValue({ type: 'MONEY' }, r.amount)}</span> {r.currency}</> : null}{step ? <> · needs <span className="mono">{step.permission}</span></> : null}
      </p>
      <Feedback state={st} />
      <div className="form-grid">
        <label className="span2">Comment (required to reject)<input value={comment} onChange={(e) => setComment(e.target.value)} aria-label={`Comment for ${r.number}`} /></label>
        <div className="self-end"><button className="btn primary" disabled={st.busy || gone} onClick={() => decide(true)}>Approve</button> <button className="btn danger" disabled={st.busy || gone} onClick={() => decide(false)}>Reject</button></div>
      </div>
    </Card>
  );
}

/** Opened from an approval link (PLATFORM-052): says which request the link is for, or why it cannot be used. The decision is taken on the request card below. */
function LinkNotice({ token }) {
  const q = useQuery(() => w2.approvalLink(token).catch((e) => ({ linkError: e.errors?.[0] ?? String(e) })), [token]);
  if (!q.data) return null;
  return q.data.linkError ? <div className="alert" role="alert">{q.data.linkError}</div> : <div className="alert ok" role="status">You opened the link for request {q.data.number}. Decide it below.</div>;
}

export default function Approvals() {
  const { can } = useAuth();
  const [params] = useSearchParams();
  const linkToken = params.get('link');
  const q = useQuery(workflow.inbox, []);
  // A decided request leaves the inbox on the next refresh; it stays on screen (buttons disabled) so its confirmation message is not lost.
  const [decided, setDecided] = useState({});
  return (
    <div className="solo">
      <TopBar title="Approvals" />
      <main className="content" id="main" tabIndex={-1}>
        <PageHeader title="Approvals" subtitle="Requests waiting for you: you hold the permission of the current level and did not make the request yourself." />
        {linkToken && <LinkNotice token={linkToken} />}
        <Async q={q}>{(rows) => {
          const shown = [...rows, ...Object.values(decided).filter((d) => !rows.some((r) => r.number === d.number))];
          return shown.length === 0 ? <Card><Empty>Nothing is waiting for your approval.</Empty></Card> : shown.map((r) => <Request key={r.number} r={r} gone={!rows.some((x) => x.number === r.number)} onDone={(d) => setDecided((m) => ({ ...m, [d.number]: d }))} />);
        }}</Async>
        {can('workflow.delegation.update') && <Delegations />}
      </main>
    </div>
  );
}
