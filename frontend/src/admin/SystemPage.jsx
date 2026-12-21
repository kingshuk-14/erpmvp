import { useState } from 'react';
import { Badge, Button, Card, DataTable, KpiTile, PageHeader } from '../components/ui.jsx';
import { TileGrid } from '../components/Tile.jsx';
import { useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { ops } from '../docs/docApi.js';
import { Feedback, useAction } from './common.jsx';
import { SEVERITY_TONE, everyText, jobState, jobTone, sortIndicators, stamp } from './systemLogic.js';

/** Admin Console > System (PLATFORM-061/064/067/113): is the system healthy, did the scheduled jobs run, is the event outbox draining. Run a job now, retry dead events. */
export default function SystemPage() {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [job, setJob] = useState('');
  const sys = useQuery(() => ops.system(), [st.done]);
  const runs = useQuery(() => (can('ops.job.read') ? ops.runs(job || undefined) : Promise.resolve([])), [job, st.done]);
  const outbox = useQuery(() => (can('events.outbox.read') ? ops.outbox('DEAD') : Promise.resolve([])), [st.done]);
  const s = sys.data;
  const jobColumns = [
    { key: 'name', header: 'Job', accessor: (r) => r.name },
    { key: 'every', header: 'Every', accessor: (r) => everyText(r.intervalSeconds) },
    { key: 'scheduled', header: 'Timer on this system', accessor: (r) => (r.scheduled ? 'Yes' : 'No') },
    { key: 'state', header: 'State', render: (r) => <Badge tone={jobTone(r)}>{jobState(r)}</Badge>, accessor: (r) => jobState(r) },
    { key: 'lastRunAt', header: 'Last run', accessor: (r) => stamp(r.lastRunAt) },
    { key: 'lastSuccessAt', header: 'Last success', accessor: (r) => stamp(r.lastSuccessAt) },
    { key: 'runs', header: 'Runs', align: 'right', accessor: (r) => r.runs },
    { key: 'failures', header: 'Failures', align: 'right', accessor: (r) => r.failures },
    { key: 'lastError', header: 'Last error', accessor: (r) => r.lastError ?? '' },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (can('ops.job.run') ? <Button size="sm" busy={st.busy} onClick={() => run(() => ops.runNow(r.name), `${r.name}: run requested.`)} aria-label={`Run ${r.name} now`}>Run now</Button> : null) },
  ];
  const runColumns = [
    { key: 'startedAt', header: 'Started', accessor: (r) => stamp(r.startedAt) },
    { key: 'job', header: 'Job', accessor: (r) => r.job },
    { key: 'outcome', header: 'Outcome', accessor: (r) => r.outcome },
    { key: 'manual', header: 'By', accessor: (r) => (r.manual ? 'A person (run now)' : 'Timer') },
    { key: 'durationMs', header: 'Duration (ms)', align: 'right', accessor: (r) => r.durationMs },
    { key: 'error', header: 'Error', accessor: (r) => r.error ?? '' },
  ];
  const deadColumns = [
    { key: 'number', header: 'Event', accessor: (r) => r.number },
    { key: 'topic', header: 'Topic', accessor: (r) => r.data?.topic },
    { key: 'attempts', header: 'Attempts', align: 'right', accessor: (r) => r.data?.attempts },
    { key: 'error', header: 'Error', accessor: (r) => r.data?.error ?? '' },
  ];
  return (
    <>
      <PageHeader title="System" subtitle="Health at a glance: indicators from every module, the scheduled jobs and the event outbox. Quote the reference shown in an error message when you ask for support." />
      <Feedback state={st} />
      {sys.error && <div className="alert" role="alert">{sys.error.errors?.[0] ?? String(sys.error)}</div>}
      {s && (
        <Card title="Status">
          <TileGrid kind="stat" role="group" aria-label="System status">
            <KpiTile label="Overall" value={s.status} tone={SEVERITY_TONE[s.status]} />
            <KpiTile label="Version" value={s.version} />
            <KpiTile label="Jobs timer" value={s.jobsEnabled ? 'On' : 'Off'} hint={s.jobsEnabled ? `Running: ${s.jobNames}` : 'alphavyne.jobs.enabled is false: no job runs by itself'} />
          </TileGrid>
          <table className="tbl compact" aria-label="Indicators"><thead><tr><th>Indicator</th><th className="r">Value</th><th>State</th><th>What to do</th></tr></thead>
            <tbody>{sortIndicators(s.indicators).map((i) => <tr key={i.key}><td>{i.label}</td><td className="r">{i.value}</td><td><Badge tone={SEVERITY_TONE[i.severity]}>{i.severity}</Badge></td><td>{i.severity === 'OK' ? '' : i.hint}</td></tr>)}</tbody></table>
        </Card>
      )}
      <Card title="Scheduled jobs">
        <DataTable columns={jobColumns} rows={s?.jobs} loading={!s && !sys.error} label="Scheduled jobs" empty="No jobs are registered." />
      </Card>
      <Card title="Job history (failed runs and runs started by a person)" right={<label>Job <select aria-label="Job filter" value={job} onChange={(e) => setJob(e.target.value)}><option value="">All</option>{(s?.jobs ?? []).map((j) => <option key={j.name} value={j.name}>{j.name}</option>)}</select></label>}>
        <DataTable columns={runColumns} rows={runs.data} loading={runs.data == null && !runs.error} label="Job history" empty="No failed or manual runs." paginated pageSize={15} />
      </Card>
      {can('events.outbox.read') && (
        <Card title="Dead outbox events" right={can('events.outbox.dispatch') && <><Button size="sm" busy={st.busy} onClick={() => run(() => ops.dispatch(), 'Dispatch run.')}>Dispatch now</Button> <Button size="sm" busy={st.busy} onClick={() => run(() => ops.retryDead(), 'Dead events queued again.')}>Retry dead events</Button></>}>
          <DataTable columns={deadColumns} rows={outbox.data} loading={outbox.data == null && !outbox.error} label="Dead outbox events" empty="No dead events." paginated pageSize={15} />
        </Card>
      )}
    </>
  );
}
