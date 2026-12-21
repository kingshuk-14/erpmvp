import { useState } from 'react';
import { Badge, Button, Card, DataTable, FormField, NotConfigured, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { mail } from '../docs/docApi.js';
import { Feedback, useAction } from './common.jsx';
import { DOC_TYPE_LABEL, STATUS_TONE, canRetry, explain, isEmail, statusLine } from './mailLogic.js';

/** Mail delivery log (WP-08): what the e-mail channel sent, what failed and why, retry, and a test message. Failures are visible here and never mark a document as sent. */
export default function MailLog() {
  const { can } = useAuth();
  const [filter, setFilter] = useState('');
  const [to, setTo] = useState('');
  const [kind, setKind] = useState('ALERT');
  const [run, st] = useAction();
  const status = useQuery(() => mail.status(), []);
  const list = useQuery(() => mail.deliveries({ status: filter || undefined, limit: 200 }), [filter]);
  const [note, setNote] = useState('');
  const outcome = (r) => `Delivery ${r.delivery?.id ?? ''}: ${r.result.status}${r.result.detail ? ` (${r.result.detail})` : ''}`;   // lists refresh by themselves: a successful send invalidates the queries
  const retry = async (row) => { setNote(''); const r = await run(() => mail.retry(row.id), ''); if (r) setNote(`Retried. ${outcome(r)}`); };
  const test = async () => { setNote(''); const r = await run(() => mail.test(kind, to.trim()), ''); if (r) setNote(`Test message. ${outcome(r)}`); };
  const s = status.data;
  const columns = [
    { key: 'id', header: 'No.', align: 'right', accessor: (r) => r.id },
    { key: 'lastAttemptAt', header: 'Last attempt', accessor: (r) => r.lastAttemptAt?.replace('T', ' ').replace(/\.\d+Z$|Z$/, ' UTC') },
    { key: 'docType', header: 'Type', accessor: (r) => DOC_TYPE_LABEL[r.docType] ?? r.docType },
    { key: 'recipients', header: 'Recipient', accessor: (r) => r.recipients.join(', ') },
    { key: 'subject', header: 'Subject' },
    { key: 'related', header: 'Document', accessor: (r) => [r.relatedKind, r.relatedNumber].filter(Boolean).join(' ') },
    { key: 'status', header: 'Outcome', render: (r) => <Badge tone={STATUS_TONE[r.status] ?? 'neutral'}>{r.status}</Badge>, accessor: (r) => r.status },
    { key: 'reason', header: 'What happened', render: (r) => <span data-testid={`mail-explain-${r.id}`}>{explain(r)}</span>, accessor: (r) => explain(r) },
    { key: 'attempts', header: 'Attempts', align: 'right', accessor: (r) => r.attempts },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (can('mail.log.retry') && canRetry(r) ? <Button size="sm" busy={st.busy} onClick={() => retry(r)} aria-label={`Retry delivery ${r.id}`}>Retry</Button> : null) },
  ];
  return (
    <>
      <PageHeader title="Mail delivery log" subtitle="Every message the e-mail channel handled: sent, failed or suppressed, with the reason. A failed message never marks its document as sent; retry it here once the cause is fixed." />
      {s && !s.enabled && <NotConfigured title="E-mail channel switched off">{statusLine(s)}</NotConfigured>}
      {s?.enabled && (
        <Card title="Channel">
          <p role="status" data-testid="mail-status">{statusLine(s)}</p>
          {s.problems.length > 0 && <ul role="alert" data-testid="mail-problems">{s.problems.map((p) => <li key={p}>{p}</li>)}</ul>}
        </Card>
      )}
      <Card title="Deliveries" right={
        <label>Outcome <select aria-label="Outcome filter" value={filter} onChange={(e) => setFilter(e.target.value)}>
          <option value="">All</option><option value="SENT">Sent</option><option value="FAILED">Failed</option><option value="SUPPRESSED">Suppressed</option>
        </select></label>}>
        <DataTable columns={columns} rows={list.data} loading={list.data == null && !list.error} error={list.error ? (list.error.errors ?? [String(list.error)]) : undefined}  label="Mail deliveries" empty="No messages yet." paginated pageSize={25} />
      </Card>
      {can('mail.test.send') && s?.enabled && (
        <Card title="Send a test message">
          <div className="form-grid" role="group" aria-label="Test message">
            <FormField label="Kind"><select value={kind} onChange={(e) => setKind(e.target.value)}>{Object.entries(DOC_TYPE_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></FormField>
            <FormField label="To" hint="The sender identity of the chosen kind is used."><input value={to} onChange={(e) => setTo(e.target.value)} placeholder="name@example.com" /></FormField>
          </div>
          <div className="actions"><Button variant="primary" busy={st.busy} disabled={!isEmail(to)} onClick={test}>Send test message</Button></div>
        </Card>
      )}
      <Feedback state={st} />
      {note && <div className="alert ok" role="status" data-testid="mail-note">{note}</div>}
    </>
  );
}
