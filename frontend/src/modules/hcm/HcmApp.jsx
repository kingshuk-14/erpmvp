import { useState } from 'react';
import { Link, Navigate, Route, Routes, useParams } from 'react-router-dom';
import { Async, Badge, Card, Empty, PageHeader, StatTile, TileGrid } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { RequireAuth, useAuth } from '../../platform/Auth.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { BASES, docs, hcm } from '../../docs/docApi.js';
import { Feedback, useAction } from '../../admin/common.jsx';
import { showValue, statusTone } from '../../docs/fields.js';
import { BarChart, CareerPath, ContactEditor, InterviewInvitation, LeaveCalendar } from './HcmClosePages.jsx';
import { hcmClose } from './hcmCloseApi.js';
import { EmployeeReport, MissingTimesheets, ProbationDue, SkillSearch, TimeEvaluation, Utilisation } from './HcmA1Pages.jsx';
import { a1Page } from '../a1/A1Reports.jsx';
import { CalendarFiles, CampaignReport, CompOffExpiry, DataGaps, LetterDownload, PreboardingAdmin, RetentionReport } from './HcmW3Pages.jsx';
import { AccessLog, CandidateDuplicates, CompaRatio, OfferLink, RateLookup, SubjectActions } from './HcmW2Pages.jsx';

const NAV = [
  ['/hcm/me', 'My space', 'hcm.self.read'],
  ['/hcm/leavecalendar', 'Team leave calendar', 'hcm.self.read'],
  ['/hcm/calendarfiles', 'Calendar files (.ics)', 'hcm.self.read'],
  ['/hcm/orgchart', 'Organisation chart', 'hcm.orgchart.read'],
  ['/hcm/employee', 'Employees', 'hcm.employee.read'],
  ['/hcm/position', 'Positions', 'hcm.position.read'],
  ['/hcm/jobhistory', 'Job history', 'hcm.jobhistory.read'],
  ['/hcm/empdoc', 'Employee documents', 'hcm.empdoc.read'],
  ['/hcm/globalassign', 'Global assignments', 'hcm.globalassign.read'],
  ['/hcm/leaverequest', 'Leave requests', 'hcm.leaverequest.read'],
  ['/hcm/timesheet', 'Timesheets', 'hcm.timesheet.read'],
  ['/hcm/punch', 'Time-clock punches', 'hcm.punch.read'],
  ['/hcm/leave_adjustment', 'Leave balance adjustments', 'hcm.leave_adjustment.read'],
  ['/hcm/resignation', 'Resignations', 'hcm.resignation.read'],
  ['/hcm/empskill', 'Employee skills', 'hcm.empskill.read'],
  ['/hcm/skillsearch', 'Skills search', 'hcm.skills.search'],
  ['/hcm/utilisation', 'Utilisation and bench', 'hcm.utilisation.read'],
  ['/hcm/timeevaluation', 'Time evaluation', 'hcm.utilisation.read'],
  ['/hcm/missingtimesheets', 'Missing timesheets', 'hcm.timesheetcompliance.read'],
  ['/hcm/probation', 'Probation due', 'hcm.probation.read'],
  ['/hcm/employeereport', 'Employee report', 'hcm.report.run'],
  ['/hcm/requisition', 'Requisitions', 'hcm.requisition.read'],
  ['/hcm/candidate', 'Candidates', 'hcm.candidate.read'],
  ['/hcm/nurture', 'Nurturing messages', 'hcm.nurture.read'],
  ['/hcm/nurturecamp', 'Nurturing campaigns', 'hcm.nurturecamp.read'],
  ['/hcm/campaignreport', 'Campaign report', 'hcm.nurturecampreport.read'],
  ['/hcm/hrletter', 'HR letters', 'hcm.hrletter.read'],
  ['/hcm/letterpdf', 'HR letter PDF', 'hcm.letter.generate'],
  ['/hcm/compoffexpiry', 'Comp-off expiry', 'hcm.compoff.expire'],
  ['/hcm/preboardinglink', 'Pre-boarding link', 'hcm.preboardlink.manage'],
  ['/hcm/dataquality', 'Employee data quality', 'hcm.countrydata.report'],
  ['/hcm/retentionreport', 'HR retention report', 'hcm.retentionreport.read'],
  ['/hcm/application', 'Applications', 'hcm.application.read'],
  ['/hcm/careersite', 'Career sites', 'hcm.careersite.read'],
  ['/hcm/interview', 'Interviews', 'hcm.interview.read'],
  ['/hcm/scorecard', 'Scorecards', 'hcm.scorecard.read'],
  ['/hcm/offer', 'Offers', 'hcm.offer.read'],
  ['/hcm/onboarding', 'Onboarding', 'hcm.onboarding.read'],
  ['/hcm/task', 'HR tasks', 'hcm.task.read'],
  ['/hcm/goal', 'Goals', 'hcm.goal.read'],
  ['/hcm/goaltree', 'Goal alignment', 'hcm.goal.read'],
  ['/hcm/checkin', 'Goal check-ins', 'hcm.checkin.read'],
  ['/hcm/feedback', 'Feedback', 'hcm.feedback.read'],
  ['/hcm/rcycle', 'Review cycles', 'hcm.rcycle.read'],
  ['/hcm/review', 'Reviews', 'hcm.review.read'],
  ['/hcm/ninebox', 'Calibration 9-box', 'hcm.ninebox.read'],
  ['/hcm/cassess', 'Competencies', 'hcm.cassess.read'],
  ['/hcm/idp', 'Development plans', 'hcm.idp.read'],
  ['/hcm/careerpath', 'Career path', 'hcm.idp.read'],
  ['/hcm/succession', 'Succession plans', 'hcm.succession.read'],
  ['/hcm/successionview', 'Succession coverage', 'hcm.succession.read'],
  ['/hcm/session', 'Course sessions', 'hcm.session.read'],
  ['/hcm/enrolment', 'Enrolments', 'hcm.enrolment.read'],
  ['/hcm/compliance', 'Compliance training', 'hcm.learning.read'],
  ['/hcm/salary', 'Salary records', 'hcm.salary.read'],
  ['/hcm/ccycle', 'Compensation cycles', 'hcm.ccycle.read'],
  ['/hcm/cplan', 'Compensation plans', 'hcm.cplan.read'],
  ['/hcm/equity', 'Equity awards', 'hcm.equity.read'],
  ['/hcm/eqevent', 'Equity events', 'hcm.eqevent.read'],
  ['/hcm/survey', 'Pulse surveys', 'hcm.survey.read'],
  ['/hcm/roster', 'Shift rosters', 'hcm.roster.read'],
  ['/hcm/analytics', 'Workforce analytics', 'hcm.analytics.read'],
  ['/hcm/planning', 'Workforce planning', 'hcm.planning.read'],
  ['/hcm/contracts', 'Contract workers', 'hcm.workforce.read'],
  ['/hcm/demand', 'Workforce demand', 'hcm.demand.read'],
  ['/hcm/outbound', 'Outbound requests', 'hcm.outbound.read'],
  ['/hcm/payrun', 'Payroll runs (structure only)', 'hcm.payrun.read'],
  // gap wave B1/B2: organisation, time, service, talent and personal-data records; each page shows only what its switch allows
  ['/hcm/orgunit', 'Organisation units', 'hcm.orgunit.read'],
  ['/hcm/orgasof', 'Organisation as of a date', 'hcm.orghistory.read'],
  ['/hcm/headcountasof', 'Headcount as of a date', 'hcm.analytics.read'],
  ['/hcm/lifecycle', 'Employee lifecycle', 'hcm.lifecycle.read'],
  ['/hcm/forecast', 'Workforce projection', 'hcm.workforceforecast.read'],
  ['/hcm/empchange', 'Scheduled employee changes', 'hcm.empchange.read'],
  ['/hcm/reportline', 'Matrix reporting lines', 'hcm.reportline.read'],
  ['/hcm/assignment', 'Concurrent assignments', 'hcm.assignment.read'],
  ['/hcm/empcontact', 'Contacts and addresses', 'hcm.empcontact.read'],
  ['/hcm/dependant', 'Dependants', 'hcm.dependant.read'],
  ['/hcm/attendance', 'Attendance', 'hcm.attendance.read'],
  ['/hcm/attreg', 'Attendance requests', 'hcm.attreg.read'],
  ['/hcm/attendancereport', 'Attendance report', 'hcm.attendancereport.read'],
  ['/hcm/compoff', 'Compensatory time', 'hcm.compoff.read'],
  ['/hcm/exitint', 'Exit interviews', 'hcm.exitint.read'],
  ['/hcm/attrition', 'Attrition and exit reasons', 'hcm.exitreport.read'],
  ['/hcm/empasset', 'Issued assets', 'hcm.empasset.read'],
  ['/hcm/policy', 'Policies', 'hcm.policy.read'],
  ['/hcm/policyack', 'Policy acknowledgements', 'hcm.policyack.read'],
  ['/hcm/policyreport', 'Policy acknowledgement report', 'hcm.policyreport.read'],
  ['/hcm/announcement', 'Announcements', 'hcm.announcement.read'],
  ['/hcm/celebrations', 'Anniversaries and birthdays', 'hcm.celebrations.read'],
  ['/hcm/directory', 'Employee directory', 'hcm.directory.read'],
  ['/hcm/hrcase', 'HR helpdesk', 'hcm.hrcase.read'],
  ['/hcm/helpdeskreport', 'HR helpdesk report', 'hcm.helpdeskreport.read'],
  ['/hcm/headcountbudget', 'Headcount budget', 'hcm.hcbudgetreport.read'],
  ['/hcm/trainreq', 'Training requests', 'hcm.trainreq.read'],
  ['/hcm/trainingreport', 'Training budget report', 'hcm.trainingreport.read'],
  ['/hcm/learnplan', 'Learning plans', 'hcm.learnplan.read'],
  ['/hcm/mentorship', 'Mentoring', 'hcm.mentorship.read'],
  ['/hcm/mentormatch', 'Mentor suggestions', 'hcm.mentoring.match'],
  ['/hcm/fb360', '360 feedback rounds', 'hcm.fb360.read'],
  ['/hcm/fb360resp', '360 feedback answers', 'hcm.fb360resp.read'],
  ['/hcm/pip', 'Improvement plans', 'hcm.pip.read'],
  ['/hcm/projfeedback', 'Project feedback', 'hcm.projfeedback.read'],
  ['/hcm/performanceinputs', 'Performance inputs', 'hcm.performanceinputs.read'],
  ['/hcm/referral', 'Referrals', 'hcm.referral.read'],
  ['/hcm/referralreport', 'Referral report', 'hcm.referralreport.read'],
  ['/hcm/empbank', 'Bank accounts', 'hcm.empbank.read'],
  ['/hcm/consent', 'Consent records', 'hcm.consent.read'],
  ['/hcm/dsar', 'Data subject requests', 'hcm.dsar.read'],
  ['/hcm/grievance', 'Grievances', 'hcm.grievance.read'],
  ['/hcm/bgv', 'Background checks', 'hcm.bgv.read'],
  ['/hcm/formsub', 'Form submissions', 'hcm.formsub.read'],
  ['/hcm/travelreq', 'Travel requests', 'hcm.travelreq.read'],
  ['/hcm/incentive', 'Incentive awards', 'hcm.incentive.read'],
  ['/hcm/benefitenrol', 'Benefit enrolment', 'hcm.benefitenrol.read'],
  // gap wave 2
  ['/hcm/comparatio', 'Compa-ratio', 'hcm.comparatio.read'],
  ['/hcm/rates', 'Per diem and mileage rates', 'hcm.ratelookup.read'],
  ['/hcm/candidateduplicates', 'Duplicate candidates', 'hcm.candidateduplicates.read'],
  ['/hcm/subjectactions', 'Subject export and erasure', 'hcm.dsar.export'],
  ['/hcm/accesslog', 'Access log', 'hcm.accesslog.read'],
  ['/hcm/offerlink', 'Offer acceptance link', 'hcm.offerlink.create'],
];
// HCM gap wave B1/B2 report pages (specs in hcmB1Specs.js, rendered by the generic report page)
const AttendanceReport = a1Page('hcm-attendance-report'), AttritionReport = a1Page('hcm-attrition'), HelpdeskReport = a1Page('hcm-helpdesk-report'), PolicyReport = a1Page('hcm-policy-report'), TrainingReport = a1Page('hcm-training-report'),
  PerformanceInputs = a1Page('hcm-performance-inputs'), MentorMatch = a1Page('hcm-mentor-match'), ReferralReport = a1Page('hcm-referral-report'), HeadcountBudget = a1Page('hcm-headcount-budget'), Directory = a1Page('hcm-directory'),
  Celebrations = a1Page('hcm-celebrations'), OrgAsOf = a1Page('hcm-org-as-of'), HeadcountAsOf = a1Page('hcm-headcount-as-of'), Lifecycle = a1Page('hcm-lifecycle'), Forecast = a1Page('hcm-forecast');
const R = '/hcm';
const today = () => new Date().toISOString().slice(0, 10);
const link = (kind, number) => `${R}/${kind.toLowerCase()}/${encodeURIComponent(number)}`;

function Table({ rows, cols, label, empty = 'Nothing to show.' }) {
  if (!rows?.length) return <Empty>{empty}</Empty>;
  return (
    <table className="tbl compact" aria-label={label}>
      <thead><tr>{cols.map(([, h, cls]) => <th key={h} className={cls}>{h}</th>)}</tr></thead>
      <tbody>{rows.map((r, i) => <tr key={r.number ?? r.employee ?? r.goal ?? r.position ?? r.competency ?? i}>{cols.map(([k, h, cls, render]) => <td key={h} className={cls}>{render ? render(r) : String(r[k] ?? '')}</td>)}</tr>)}</tbody>
    </table>
  );
}

function Filter({ label, value, onChange, aria }) {
  return <Card><div className="form-grid" role="group" aria-label="Filter"><label>{label}<input value={value} onChange={(e) => onChange(e.target.value)} aria-label={aria ?? label} /></label></div></Card>;
}

function OrgChart() {
  const [company, setCompany] = useState('1000');
  const q = useQuery(() => hcm.orgChart(company), [company]);
  return (
    <>
      <PageHeader title="Organisation chart" subtitle="Active employees by reporting line (managers first) and headcount per cost centre." />
      <Filter label="Company code" value={company} onChange={setCompany} />
      <Async q={q}>{(r) => r.rows.length === 0 ? <Card><Empty>No active employees in this company code.</Empty></Card> : (
        <>
          <Card title={`Reporting line (${r.total} active)`}>
            <table className="tbl compact" aria-label="Reporting line"><thead><tr><th>Employee</th><th>Name</th><th>Position</th><th>Cost centre</th><th className="r">Direct reports</th></tr></thead>
              <tbody>{r.rows.map((x) => <tr key={x.employee}><td className="mono">{x.employee}</td><td style={{ paddingLeft: `${8 + x.depth * 18}px` }}>{x.name}</td><td>{x.position}</td><td className="mono">{x.costCentre}</td><td className="r">{x.reports}</td></tr>)}</tbody></table>
          </Card>
          <Card title="Headcount per cost centre">
            <table className="tbl compact" aria-label="Headcount"><thead><tr><th>Cost centre</th><th className="r">Headcount</th></tr></thead><tbody>{r.headcount.map((x) => <tr key={x.costCentre}><td className="mono">{x.costCentre}</td><td className="r">{x.headcount}</td></tr>)}</tbody></table>
          </Card>
        </>
      )}</Async>
    </>
  );
}

/** Employee and manager self-service: my profile and balance, my team, and one inbox of what is waiting for me. */
function MySpace() {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [bump, setBump] = useState(0);
  const [saved, setSaved] = useState('');
  const profile = useQuery(() => hcm.profile(), [st.done, bump]);
  const inbox = useQuery(() => (can('hcm.inbox.read') ? hcm.inbox() : Promise.resolve([])), [st.done]);
  const team = useQuery(() => hcm.team(), [st.done]);
  const api = docs(BASES.hcm);
  const decide = (i, action) => run(() => api.act(i.kind, i.number, action, action === 'reject' ? { reason: 'Declined from the inbox' } : {}), `${i.number}: ${action}.`);
  return (
    <>
      <PageHeader title="My space" subtitle="Your profile, leave balance and everything waiting for you." />
      <Feedback state={st} />
      {saved && <div className="alert ok" role="status">{saved}</div>}
      {profile.error && !profile.data && <Card><Empty>{profile.error.errors?.[0] ?? String(profile.error)}</Empty></Card>}
      {profile.data && (
        <Card title="My profile">
          <dl className="kv" aria-label="My profile">
            <div><dt>Employee</dt><dd className="mono">{profile.data.employee}</dd></div><div><dt>Name</dt><dd>{profile.data.name}</dd></div>
            <div><dt>Position</dt><dd>{profile.data.position}</dd></div><div><dt>Cost centre</dt><dd>{profile.data.costCentre}</dd></div>
            <div><dt>Manager</dt><dd>{profile.data.managerName ?? 'none'}</dd></div><div><dt>Direct reports</dt><dd>{profile.data.directReports}</dd></div>
            <div><dt>Open tasks</dt><dd>{profile.data.openTasks}</dd></div>
          </dl>
          <Table label="My leave balance" rows={profile.data.leaveBalance} cols={[['name', 'Leave type', '', (x) => <>{x.name}{x.demo && <> <Badge tone="orange">DEMO</Badge></>}</>], ['entitled', 'Per year', 'r'], ['accrued', 'Accrued', 'r'], ['carriedIn', 'Carried over', 'r'], ['taken', 'Taken', 'r'], ['pending', 'Waiting', 'r'], ['available', 'Available', 'r']]} />
          <ContactEditor profile={profile.data} onSaved={() => { setSaved('Contact data saved.'); setBump((b) => b + 1); }} />
          <div className="actions"><Link className="btn" to={`${R}/leaverequest/new`}>Request leave</Link><Link className="btn" to={`${R}/timesheet/new`}>New timesheet</Link><Link className="btn" to={`${R}/feedback/new`}>Give feedback</Link><Link className="btn" to={`${R}/goal/new`}>New goal</Link></div>
        </Card>
      )}
      <Card title={`Inbox${inbox.data ? ` (${inbox.data.length})` : ''}`}>
        <Async q={inbox}>{(rows) => rows.length === 0 ? <Empty>Nothing is waiting for you.</Empty> : (
          <table className="tbl compact" aria-label="Inbox"><thead><tr><th>What</th><th>Item</th><th>About</th><th>Due</th><th /></tr></thead>
            <tbody>{rows.map((i) => (
              <tr key={`${i.kind}-${i.number}`}><td>{i.type}</td><td><Link className="mono" to={link(i.kind, i.number)}>{i.number}</Link> {i.summary}</td><td className="mono">{i.employee ?? ''}</td><td>{i.due ?? ''}</td>
                <td className="r">{['LEAVEREQUEST', 'TIMESHEET'].includes(i.kind) && <><button className="btn" onClick={() => decide(i, 'approve')} disabled={st.busy}>Approve</button> <button className="btn ghost" onClick={() => decide(i, 'reject')} disabled={st.busy}>Reject</button></>}</td></tr>
            ))}</tbody></table>
        )}</Async>
      </Card>
      {team.data?.length > 0 && <Card title="My team"><Table label="My team" rows={team.data} cols={[['employee', 'Employee'], ['name', 'Name'], ['position', 'Position'], ['onLeaveToday', 'On leave today', '', (r) => (r.onLeaveToday ? 'Yes' : '')]]} /></Card>}
    </>
  );
}

function BalanceExtras({ doc }) {
  const { can } = useAuth();
  const q = useQuery(() => hcm.leaveBalance(doc.number), [doc.number]);
  const gaps = useQuery(() => (can('hcm.cassess.read') && doc.data?.positionCode ? hcm.gaps(doc.number) : Promise.resolve([])), [doc.number]);
  if (!can('hcm.leavebalance.read')) return null;
  return (
    <>
      <Card title="Leave balance this year">
        <Async q={q}>{(r) => (
          <table className="tbl compact" aria-label="Leave balance"><thead><tr><th>Leave type</th><th className="r">Per year</th><th className="r">Accrued</th><th className="r">Carried over</th><th className="r">Taken</th><th className="r">Waiting for approval</th><th className="r">Available</th></tr></thead>
            <tbody>{r.rows.map((x) => <tr key={x.leaveType}><td>{x.name} <span className="mono">({x.leaveType})</span>{x.demo && <> <Badge tone="orange" title="Demo record: excluded from statutory reports">DEMO</Badge></>}</td><td className="r">{x.entitled}</td><td className="r">{x.accrued}</td><td className="r">{x.carriedIn}</td><td className="r">{x.taken}</td><td className="r">{x.pending}</td><td className="r">{x.available}</td></tr>)}</tbody></table>
        )}</Async>
      </Card>
      {gaps.data?.length > 0 && <Card title="Competency gaps against the position"><Table label="Competency gaps" rows={gaps.data} cols={[['competency', 'Competency'], ['required', 'Required', 'r'], ['current', 'Current', 'r'], ['gap', 'Gap', 'r']]} /></Card>}
    </>
  );
}

function ApplicationExtras({ doc }) {
  const q = useQuery(() => hcm.applicationSummary(doc.number), [doc.number, doc.status]);
  return (
    <Card title="Hiring team view">
      <Async q={q}>{(r) => (
        <>
          <p className="muted">{r.interviews} interview(s); average rating {r.averageRating ?? 'not shown'}{r.othersHiddenUntilYouSubmit ? '. Other scorecards stay hidden until you have submitted your own.' : '.'}</p>
          <Table label="Scorecards" rows={r.scorecards} cols={[['scorecard', 'Scorecard'], ['interview', 'Interview'], ['interviewer', 'Interviewer', '', (x) => (x.hidden ? 'hidden' : x.interviewer)], ['status', 'Status'], ['recommendation', 'Recommendation'], ['average', 'Average', 'r']]} empty="No scorecards yet." />
        </>
      )}</Async>
    </Card>
  );
}

async function downloadPdf(number) {
  const r = await hcm.offerLetterPdf(number);
  const bytes = Uint8Array.from(atob(r.base64), (c) => c.charCodeAt(0));
  const url = URL.createObjectURL(new Blob([bytes], { type: 'application/pdf' }));
  const a = document.createElement('a');
  a.href = url; a.download = r.filename; a.click();
  URL.revokeObjectURL(url);
}

function PunchExtras({ doc }) {
  const [week, setWeek] = useState('');
  const [run, st] = useAction();
  return (
    <Card title="Timesheet">
      <p className="muted small">Closed punches of a week become lines of the employee's draft timesheet (split at midnight); the timesheet then follows the normal submit and approve rules.{doc.data.transferredTo ? ` This punch is in timesheet ${doc.data.transferredTo}.` : ''}</p>
      <div className="form-grid" role="group" aria-label="Punches to timesheet">
        <label>Week starting (Monday)<input type="date" value={week} onChange={(e) => setWeek(e.target.value)} aria-label="Week starting" /></label>
        <div><button className="btn" disabled={!week || st.busy} onClick={() => run(() => hcm.punchesToTimesheet(doc.data.employee, week), 'Timesheet updated.')}>Put punches into timesheet</button></div>
      </div>
      <Feedback state={st} />
    </Card>
  );
}

function OfferExtras({ doc }) {
  const [show, setShow] = useState(false);
  const q = useQuery(() => (show ? hcm.offerLetter(doc.number) : Promise.resolve(null)), [show, doc.number, doc.status]);
  return (
    <Card title="Offer letter" right={<><button className="btn" onClick={() => setShow(!show)}>{show ? 'Hide' : 'Show'} letter text</button> <button className="btn" onClick={() => downloadPdf(doc.number)} aria-label="Download offer letter as PDF">Download PDF</button></>}>
      {q.data && <><p aria-label="Offer letter text">{q.data.letter}</p><p className="muted small">{q.data.note}</p></>}
      {doc.data?.acceptance && <AcceptanceEvidence doc={doc} />}
    </Card>
  );
}

/** HCM-008 (A-602): the click-to-sign acceptance evidence, with the digest re-checked against the stored letter. Labelled as not a qualified e-signature. */
function AcceptanceEvidence({ doc }) {
  const q = useQuery(() => hcm.offerAcceptance(doc.number), [doc.number, doc.status]);
  const a = q.data;
  return (
    <div aria-label="Acceptance evidence">
      <h4>Click-to-sign acceptance (evidence)</h4>
      {a && <dl className="kv"><div><dt>Signed as</dt><dd>{a.signedName}</dd></div><div><dt>Recorded by</dt><dd>{a.recordedBy}</dd></div><div><dt>Recorded at</dt><dd>{a.recordedAt}</dd></div>
        <div><dt>Letter digest (SHA-256)</dt><dd className="mono">{a.recordedDigest}</dd></div><div><dt>Digest still matches the letter</dt><dd>{a.digestMatches ? 'Yes' : 'NO - the stored letter changed'}</dd></div></dl>}
      <p className="muted small">{a?.label ?? 'Not a qualified electronic signature; Legal confirms enforceability (A-602).'}</p>
    </div>
  );
}

/** HCM-002: what the global assignment record does not hold. Amounts, tax equalisation and shadow payroll are Phase 3 (A-20, A-23). */
function Phase3Notice() {
  return <div className="alert amber" role="note" aria-label="Phase 3 scope">Record-keeping only. Amounts, tax equalisation, allowances and shadow payroll are <strong>Phase 3</strong> and need country rules signed off first (A-20, A-23); they are not part of this record.</div>;
}

function PlanExtras({ doc }) {
  const { can } = useAuth();
  const q = useQuery(() => (can('hcm.compbudget.read') && doc.data?.planner ? hcm.budget(doc.data.cycle, doc.data.planner) : Promise.resolve(null)), [doc.number, doc.status]);
  if (!q.data) return null;
  const m = (v) => showValue({ type: 'MONEY' }, v);
  return (
    <Card title="Team merit budget (minor units shown as money)">
      <dl className="kv" aria-label="Budget"><div><dt>Allowed</dt><dd>{m(q.data.allowedMerit)}</dd></div><div><dt>Used by submitted and approved plans</dt><dd>{m(q.data.usedMerit)}</dd></div><div><dt>Drafts</dt><dd>{m(q.data.draftMerit)}</dd></div><div><dt>Remaining</dt><dd>{m(q.data.remainingMerit)}</dd></div></dl>
    </Card>
  );
}

function SurveyExtras({ doc }) {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [ans, setAns] = useState({});
  const results = useQuery(() => (can('hcm.survey.results') ? hcm.surveyResults(doc.number) : Promise.resolve(null)), [doc.number, doc.status, st.done]);
  const qs = doc.data?.lines ?? [];
  const submit = (e) => {
    e.preventDefault();
    const answers = qs.map((q) => ({ question: q.lineNo, ...(q.qtype === 'RATING' ? { rating: Number(ans[q.lineNo] || 0) || undefined } : { text: ans[q.lineNo] || undefined }) })).filter((a) => a.rating || a.text);
    return run(() => hcm.respond(doc.number, answers), 'Thank you: your answers were received.');
  };
  return (
    <>
      {doc.status === 'OPEN' && can('hcm.survey.respond') && (
        <Card title="Answer this survey">
          <Feedback state={st} />
          <form onSubmit={submit} className="form-grid" aria-label="Survey answers">
            {qs.map((q) => (
              <label key={q.lineNo} className={q.qtype === 'TEXT' ? 'wide' : ''}>{q.question}
                {q.qtype === 'RATING' ? <select value={ans[q.lineNo] ?? ''} onChange={(e) => setAns({ ...ans, [q.lineNo]: e.target.value })} aria-label={`Rating for ${q.question}`}><option value="">No answer</option>{[1, 2, 3, 4, 5].map((n) => <option key={n} value={n}>{n}</option>)}</select>
                  : <textarea value={ans[q.lineNo] ?? ''} onChange={(e) => setAns({ ...ans, [q.lineNo]: e.target.value })} aria-label={`Comment for ${q.question}`} />}
              </label>
            ))}
            <div className="self-end"><button className="btn primary" disabled={st.busy}>Submit answers</button></div>
          </form>
        </Card>
      )}
      {results.data && (
        <Card title="Results">
          {results.data.suppressed ? <div className="alert ok" role="status">{results.data.message} ({results.data.responses} response(s).)</div> : (
            <>
              <p className="muted">{results.data.responses} responses, participation {results.data.participationPct}%.</p>
              <Table label="Survey results" rows={results.data.questions} cols={[['text', 'Question'], ['answers', 'Answers', 'r'], ['average', 'Average', 'r'], ['favourablePct', 'Favourable %', 'r'], ['positive', 'Positive', 'r'], ['negative', 'Negative', 'r'], ['neutral', 'Neutral', 'r']]} />
              <p className="muted small">Text comments are counted with a keyword list, not a language model.</p>
            </>
          )}
        </Card>
      )}
    </>
  );
}

function GoalTree() {
  const [cycle, setCycle] = useState(String(new Date().getFullYear()));
  const q = useQuery(() => hcm.goalTree(cycle), [cycle]);
  return (
    <>
      <PageHeader title="Goal alignment" subtitle="Active goals from company to individual; a parent shows the weighted progress of the goals aligned to it." />
      <Filter label="Cycle" value={cycle} onChange={setCycle} />
      <Card><Async q={q}>{(rows) => rows.length === 0 ? <Empty>No active goals in this cycle.</Empty> : (
        <table className="tbl compact" aria-label="Goal tree"><thead><tr><th>Goal</th><th>Level</th><th>Owner</th><th className="r">Progress %</th><th className="r">Aligned progress %</th></tr></thead>
          <tbody>{rows.map((g) => <tr key={g.goal}><td style={{ paddingLeft: `${8 + g.depth * 18}px` }}><Link className="mono" to={link('GOAL', g.goal)}>{g.goal}</Link> {g.title}</td><td>{g.level}</td><td className="mono">{g.owner ?? ''}</td><td className="r">{g.progress}</td><td className="r">{g.alignedProgress ?? ''}</td></tr>)}</tbody></table>
      )}</Async></Card>
    </>
  );
}

function NineBox() {
  const [cycle, setCycle] = useState('');
  const q = useQuery(() => (cycle ? hcm.nineBox(cycle) : Promise.resolve(null)), [cycle]);
  const cell = (perf, pot) => q.data?.cells.find((c) => c.performance === perf && c.potential === pot);
  return (
    <>
      <PageHeader title="Calibration 9-box" subtitle="Performance (rating as a share of the scale) by potential, for one review cycle." />
      <Filter label="Review cycle number" value={cycle} onChange={setCycle} aria="Review cycle" />
      {q.data && (
        <Card title={`${q.data.placed} reviews placed (low at or below ${q.data.lowMaxPct}%, high at or above ${q.data.highMinPct}% of the scale)`}>
          <table className="tbl compact" aria-label="9-box"><thead><tr><th>Performance \ Potential</th><th>LOW</th><th>MEDIUM</th><th>HIGH</th></tr></thead>
            <tbody>{['HIGH', 'MEDIUM', 'LOW'].map((perf) => <tr key={perf}><th>{perf}</th>{['LOW', 'MEDIUM', 'HIGH'].map((pot) => { const c = cell(perf, pot); return <td key={pot} data-cell={`${perf}/${pot}`}><strong>{c?.count ?? 0}</strong> {c?.employees.map((e) => <Link key={e.review} className="mono small" to={link('REVIEW', e.review)}>{e.employee} </Link>)}</td>; })}</tr>)}</tbody></table>
        </Card>
      )}
    </>
  );
}

function SuccessionView() {
  const [company, setCompany] = useState('1000');
  const q = useQuery(() => hcm.succession(company), [company]);
  return (
    <>
      <PageHeader title="Succession coverage" subtitle="Positions with their incumbents and successors; critical positions without a ready-now successor are at risk." />
      <Filter label="Company code" value={company} onChange={setCompany} />
      <Card><Async q={q}>{(r) => (
        <>
          <p className="muted">{r.criticalAtRisk} critical position(s) at risk.</p>
          <Table label="Succession coverage" rows={r.rows} cols={[['position', 'Position', '', (x) => <span style={{ paddingLeft: `${x.depth * 18}px` }} className="mono">{x.position}</span>], ['title', 'Title'], ['critical', 'Critical', '', (x) => (x.critical ? 'Yes' : '')], ['incumbents', 'Incumbents', '', (x) => x.incumbents.map((i) => i.name).join(', ')],
            ['successors', 'Successors', '', (x) => x.successors.map((s) => `${s.name} (${s.readiness})`).join(', ')], ['coverage', 'Coverage', '', (x) => <Badge tone={x.coverage === 'COVERED' ? 'green' : x.coverage === 'AT_RISK' ? 'red' : 'orange'}>{x.coverage}</Badge>]]} empty="No positions." />
        </>
      )}</Async></Card>
    </>
  );
}

function Compliance() {
  const { can } = useAuth();
  const [course, setCourse] = useState('');
  const [run, st] = useAction();
  const [result, setResult] = useState(null);
  const [sweep, setSweep] = useState(null);
  const rep = useQuery(() => (course ? hcm.compliance(course) : Promise.resolve([])), [course, st.done]);
  const exp = useQuery(() => hcm.expiring(60), [st.done]);
  return (
    <>
      <PageHeader title="Compliance training" subtitle="Who must take which course, who is covered, who is about to expire."
        actions={can('hcm.learning.assign') && <button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => hcm.assignByRule(), 'Assignment run finished.'); if (r) setResult(r); }}>Assign by rule</button>} />
      <Feedback state={st} />
      {can('hcm.learning.assign') && <div className="actions"><button className="btn" disabled={st.busy} onClick={async () => { const r = await run(() => hcmClose.sweep(), 'Sweep finished.'); if (r) setSweep(r); }}>Assign by rule and raise expiry alerts</button></div>}
      {sweep && <div className="alert ok" role="status" aria-label="Sweep result">{sweep.alerts.raised} new task(s) for expiring certifications, {sweep.alerts.alreadyRaised} already raised; {sweep.assigned.created} new enrolment(s), {sweep.assigned.renewals} renewal(s). {sweep.alerts.delivered} alert(s) sent outside the system (none: no e-mail or push channel is connected).</div>}
      {result && <div className="alert ok" role="status">{result.created} new enrolment(s), {result.renewals} renewal(s). Instructor-led courses need a session and are listed as skipped.</div>}
      <Card title="Expiring or expired within 60 days"><Async q={exp}>{(rows) => <Table label="Expiring completions" rows={rows} cols={[['employee', 'Employee'], ['name', 'Name'], ['course', 'Course'], ['expiresOn', 'Expires'], ['expired', 'Expired', '', (x) => (x.expired ? 'Yes' : '')], ['completionRecord', 'Record']]} empty="Nothing expires soon." />}</Async></Card>
      <Filter label="Course code" value={course} onChange={setCourse} aria="Course" />
      {course && <Card title={`Status per employee for ${course}`}><Async q={rep}>{(rows) => <Table label="Compliance status" rows={rows} cols={[['employee', 'Employee'], ['name', 'Name'], ['status', 'Status', '', (x) => <Badge tone={x.status === 'COMPLIANT' ? 'green' : x.status === 'ASSIGNED' ? 'orange' : 'red'}>{x.status}</Badge>], ['lastCompleted', 'Last completed'], ['expiresOn', 'Expires']]} empty="No rule covers this course." />}</Async></Card>}
    </>
  );
}

function Analytics() {
  const [company, setCompany] = useState('1000');
  const q = useQuery(() => hcm.workforce(company), [company]);
  return (
    <>
      <PageHeader title="Workforce analytics" subtitle="Headcount, attrition, span of control and tenure. Diversity and pay figures appear only with the restricted permission; small groups are hidden." />
      <Filter label="Company code" value={company} onChange={setCompany} />
      <Async q={q}>{(r) => (
        <>
          <TileGrid kind="stat" role="group" aria-label="Key figures"><StatTile label="Headcount" value={r.headcount} /><StatTile label="Attrition % (12 months)" value={r.attritionPct} /><StatTile label="Leavers" value={r.leaversLast12Months} /><StatTile label="Hires" value={r.hiresLast12Months} /><StatTile label="Average span of control" value={r.averageSpanOfControl} /></TileGrid>
          <Card title="Charts">
            <BarChart title="Headcount by cost centre" rows={r.byCostCentre} labelKey="costCentre" valueKey="headcount" />
            <BarChart title="Headcount by employment type" rows={r.byEmploymentType} labelKey="employmentType" valueKey="headcount" />
            <BarChart title="Headcount by tenure band" rows={r.tenure} labelKey="band" valueKey="headcount" />
          </Card>
          <Card title="By employment type"><Table label="By employment type" rows={r.byEmploymentType} cols={[['employmentType', 'Type'], ['headcount', 'Headcount', 'r']]} /></Card>
          <Card title="By cost centre"><Table label="By cost centre" rows={r.byCostCentre} cols={[['costCentre', 'Cost centre'], ['headcount', 'Headcount', 'r']]} /></Card>
          <Card title="Tenure"><Table label="Tenure" rows={r.tenure} cols={[['band', 'Band'], ['headcount', 'Headcount', 'r']]} /></Card>
          {r.diversityByGender && (
            <Card title="Diversity and pay (restricted)">
              <Table label="Diversity by gender" rows={r.diversityByGender} cols={[['gender', 'Gender'], ['headcount', 'Headcount', 'r'], ['sharePct', 'Share %', 'r']]} />
              <Table label="Pay by grade and gender" rows={r.payByGradeAndGender} cols={[['payGrade', 'Pay grade'], ['groups', 'Average base by group', '', (x) => x.groups.map((g) => `${g.gender}: ${typeof g.employees === 'string' ? 'hidden' : `${g.employees} people, ${showValue({ type: 'MONEY' }, g.averageBase)}`}`).join(' | ')], ['unadjustedGapPct', 'Unadjusted gap %', 'r']]} />
              <p className="muted small">{r.note}</p>
            </Card>
          )}
        </>
      )}</Async>
    </>
  );
}

function Planning() {
  const [company, setCompany] = useState('1000');
  const q = useQuery(() => hcm.planning(company), [company]);
  return (
    <>
      <PageHeader title="Workforce planning" subtitle="Approved headcount against employees, recruiting and projected leavers; competency gaps." />
      <div className="alert amber" role="note" aria-label="Planning scope">Demand is entered by hand as <Link to="/hcm/demand">workforce demand entries</Link>; supply and the gap are computed from them for one planning cycle. There is no forecast and no automatic order-book feed (Phase 2, A-607).</div>
      <Filter label="Company code" value={company} onChange={setCompany} />
      <Async q={q}>{(r) => (
        <>
          <Card title={`Positions (attrition ${r.attritionPctUsed}% over ${r.horizonMonths} months)`}><Table label="Planning by position" rows={r.positions} cols={[['position', 'Position'], ['title', 'Title'], ['approvedHeadcount', 'Approved', 'r'], ['filled', 'Filled', 'r'], ['vacancy', 'Vacancy', 'r'], ['inRecruitment', 'In recruitment', 'r'], ['projectedLeavers', 'Projected leavers', 'r'], ['expectedGap', 'Expected gap', 'r']]} empty="No positions." /></Card>
          <Card title="Competency gaps"><Table label="Skill gaps" rows={r.skillGaps} cols={[['competency', 'Competency'], ['employeesWithGap', 'Employees with a gap', 'r']]} empty="No gaps recorded." /><p className="muted small">{r.note}</p></Card>
        </>
      )}</Async>
    </>
  );
}

function Contracts() {
  const [days, setDays] = useState('60');
  const q = useQuery(() => hcm.contracts(Number(days) || 30), [days]);
  return (
    <>
      <PageHeader title="Contract and contingent workers" subtitle="Contracts ending soon and the site access that must be withdrawn (recorded only; no access-control integration)." />
      <Filter label="Ending within days" value={days} onChange={setDays} />
      <Card><Async q={q}>{(rows) => <Table label="Contract expiry" rows={rows} cols={[['employee', 'Employee'], ['name', 'Name'], ['employmentType', 'Type'], ['agency', 'Agency'], ['contractEnd', 'Contract ends'], ['daysLeft', 'Days left', 'r'], ['siteAccess', 'Site access'], ['accessRevocationDue', 'Withdraw access', '', (x) => (x.accessRevocationDue ? 'Yes' : '')]]} empty="No contracts end in this period." />}</Async></Card>
    </>
  );
}

function JobHistory({ doc }) {
  const q = useQuery(() => docs(BASES.hcm).list('JOBHISTORY', { q: doc.number }), [doc.number]);
  return (
    <Card title="Job history">
      <Async q={q}>{(rows) => <Table label="Job history" rows={rows.filter((r) => r.data.employee === doc.number).sort((a, b) => (a.data.effectiveDate < b.data.effectiveDate ? 1 : -1))} cols={[['number', 'Entry'], ['effectiveDate', 'Effective', '', (r) => r.data.effectiveDate], ['changeType', 'Change', '', (r) => r.data.changeType], ['summary', 'What changed', '', (r) => r.data.summary]]} />}</Async>
    </Card>
  );
}

function CareerSiteExtras({ doc }) {
  const url = `${window.location.origin}${window.location.pathname}#/careers/${doc.data.slug}`;
  return (
    <Card title="Public page">
      {doc.status === 'PUBLISHED'
        ? <p>Live at <a href={url} target="_blank" rel="noreferrer" aria-label="Open the public career page">{url}</a>. It lists the open requisitions of company {doc.companyCode} that were posted to the career site; applications arrive as candidates and applications in the recruiting pipeline.</p>
        : <p className="muted small">Not published. Publishing makes this page visible to anyone who has the address, on this system only; nothing is sent to job boards or social networks (approval A-22). Requisitions appear on it when they are posted with the career-site channel.</p>}
    </Card>
  );
}

const extras = (doc, type) => {
  switch (type.kind) {
    case 'EMPLOYEE': return <><BalanceExtras doc={doc} /><JobHistory doc={doc} /></>;
    case 'APPLICATION': return <ApplicationExtras doc={doc} />;
    case 'INTERVIEW': return <InterviewInvitation doc={doc} />;
    case 'CAREERSITE': return <CareerSiteExtras doc={doc} />;
    case 'OFFER': return <OfferExtras doc={doc} />;
    case 'GLOBALASSIGN': return <Phase3Notice />;
    case 'PUNCH': return <PunchExtras doc={doc} />;
    case 'CPLAN': return <PlanExtras doc={doc} />;
    case 'SURVEY': return <SurveyExtras doc={doc} />;
    default: return null;
  }
};

function HcmList() {
  const { kind } = useParams();
  return <>{kind === 'globalassign' && <Phase3Notice />}<DocList module="hcm" route={R} /></>;
}

export default function HcmApp() {
  return (
    <RequireAuth permission="hcm.module.access">
      <Routes>
        <Route element={<ModuleShell title="Human Capital (HCM)" tag="Employee central, recruiting, performance, learning, compensation. No payroll." nav={NAV} />}>
          <Route index element={<Navigate to="me" replace />} />
          <Route path="me" element={<MySpace />} />
          <Route path="leavecalendar" element={<LeaveCalendar />} />
          <Route path="comparatio" element={<CompaRatio />} />
          <Route path="rates" element={<RateLookup />} />
          <Route path="candidateduplicates" element={<CandidateDuplicates />} />
          <Route path="subjectactions" element={<SubjectActions />} />
          <Route path="accesslog" element={<AccessLog />} />
          <Route path="offerlink" element={<OfferLink />} />
          <Route path="calendarfiles" element={<CalendarFiles />} />
          <Route path="compoffexpiry" element={<CompOffExpiry />} />
          <Route path="preboardinglink" element={<PreboardingAdmin />} />
          <Route path="campaignreport" element={<CampaignReport />} />
          <Route path="dataquality" element={<DataGaps />} />
          <Route path="retentionreport" element={<RetentionReport />} />
          <Route path="letterpdf" element={<LetterDownload />} />
          <Route path="careerpath" element={<CareerPath />} />
          <Route path="orgchart" element={<OrgChart />} />
          <Route path="skillsearch" element={<SkillSearch />} />
          <Route path="utilisation" element={<Utilisation />} />
          <Route path="timeevaluation" element={<TimeEvaluation />} />
          <Route path="missingtimesheets" element={<MissingTimesheets />} />
          <Route path="probation" element={<ProbationDue />} />
          <Route path="employeereport" element={<EmployeeReport />} />
          <Route path="goaltree" element={<GoalTree />} />
          <Route path="ninebox" element={<NineBox />} />
          <Route path="successionview" element={<SuccessionView />} />
          <Route path="compliance" element={<Compliance />} />
          <Route path="analytics" element={<Analytics />} />
          <Route path="planning" element={<Planning />} />
          <Route path="contracts" element={<Contracts />} />
          <Route path="orgasof" element={<OrgAsOf />} />
          <Route path="lifecycle" element={<Lifecycle />} />
          <Route path="forecast" element={<Forecast />} />
          <Route path="headcountasof" element={<HeadcountAsOf />} />
          <Route path="attendancereport" element={<AttendanceReport />} />
          <Route path="attrition" element={<AttritionReport />} />
          <Route path="policyreport" element={<PolicyReport />} />
          <Route path="celebrations" element={<Celebrations />} />
          <Route path="directory" element={<Directory />} />
          <Route path="helpdeskreport" element={<HelpdeskReport />} />
          <Route path="headcountbudget" element={<HeadcountBudget />} />
          <Route path="trainingreport" element={<TrainingReport />} />
          <Route path="mentormatch" element={<MentorMatch />} />
          <Route path="performanceinputs" element={<PerformanceInputs />} />
          <Route path="referralreport" element={<ReferralReport />} />
          <Route path=":kind" element={<HcmList />} />
          <Route path=":kind/new" element={<DocForm module="hcm" route={R} defaults={() => ({ companyCode: '1000', joiningDate: today(), employmentType: 'PERMANENT', appliedOn: today(), assessedOn: today(), checkinDate: today(), effectiveDate: today() })} />} />
          <Route path=":kind/:number" element={<DocDetail module="hcm" route={R} extras={extras} />} />
          <Route path=":kind/:number/edit" element={<DocForm module="hcm" route={R} />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
