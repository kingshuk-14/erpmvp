import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Async, Badge, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { hcmA1 } from './hcmA1Api.js';
import { downloadCsv } from '../../docs/csvDownload.js';
import { columnParam, hoursText, mondayOf, probationText, utilisationTone } from './hcmA1Logic.js';

const iso = (d) => d.toISOString().slice(0, 10);
const today = () => iso(new Date());
const monthStart = () => `${today().slice(0, 8)}01`;
const thisMonth = () => today().slice(0, 7);

function Table({ label, rows, cols, empty = 'Nothing to show.' }) {
  if (!rows?.length) return <Empty>{empty}</Empty>;
  return (
    <table className="tbl compact" aria-label={label}>
      <thead><tr>{cols.map(([, h, cls]) => <th key={h} className={cls}>{h}</th>)}</tr></thead>
      <tbody>{rows.map((r, i) => <tr key={r.employee ?? r.number ?? i}>{cols.map(([k, h, cls, render]) => <td key={h} className={cls}>{render ? render(r) : String(r[k] ?? '')}</td>)}</tr>)}</tbody>
    </table>
  );
}

/** Utilisation and bench (HCM-052, 095): approved hours against available hours (working days minus leave and holidays) of the people the caller may see. */
export function Utilisation() {
  const [from, setFrom] = useState(monthStart());
  const [to, setTo] = useState(today());
  const [cc, setCc] = useState('');
  const q = useQuery(() => hcmA1.utilisation(from, to, cc), [from, to, cc]);
  return (
    <>
      <PageHeader title="Utilisation and bench" subtitle="Billable hours as a share of available hours. Only approved timesheets count as worked; submitted ones are shown apart." />
      <Card><div className="form-grid" role="group" aria-label="Filter">
        <label>From<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} aria-label="From" /></label>
        <label>To<input type="date" value={to} onChange={(e) => setTo(e.target.value)} aria-label="To" /></label>
        <label>Cost centre (blank = all)<input value={cc} onChange={(e) => setCc(e.target.value)} aria-label="Cost centre" /></label>
      </div></Card>
      <Async q={q}>{(r) => (
        <Card title={`Overall ${r.utilisationPct}% (${r.benchCount} on the bench, below ${r.benchBelowPct}%)`}>
          <Table label="Utilisation" rows={r.rows} empty="No active employees in this period."
            cols={[['employee', 'Employee', 'mono'], ['name', 'Name'], ['costCentre', 'Cost centre', 'mono'], ['availableMilli', 'Available h', 'r', (x) => hoursText(x.availableMilli)], ['approvedMilli', 'Approved h', 'r', (x) => hoursText(x.approvedMilli)],
              ['billableMilli', 'Billable h', 'r', (x) => hoursText(x.billableMilli)], ['nonBillableMilli', 'Non-billable h', 'r', (x) => hoursText(x.nonBillableMilli)], ['submittedMilli', 'Submitted h', 'r', (x) => hoursText(x.submittedMilli)],
              ['utilisationPct', 'Utilisation %', 'r', (x) => <>{x.utilisationPct} {x.bench && <Badge tone={utilisationTone(x)}>BENCH</Badge>}</>]]} />
        </Card>
      )}</Async>
    </>
  );
}

/** Monthly time evaluation of one person (HCM-052). */
export function TimeEvaluation() {
  const [employee, setEmployee] = useState('');
  const [month, setMonth] = useState(thisMonth());
  const q = useQuery(() => (employee ? hcmA1.timeEvaluation(employee, month) : Promise.resolve(null)), [employee, month]);
  return (
    <>
      <PageHeader title="Time evaluation" subtitle="Every day of the month classified (worked, leave, holiday, weekend) with booked, billable and extra hours." />
      <Card><div className="form-grid" role="group" aria-label="Filter">
        <label>Employee number<input value={employee} onChange={(e) => setEmployee(e.target.value)} aria-label="Employee" placeholder="EE-0000001" /></label>
        <label>Month<input type="month" value={month} onChange={(e) => setMonth(e.target.value)} aria-label="Month" /></label>
      </div></Card>
      {!employee && <Card><Empty>Enter an employee number.</Empty></Card>}
      {employee && <Async q={q}>{(r) => r && (
        <Card title={`${r.employee} ${r.month}`}>
          <dl className="kv" aria-label="Totals">
            <div><dt>Working days</dt><dd>{r.workingDays}</dd></div><div><dt>Leave days</dt><dd>{r.leaveDays}</dd></div><div><dt>Expected h</dt><dd>{hoursText(r.expectedMilli)}</dd></div>
            <div><dt>Approved h</dt><dd>{hoursText(r.approvedMilli)}</dd></div><div><dt>Billable h</dt><dd>{hoursText(r.billableMilli)}</dd></div><div><dt>Above standard day h</dt><dd>{hoursText(r.aboveStandardMilli)}</dd></div>
          </dl>
          <Table label="Days" rows={r.days} cols={[['date', 'Date', 'mono'], ['dayType', 'Day'], ['approvedMilli', 'Approved h', 'r', (x) => hoursText(x.approvedMilli)], ['billableMilli', 'Billable h', 'r', (x) => hoursText(x.billableMilli)], ['submittedMilli', 'Submitted h', 'r', (x) => hoursText(x.submittedMilli)]]} />
        </Card>
      )}</Async>}
    </>
  );
}

/** Who has not submitted a timesheet for a week, with an optional reminder (HCM-051). */
export function MissingTimesheets() {
  const { can } = useAuth();
  const [week, setWeek] = useState(mondayOf(today()));
  const [run, st] = useAction();
  const q = useQuery(() => hcmA1.missing(week), [week, st.done]);
  return (
    <>
      <PageHeader title="Missing timesheets" subtitle="Active people without a submitted timesheet for the week (on leave all week and not yet joined are left out)." />
      <Card><div className="form-grid" role="group" aria-label="Filter">
        <label>Week starting (Monday)<input type="date" value={week} onChange={(e) => setWeek(e.target.value)} aria-label="Week starting" /></label>
        {can('hcm.timesheetcompliance.remind') && <div><button className="btn" disabled={st.busy} onClick={() => run(() => hcmA1.remind(week), 'Reminders published.')}>Send reminders</button></div>}
      </div><Feedback state={st} /></Card>
      <Async q={q}>{(rows) => <Card title={`${rows.length} missing`}><Table label="Missing timesheets" rows={rows} empty="Everyone has submitted." cols={[['employee', 'Employee', 'mono'], ['name', 'Name'], ['costCentre', 'Cost centre', 'mono'], ['manager', 'Manager', 'mono'], ['state', 'State']]} /></Card>}</Async>
    </>
  );
}

/** Probation and confirmation due (HCM-123). */
export function ProbationDue() {
  const q = useQuery(() => hcmA1.probation(), []);
  return (
    <>
      <PageHeader title="Probation due" subtitle="People whose probation ends within the warning period (hcm.probation.warn_days) or has passed without confirmation. Confirm or extend from the employee record." />
      <Async q={q}>{(rows) => <Card title={`${rows.length} due`}><Table label="Probation due" rows={rows} empty="No probation is due."
        cols={[['employee', 'Employee', 'mono', (x) => <Link to={`/hcm/employee/${encodeURIComponent(x.employee)}`}>{x.employee}</Link>], ['name', 'Name'], ['manager', 'Manager', 'mono'], ['probationEnd', 'Probation ends'], ['daysLeft', 'Status', '', (x) => <Badge tone={x.overdue ? 'red' : 'orange'}>{probationText(x)}</Badge>]]} /></Card>}</Async>
    </>
  );
}

/** Ad hoc employee report with CSV download (HCM-097). Pay, gender, identity and address are not offered as columns. */
export function EmployeeReport() {
  const first = useQuery(() => hcmA1.employees('number,name', '', '', ''), []);
  const [chosen, setChosen] = useState(new Set(['number', 'name', 'costCentre', 'grade']));
  const [status, setStatus] = useState('ACTIVE');
  const [cc, setCc] = useState('');
  const [type, setType] = useState('');
  const [run, st] = useAction();
  const all = first.data?.available ?? [];
  const columns = columnParam(all, chosen);
  const q = useQuery(() => (columns ? hcmA1.employees(columns, status, cc, type) : Promise.resolve(null)), [columns, status, cc, type, first.data]);
  const toggle = (c) => setChosen((s) => { const n = new Set(s); if (n.has(c)) n.delete(c); else n.add(c); return n; });
  return (
    <>
      <PageHeader title="Employee report" subtitle="Choose columns and filters; you see only the people you may see. The CSV neutralises spreadsheet formulas." />
      <Card title="Columns">
        <fieldset className="chips" aria-label="Columns"><legend className="sr-only">Columns</legend>
          {all.map((c) => <label key={c} className="chip"><input type="checkbox" checked={chosen.has(c)} onChange={() => toggle(c)} aria-label={c} /> {c}</label>)}
        </fieldset>
        <div className="form-grid" role="group" aria-label="Filter">
          <label>Status<select value={status} onChange={(e) => setStatus(e.target.value)} aria-label="Status"><option value="">All</option><option value="ACTIVE">ACTIVE</option><option value="TERMINATED">TERMINATED</option></select></label>
          <label>Cost centre<input value={cc} onChange={(e) => setCc(e.target.value)} aria-label="Cost centre" /></label>
          <label>Employment type<input value={type} onChange={(e) => setType(e.target.value)} aria-label="Employment type" /></label>
          <div><button className="btn" disabled={!columns || st.busy} onClick={() => run(async () => { const r = await hcmA1.employeesCsv(columns, status, cc, type); downloadCsv(r.filename, r.csv); }, 'CSV downloaded.')}>Download CSV</button></div>
        </div>
        <Feedback state={st} />
      </Card>
      <Async q={q}>{(r) => r && (
        <Card title={`${r.rows.length} row(s)${r.truncated ? ' (truncated at hcm.reports.max_rows)' : ''}`}>
          {r.rows.length === 0 ? <Empty>No employees match.</Empty> : (
            <table className="tbl compact" aria-label="Employee report"><thead><tr>{r.columns.map((c) => <th key={c}>{c}</th>)}</tr></thead>
              <tbody>{r.rows.map((row, i) => <tr key={i}>{row.map((v, j) => <td key={j}>{v == null ? '' : String(v)}</td>)}</tr>)}</tbody></table>
          )}
        </Card>
      )}</Async>
    </>
  );
}

/** Skills search across the register (HCM-084). */
export function SkillSearch() {
  const [skill, setSkill] = useState('');
  const [level, setLevel] = useState(1);
  const [valid, setValid] = useState(false);
  const q = useQuery(() => hcmA1.skills(skill, level, valid), [skill, level, valid]);
  return (
    <>
      <PageHeader title="Skills search" subtitle="Who has a skill at least at a level, optionally only with a certification that is still valid. Maintain the register under Employee skills." />
      <Card><div className="form-grid" role="group" aria-label="Filter">
        <label>Skill code (blank = any)<input value={skill} onChange={(e) => setSkill(e.target.value)} aria-label="Skill" /></label>
        <label>Minimum level<select value={level} onChange={(e) => setLevel(Number(e.target.value))} aria-label="Minimum level">{[1, 2, 3, 4, 5].map((n) => <option key={n} value={n}>{n}</option>)}</select></label>
        <label><input type="checkbox" checked={valid} onChange={(e) => setValid(e.target.checked)} aria-label="Valid certification only" /> Valid certification only</label>
      </div></Card>
      <Async q={q}>{(rows) => <Card title={`${rows.length} match(es)`}><Table label="Skill matches" rows={rows} empty="Nobody matches."
        cols={[['employee', 'Employee', 'mono'], ['name', 'Name'], ['skill', 'Skill', 'mono'], ['level', 'Level', 'r'], ['certification', 'Certification'], ['certExpiry', 'Valid until'], ['verified', 'Verified', '', (x) => (x.verified ? 'yes' : 'no')]]} /></Card>}</Async>
    </>
  );
}
