import { useState } from 'react';
import { Badge, Button, Card, DataTable, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { w1 } from '../docs/docApi.js';
import { Feedback, useAction } from './common.jsx';
import { LEVEL_TONE, securityEvents } from './w1Logic.js';
import { stamp } from './systemLogic.js';

/** Admin Console > Log and errors (PLATFORM-065/066/068/069/070): application log lines, server errors grouped by place, refusals and a trace by support reference. */
export default function LogPage() {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [level, setLevel] = useState('');
  const [text, setText] = useState('');
  const [ref, setRef] = useState('');
  const [trace, setTrace] = useState(null);
  const log = useQuery(() => w1.log(level || undefined, text || undefined), [level, text]);
  const errors = useQuery(() => w1.errors(false), [st.done]);
  const denials = useQuery(() => (can('ops.denial.read') ? w1.denials() : Promise.resolve([])), []);
  const sec = useQuery(() => (can('audit.event.read') ? w1.securityFeed(undefined, 5000) : Promise.resolve(null)), []);
  const on = log.data?.enabled;
  const lineColumns = [
    { key: 'at', header: 'When', accessor: (r) => stamp(r.at) },
    { key: 'level', header: 'Level', render: (r) => <Badge tone={LEVEL_TONE[r.level] ?? 'neutral'}>{r.level}</Badge>, accessor: (r) => r.level },
    { key: 'source', header: 'Source', accessor: (r) => r.source },
    { key: 'message', header: 'Message', accessor: (r) => r.message },
    { key: 'user', header: 'User', accessor: (r) => r.user },
    { key: 'requestId', header: 'Reference', accessor: (r) => r.requestId ?? '' },
  ];
  const errColumns = [
    { key: 'status', header: 'State', accessor: (r) => r.status },
    { key: 'count', header: 'Times', align: 'right', accessor: (r) => r.count },
    { key: 'exception', header: 'Error', accessor: (r) => r.exception },
    { key: 'frame', header: 'Where', accessor: (r) => r.frame },
    { key: 'lastAt', header: 'Last seen', accessor: (r) => stamp(r.lastAt) },
    { key: 'lastRequestId', header: 'Reference', accessor: (r) => r.lastRequestId ?? '' },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (can('ops.log.manage') && r.status === 'OPEN' ? <Button size="sm" busy={st.busy} onClick={() => run(() => w1.ackError(r.id), 'Error group acknowledged.')} aria-label={`Acknowledge ${r.exception}`}>Acknowledge</Button> : null) },
  ];
  const denColumns = [
    { key: 'at', header: 'When', accessor: (r) => stamp(r.at) },
    { key: 'user', header: 'User', accessor: (r) => r.user },
    { key: 'permission', header: 'Missing permission', accessor: (r) => r.permission ?? '' },
    { key: 'requestId', header: 'Reference', accessor: (r) => r.requestId ?? '' },
  ];
  const secColumns = [
    { key: 'at', header: 'When', accessor: (r) => stamp(r.at) },
    { key: 'actor', header: 'Who', accessor: (r) => r.actor },
    { key: 'action', header: 'Event', accessor: (r) => r.action },
    { key: 'object', header: 'Object', accessor: (r) => `${r.objectType ?? ''} ${r.objectId ?? ''}`.trim() },
    { key: 'detail', header: 'Detail', accessor: (r) => r.detail ?? '' },
  ];
  return (
    <>
      <PageHeader title="Log and errors" subtitle="What the system recorded: log lines, server errors grouped by place and refusals. Enter the reference from an error message to see everything recorded under it." />
      <Feedback state={st} />
      {log.data && !on && <div className="alert" role="status">The application log is switched off (configuration item ops.log.enabled). Nothing is recorded until it is switched on.</div>}
      <Card title="Trace by support reference">
        <form onSubmit={(e) => { e.preventDefault(); run(async () => setTrace(await w1.trace(ref.trim())), 'Trace loaded.'); }}>
          <label>Reference <input aria-label="Support reference" value={ref} onChange={(e) => setRef(e.target.value)} /></label> <Button type="submit" busy={st.busy}>Trace</Button>
        </form>
        {trace && <p role="status">Reference {trace.requestId}: {trace.log.length} log line(s), {trace.errorGroups.length} error group(s), {trace.denials.length} refusal(s).</p>}
      </Card>
      <Card title="Server errors, grouped">
        <DataTable columns={errColumns} rows={errors.data} loading={errors.data == null && !errors.error} label="Error groups" empty="No server errors recorded." paginated pageSize={15} />
      </Card>
      {can('ops.denial.read') && (
        <Card title="Refusals (missing permission)">
          <DataTable columns={denColumns} rows={denials.data} loading={denials.data == null && !denials.error} label="Refusals" empty="No refusals recorded." paginated pageSize={15} />
        </Card>
      )}
      {can('audit.event.read') && (
        <Card title="Security events (sign-ins, locks, role and session changes)">
          <DataTable columns={secColumns} rows={sec.data ? securityEvents(sec.data) : undefined} loading={!sec.data && !sec.error} label="Security events" empty="No security events recorded." paginated pageSize={15} />
        </Card>
      )}
      <Card title="Log lines" right={<>
        <label>Level <select aria-label="Level filter" value={level} onChange={(e) => setLevel(e.target.value)}><option value="">All</option><option>INFO</option><option>WARN</option><option>ERROR</option></select></label>{' '}
        <label>Text <input aria-label="Text filter" value={text} onChange={(e) => setText(e.target.value)} /></label></>}>
        <DataTable columns={lineColumns} rows={log.data?.entries} loading={!log.data && !log.error} label="Log lines" empty="No log lines." paginated pageSize={25} />
      </Card>
    </>
  );
}
