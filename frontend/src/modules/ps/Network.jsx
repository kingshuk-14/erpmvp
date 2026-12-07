import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { ps } from '../../docs/docApi.js';

export const FORMATS = [['MSPXML', 'Microsoft Project XML'], ['P6XER', 'Primavera P6 XER'], ['P6XML', 'Primavera P6 XML (PMXML)']];
const DAY = 86400000;
const t = (s) => Date.parse(s + 'T00:00:00Z');
const bp = (v) => (v == null ? '-' : (v / 100).toFixed(1) + ' %');

/** Gantt-style view drawn as SVG from the computed schedule; critical activities are red. */
export function Gantt({ schedule }) {
  const rows = schedule.rows;
  const start = t(schedule.start);
  const end = Math.max(...rows.map((r) => t(r.earlyFinish)), t(schedule.finish)) + DAY;
  const span = Math.max(1, (end - start) / DAY);
  const L = 190, W = 760, H = 26, top = 24;
  const x = (d) => L + ((t(d) - start) / DAY / span) * W;
  const ticks = [0, 0.25, 0.5, 0.75, 1].map((f) => new Date(start + f * span * DAY).toISOString().slice(0, 10));
  return (
    <svg role="img" aria-label="Gantt chart" data-testid="gantt" width={L + W + 20} height={top + rows.length * H + 10} style={{ maxWidth: '100%' }}>
      {ticks.map((d) => <g key={d}><line x1={x(d)} x2={x(d)} y1={top - 4} y2={top + rows.length * H} stroke="#d8dde6" /><text x={x(d)} y={14} fontSize="10" textAnchor="middle" fill="#5b6575">{d}</text></g>)}
      {rows.map((r, i) => {
        const y = top + i * H;
        const x0 = x(r.earlyStart), x1 = Math.max(x0 + 3, x(r.earlyFinish) + W / span);
        return (
          <g key={r.id} data-activity={r.id} data-critical={r.critical ? 'yes' : 'no'}>
            <text x={4} y={y + 16} fontSize="12" fill="#1f2937">{r.id} {r.name.slice(0, 20)}</text>
            {r.duration === 0
              ? <polygon points={`${x0},${y + 13} ${x0 + 7},${y + 5} ${x0 + 14},${y + 13} ${x0 + 7},${y + 21}`} fill={r.critical ? '#c62828' : '#1b5e9e'} />
              : <rect x={x0} y={y + 5} width={x1 - x0} height={16} rx="2" fill={r.critical ? '#c62828' : '#1b5e9e'}><title>{`${r.id}: ${r.earlyStart} to ${r.earlyFinish}, float ${r.totalFloat} d${r.critical ? ', critical' : ''}`}</title></rect>}
          </g>
        );
      })}
    </svg>
  );
}

function ScheduleCard({ number }) {
  const q = useQuery(() => ps.schedule(number), [number]);
  return (
    <Card title="Schedule and critical path">
      <Async q={q}>{(r) => (
        <>
          <p role="status" data-testid="schedule-summary">Calendar: {r.calendar}. Start {r.start}, finish {r.finish} ({r.durationDays} working days). {r.criticalActivities} critical activit{r.criticalActivities === 1 ? 'y' : 'ies'}{r.targetDate ? `; target ${r.targetDate}${r.negativeFloat ? ', NEGATIVE FLOAT (the target is missed)' : ', met'}` : ''}.</p>
          <p data-testid="critical-path">Critical path (driving chain): <strong>{r.criticalPath.join(' → ') || 'none'}</strong></p>
          <Gantt schedule={r} />
          <table className="tbl compact" aria-label="Schedule"><thead><tr><th>ID</th><th>Name</th><th className="r">Days</th><th>Predecessors</th><th>Early start</th><th>Early finish</th><th>Late finish</th><th className="r">Total float</th><th>Critical</th></tr></thead>
            <tbody>{r.rows.map((x) => <tr key={x.id} className={x.critical ? 'critical-row' : ''} style={x.critical ? { background: '#fdecea' } : undefined}><td className="mono">{x.id}</td><td>{x.name}</td><td className="r">{x.duration}</td><td>{x.preds ?? ''}</td><td>{x.earlyStart}</td><td>{x.earlyFinish}</td><td>{x.lateFinish}</td><td className="r">{x.totalFloat}</td><td>{x.critical ? 'Critical' : ''}</td></tr>)}</tbody></table>
          <p role="note">{r.assumption}</p>
        </>
      )}</Async>
    </Card>
  );
}

export function Histogram({ data }) {
  const max = Math.max(...data.map((d) => d.runs));
  const W = 620, H = 160, bw = Math.max(2, Math.min(40, W / data.length - 2));
  return (
    <svg role="img" aria-label="Finish date histogram" data-testid="histogram" width={W + 20} height={H + 34} style={{ maxWidth: '100%' }}>
      {data.map((d, i) => { const h = (d.runs / max) * H; return <g key={d.finish}><rect x={10 + i * (W / data.length)} y={H - h + 4} width={bw} height={h} fill="#1b5e9e"><title>{`${d.finish}: ${d.runs} runs, cumulative ${bp(d.cumulativeBp)}`}</title></rect></g>; })}
      <text x={10} y={H + 22} fontSize="10" fill="#5b6575">{data[0].finish}</text>
      <text x={W + 10} y={H + 22} fontSize="10" textAnchor="end" fill="#5b6575">{data[data.length - 1].finish}</text>
    </svg>
  );
}

function RiskCard({ number }) {
  const [f, setF] = useState({ iterations: '2000', seed: '42', target: '' });
  const [applied, setApplied] = useState(f);
  const q = useQuery(() => ps.risk(number, applied), [number, applied.iterations, applied.seed, applied.target]);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  return (
    <Card title="Schedule-risk simulation (Monte Carlo)">
      <div className="form-grid" role="group" aria-label="Simulation settings">
        <label>Iterations<input value={f.iterations} onChange={set('iterations')} /></label>
        <label>Seed<input value={f.seed} onChange={set('seed')} /></label>
        <label>Target finish date<input value={f.target} onChange={set('target')} placeholder="YYYY-MM-DD" /></label>
      </div>
      <button className="btn" onClick={() => setApplied(f)}>Run simulation</button>
      <Async q={q}>{(r) => (
        <>
          {r.confidenceBp != null && <p role="status" data-testid="confidence">Confidence of finishing by {r.targetDate}: <strong>{bp(r.confidenceBp)}</strong> ({r.iterations} runs, seed {r.seed}). Deterministic finish {r.deterministicFinish}.</p>}
          {r.confidenceBp == null && <p role="status">{r.iterations} runs, seed {r.seed}. Deterministic finish {r.deterministicFinish}. Enter a target date to get a confidence level.</p>}
          <Histogram data={r.histogram} />
          <table className="tbl compact" aria-label="Percentiles"><thead><tr><th>Percentile</th><th>Finish</th><th className="r">Working days</th></tr></thead>
            <tbody>{r.percentiles.map((p) => <tr key={p.percentile}><td>P{p.percentile}</td><td>{p.finish}</td><td className="r">{p.workingDays}</td></tr>)}</tbody></table>
          <table className="tbl compact" aria-label="Criticality index"><thead><tr><th>Activity</th><th>Name</th><th className="r">Criticality</th></tr></thead>
            <tbody>{r.criticality.map((c) => <tr key={c.id}><td className="mono">{c.id}</td><td>{c.name}</td><td className="r">{bp(c.criticalityBp)}</td></tr>)}</tbody></table>
          <p role="note">{r.assumption}</p>
        </>
      )}</Async>
    </Card>
  );
}

function ExportCard({ number }) {
  const { can } = useAuth();
  const [format, setFormat] = useState('MSPXML');
  const [run, st] = useAction();
  const [file, setFile] = useState(null);
  if (!can('ps.network.exchange')) return null;
  const go = async () => {
    const r = await run(() => ps.exportNetwork(number, format), 'Exported.');
    if (r) {
      setFile(r);
      const a = document.createElement('a');
      a.href = URL.createObjectURL(new Blob([r.content], { type: 'text/plain' })); a.download = r.filename; document.body.appendChild(a); a.click(); a.remove();
    }
  };
  return (
    <Card title="Export to MS Project / Primavera P6">
      <label>Format<select aria-label="Export format" value={format} onChange={(e) => setFormat(e.target.value)}>{FORMATS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select></label>{' '}
      <button className="btn" disabled={st.busy} onClick={go}>Export</button>
      <Feedback state={st} />
      {file && <details open><summary>{file.filename} ({file.content.length} characters)</summary><pre data-testid="export-content" style={{ maxHeight: 220, overflow: 'auto' }}>{file.content}</pre></details>}
    </Card>
  );
}

export const networkExtras = (doc) => (
  <>
    <ScheduleCard number={doc.number} />
    <RiskCard number={doc.number} />
    <ExportCard number={doc.number} />
  </>
);

/** Import page: parses a schedule file for a project, shows warnings, optionally creates the network. */
export function NetworkImport() {
  const { can } = useAuth();
  const [f, setF] = useState({ project: '', format: 'MSPXML', content: '' });
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const submit = (create) => async () => {
    const r = await run(() => ps.importNetwork(f.project, { format: f.format, content: f.content, create }), create ? 'Network created.' : 'File read; nothing was created.');
    if (r) setRes(r);
  };
  const onFile = async (e) => { const file = e.target.files?.[0]; if (file) setF({ ...f, content: await file.text() }); };
  return (
    <>
      <PageHeader title="Import a schedule" subtitle="Read a Microsoft Project XML, Primavera P6 XER or P6 XML (PMXML) file into an activity network of a project. Preview first; creating needs the permission to create networks." />
      <Card>
        <div className="form-grid" role="group" aria-label="Import">
          <label>Project<input value={f.project} onChange={set('project')} placeholder="Project number" /></label>
          <label>Format<select value={f.format} onChange={set('format')}>{FORMATS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select></label>
          <label>File<input type="file" aria-label="Schedule file" onChange={onFile} /></label>
        </div>
        <label>File content<textarea aria-label="Schedule file content" rows={8} style={{ width: '100%' }} value={f.content} onChange={set('content')} /></label>
        <div className="actions"><button className="btn" disabled={st.busy || !can('ps.network.exchange')} onClick={submit(false)}>Preview</button> <button className="btn primary" disabled={st.busy || !can('ps.network.exchange')} onClick={submit(true)}>Import and create network</button></div>
        <Feedback state={st} />
      </Card>
      {res && (
        <Card title={`${res.lines.length} activities read${res.network ? `, network ${res.network} created` : ''}`}>
          {res.network && <p role="status">Created <Link to={`/ps/psnetwork/${res.network}`}>{res.network}</Link>.</p>}
          {res.warnings.length > 0 && <ul aria-label="Import warnings">{res.warnings.map((w, i) => <li key={i}>{w}</li>)}</ul>}
          <table className="tbl compact" aria-label="Imported activities"><thead><tr><th>ID</th><th>Name</th><th className="r">Days</th><th>Predecessors</th></tr></thead>
            <tbody>{res.lines.map((l) => <tr key={l.id}><td className="mono">{l.id}</td><td>{l.name}</td><td className="r">{l.duration}</td><td>{l.preds ?? ''}</td></tr>)}</tbody></table>
        </Card>
      )}
    </>
  );
}

/** Resource loading per resource and day, and levelling with an optional apply. */
export function Resources() {
  const { can } = useAuth();
  const [f, setF] = useState({ resource: '', from: '', to: '' });
  const q = useQuery(() => ps.loading(f), [f.resource, f.from, f.to]);
  const [run, st] = useAction();
  const [plan, setPlan] = useState(null);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const level = (apply) => async () => { const r = await run(() => ps.level({ resource: f.resource || undefined, apply }), apply ? 'Levelled starts applied.' : 'Levelling proposal calculated; nothing was changed.'); if (r) setPlan(r); };
  return (
    <>
      <PageHeader title="Resource loading and levelling" subtitle="Units needed per resource and working day across every active network you may see. Overloaded days exceed the resource capacity. Levelling proposes later starts; applying writes them to the networks." />
      <Card><div className="form-grid" role="group" aria-label="Filter">
        <label>Resource<input value={f.resource} onChange={set('resource')} /></label>
        <label>From<input value={f.from} onChange={set('from')} placeholder="YYYY-MM-DD" /></label>
        <label>To<input value={f.to} onChange={set('to')} placeholder="YYYY-MM-DD" /></label>
      </div></Card>
      <Async q={q}>{(r) => (
        <>
          <p role="note">{r.basis}</p>
          {r.unconfigured.length > 0 && <p role="alert">Resources without a configured capacity: {r.unconfigured.join(', ')}.</p>}
          <Card title="Loading by resource">
            {r.resources.length === 0 ? <Empty>No resource loading.</Empty> : <LoadingTable resources={r.resources} />}
          </Card>
        </>
      )}</Async>
      <Card title="Levelling">
        <div className="actions"><button className="btn" disabled={st.busy || !can('ps.network.level')} onClick={level(false)}>Calculate levelling</button> <button className="btn primary" disabled={st.busy || !can('ps.network.level')} onClick={level(true)}>Level and apply</button></div>
        <Feedback state={st} />
        {plan && (
          <>
            <p role="status" data-testid="level-summary">Overloaded days: before {sum(plan.before)}, after {sum(plan.after)}.{plan.applied ? ` Applied to ${plan.applied.length} network(s): ${plan.applied.join(', ') || 'none needed'}.` : ''}</p>
            <table className="tbl compact" aria-label="Levelling networks"><thead><tr><th>Network</th><th>Project</th><th>Planned finish</th><th>Levelled finish</th><th className="r">Extends by (days)</th><th className="r">Moved</th><th>Target</th></tr></thead>
              <tbody>{plan.networks.map((n) => <tr key={n.network}><td className="mono">{n.network}</td><td>{n.project}</td><td>{n.plannedFinish}</td><td>{n.levelledFinish}</td><td className="r">{n.extendsByDays}</td><td className="r">{n.movedActivities}</td><td>{n.missesTarget ? 'Missed' : '-'}</td></tr>)}</tbody></table>
            <table className="tbl compact" aria-label="Levelled activities"><thead><tr><th>Network</th><th>Activity</th><th>Resource</th><th>Planned start</th><th>Levelled start</th><th className="r">Delay (days)</th></tr></thead>
              <tbody>{plan.activities.map((a) => <tr key={a.network + a.id}><td className="mono">{a.network}</td><td>{a.id} {a.name}</td><td>{a.resource}</td><td>{a.plannedStart}</td><td>{a.levelledStart}</td><td className="r">{a.delayDays}</td></tr>)}</tbody></table>
            <p role="note">{plan.assumption}</p>
          </>
        )}
      </Card>
    </>
  );
}

const sum = (s) => s.resources.reduce((a, r) => a + r.overloadedDays, 0);

function LoadingTable({ resources }) {
  return (
    <>
      <table className="tbl compact" aria-label="Resource loading"><thead><tr><th>Resource</th><th className="r">Capacity/day</th><th className="r">Peak units</th><th className="r">Overloaded days</th><th className="r">Unit-days</th></tr></thead>
        <tbody>{resources.map((r) => <tr key={r.resource} style={r.overloadedDays ? { background: '#fdecea' } : undefined}><td className="mono">{r.resource}</td><td className="r">{r.capacityPerDay}</td><td className="r">{r.peakUnits}</td><td className="r">{r.overloadedDays}</td><td className="r">{r.unitDays}</td></tr>)}</tbody></table>
      {resources.map((r) => (
        <table key={r.resource} className="tbl compact" aria-label={`Weekly loading ${r.resource}`}><caption>{r.resource}: weekly peak against capacity {r.capacityPerDay}</caption><thead><tr><th>Week of</th><th className="r">Peak units</th><th className="r">Unit-days</th><th className="r">Overloaded days</th><th>Load</th></tr></thead>
          <tbody>{r.weekly.map((w) => <tr key={w.weekStart}><td>{w.weekStart}</td><td className="r">{w.peakUnits}</td><td className="r">{w.unitDays}</td><td className="r">{w.overloadedDays}</td><td><svg width="120" height="10" role="img" aria-label={`load ${w.peakUnits} of ${r.capacityPerDay}`}><rect width={Math.min(120, 120 * w.peakUnits / Math.max(1, r.capacityPerDay))} height="10" fill={w.overloadedDays ? '#c62828' : '#1b5e9e'} /></svg></td></tr>)}</tbody></table>
      ))}
    </>
  );
}
