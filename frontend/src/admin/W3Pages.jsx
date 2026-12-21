import { useState } from 'react';
import { Button } from '../components/ui.jsx';
import { downloadPdf } from '../docs/pdfDownload.js';
import { Feedback, useAction } from './common.jsx';
import { Badge, Card, DataTable, PageHeader, KpiTile } from '../components/ui.jsx';
import { TileGrid } from '../components/Tile.jsx';
import { useQuery } from '../api.js';
import { w3 } from '../docs/w3Api.js';
import { failedTotal, sumCounts, summaryRows } from './w3Logic.js';
import { stamp } from './systemLogic.js';

const errText = (e) => e?.errors?.[0] ?? String(e);

/** Admin Console > Security events (PLATFORM-121 viewer part): sign-in failures, role and user changes per day from the audit trail. Alert delivery is not part of this page (A-1209). */
export function SecurityEventsPage() {
  const [days, setDays] = useState('7');
  const q = useQuery(() => w3.securitySummary(Number(days)).catch((e) => ({ error: errText(e) })), [days]);
  const d = q.data;
  const dayColumns = [
    { key: 'day', header: 'Day', accessor: (r) => r.day },
    { key: 'event', header: 'Event', accessor: (r) => r.event },
    { key: 'count', header: 'Times', align: 'right', accessor: (r) => r.count },
  ];
  const userColumns = Object.entries(d?.failedByUser ?? {}).map(([user, count]) => ({ user, count })).sort((a, b) => b.count - a.count);
  const recentColumns = [
    { key: 'at', header: 'When', accessor: (r) => stamp(r.at) },
    { key: 'actor', header: 'Who', accessor: (r) => r.actor },
    { key: 'action', header: 'Event', accessor: (r) => r.action },
    { key: 'detail', header: 'Detail', accessor: (r) => r.detail ?? '' },
  ];
  return (
    <>
      <PageHeader title="Security events" subtitle="Sign-in failures, lock-outs, role and user changes from the audit trail. A summary only: where alerts are sent is a separate decision." />
      <Card><div className="form-grid"><label>Days to show <select aria-label="Days to show" value={days} onChange={(e) => setDays(e.target.value)}><option value="1">1</option><option value="7">7</option><option value="30">30</option><option value="90">90</option></select></label></div></Card>
      {d?.error && <div className="alert" role="alert">{d.error}</div>}
      {d && !d.error && (
        <>
          <TileGrid kind="stat" role="group" aria-label="Security summary">
            <KpiTile label="Security events" value={sumCounts(d.totals)} tone="green" />
            <KpiTile label="Failures" value={failedTotal(d.totals)} tone={failedTotal(d.totals) ? 'orange' : 'green'} />
            <KpiTile label="Users with failures" value={Object.keys(d.failedByUser ?? {}).length} tone={Object.keys(d.failedByUser ?? {}).length ? 'orange' : 'green'} />
          </TileGrid>
          {d.truncated && <div className="alert" role="status">The period has more events than the summary reads. Narrow the number of days.</div>}
          <Card title="Per day"><DataTable columns={dayColumns} rows={summaryRows(d)} label="Security events per day" empty="No security events in this period." /></Card>
          <Card title="Failures per user"><DataTable columns={[{ key: 'user', header: 'User', accessor: (r) => r.user }, { key: 'count', header: 'Failures', align: 'right', accessor: (r) => r.count }]} rows={userColumns} label="Failures per user" empty="No failures." /></Card>
          <Card title="Latest events"><DataTable columns={recentColumns} rows={d.recent} label="Latest security events" empty="Nothing recorded." /></Card>
        </>
      )}
    </>
  );
}

/** Admin Console > Overdue data subject requests (PLATFORM-123): open requests past their due date and counts per status. */
export function RequestsOverduePage() {
  const q = useQuery(() => w3.requestsOverdue().catch((e) => ({ error: errText(e) })), []);
  const d = q.data;
  const columns = [
    { key: 'number', header: 'Request', accessor: (r) => r.number },
    { key: 'requestType', header: 'Type', accessor: (r) => r.requestType },
    { key: 'status', header: 'State', render: (r) => <Badge tone="orange">{r.status}</Badge>, accessor: (r) => r.status },
    { key: 'dueOn', header: 'Due on', accessor: (r) => r.dueOn },
    { key: 'daysLate', header: 'Days late', align: 'right', accessor: (r) => r.daysLate },
  ];
  const states = Object.entries(d?.byStatus ?? {});
  return (
    <>
      <PageHeader title="Overdue data subject requests" subtitle="Requests that are still open after their due date. The due date is entered on each request; no statutory period is built in." />
      {d?.error && <div className="alert" role="alert">{d.error}</div>}
      {d && !d.error && (
        <>
          <TileGrid kind="stat" role="group" aria-label="Request summary">
            <KpiTile label="Overdue" value={d.overdue.length} tone={d.overdue.length ? 'orange' : 'green'} />
            {states.map(([s, n]) => <KpiTile key={s} label={s} value={n} tone="green" />)}
          </TileGrid>
          <Card title="Overdue requests"><DataTable columns={columns} rows={d.overdue} label="Overdue requests" empty="No request is overdue." /></Card>
        </>
      )}
    </>
  );
}

/** Admin Console > Archive of issued output (PLATFORM-057): what was issued, by whom, with its hash; download the exact bytes or check them again. Nothing here can change or remove an item. */
export function ArchivePage() {
  const [run, st] = useAction();
  const [type, setType] = useState('');
  const [msg, setMsg] = useState('');
  const q = useQuery(() => w3.archiveList({ outputType: type.trim() || undefined }).catch((e) => ({ error: errText(e) })), [type]);
  const columns = [
    { key: 'number', header: 'Item', accessor: (r) => r.number },
    { key: 'outputType', header: 'Type', accessor: (r) => r.outputType },
    { key: 'ref', header: 'Reference', accessor: (r) => r.ref },
    { key: 'version', header: 'Version', align: 'right', accessor: (r) => r.version },
    { key: 'size', header: 'Bytes', align: 'right', accessor: (r) => r.size },
    { key: 'archivedBy', header: 'Archived by', accessor: (r) => r.archivedBy },
    { key: 'archivedAt', header: 'When', accessor: (r) => stamp(r.archivedAt) },
    { key: 'sha', header: 'SHA-256', accessor: (r) => String(r.sha256).slice(0, 12) },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (
      <>
        <Button size="sm" busy={st.busy} aria-label={`Download ${r.number}`} onClick={() => run(async () => downloadPdf(await w3.archiveDownload(r.number)), 'Downloaded.')}>Download</Button>{' '}
        <Button size="sm" busy={st.busy} aria-label={`Verify ${r.number}`} onClick={() => run(async () => { const v = await w3.archiveVerify(r.number); setMsg(`${r.number}: ${v.intact ? 'the stored file is intact' : 'the stored file does NOT match its hash'}`); }, 'Checked.')}>Verify</Button>
      </>) },
  ];
  return (
    <>
      <PageHeader title="Archive of issued output" subtitle="The exact PDF that was issued, stored once and never changed. A corrected document is archived as a new version. Modules archive when they issue; nothing is removed here." />
      <Feedback state={st} />
      {q.data?.error && <div className="alert" role="alert">{q.data.error}</div>}
      {q.data?.enabled === false && <div className="alert" role="status">The archive is switched off (configuration item documents.archive.enabled). Nothing new is stored until it is switched on.</div>}
      {msg && <div className="alert ok" role="status">{msg}</div>}
      <Card><div className="form-grid"><label>Output type (blank = all) <input aria-label="Output type" value={type} onChange={(e) => setType(e.target.value)} placeholder="HRLETTER" /></label></div></Card>
      {q.data && !q.data.error && <Card title="Archived items"><DataTable columns={columns} rows={q.data.items} label="Archived items" empty="Nothing has been archived." /></Card>}
    </>
  );
}
