import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Async, Badge, Card, Empty, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { Feedback, useAction } from '../admin/common.jsx';
import { workflow } from '../docs/docApi.js';
import { showValue } from '../docs/fields.js';
import TopBar from './TopBar.jsx';

/** Where a document of an approval request is opened (document type key "module.KIND"). */
export function docRoute(docType, docId) {
  const [module, kind] = String(docType).split('.');
  const base = { fi: '/finance/docs', mm: '/mm', wm: '/wm', src: '/src' }[module];
  return base && kind ? `${base}/${kind.toLowerCase()}/${encodeURIComponent(docId)}` : null;
}

function Request({ r, onDone }) {
  const [comment, setComment] = useState('');
  const [run, st] = useAction();
  const d = r.data;
  const step = (d.steps ?? []).find((s) => s.level === d.currentLevel);
  const decide = (approve) => run(async () => { await (approve ? workflow.approve(r.number, comment) : workflow.reject(r.number, comment)); onDone?.(); }, approve ? 'Approved.' : 'Rejected.');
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
        <div className="self-end"><button className="btn primary" disabled={st.busy} onClick={() => decide(true)}>Approve</button> <button className="btn danger" disabled={st.busy} onClick={() => decide(false)}>Reject</button></div>
      </div>
    </Card>
  );
}

export default function Approvals() {
  const q = useQuery(workflow.inbox, []);
  return (
    <div className="solo">
      <TopBar title="Approvals" />
      <main className="content">
        <PageHeader title="Approvals" subtitle="Requests waiting for you: you hold the permission of the current level and did not make the request yourself." />
        <Async q={q}>{(rows) => rows.length === 0 ? <Card><Empty>Nothing is waiting for your approval.</Empty></Card> : rows.map((r) => <Request key={r.number} r={r} />)}</Async>
      </main>
    </div>
  );
}
