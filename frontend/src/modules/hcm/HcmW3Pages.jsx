import { useState } from 'react';
import { Badge, Button, Card, DataTable, PageHeader, KpiTile } from '../../components/ui.jsx';
import { TileGrid } from '../../components/Tile.jsx';
import { useQuery } from '../../api.js';
import { w3 } from '../../docs/w3Api.js';
import { downloadPdf } from '../../docs/pdfDownload.js';
import { downloadText } from '../../docs/download.js';
import { Feedback, useAction } from '../../admin/common.jsx';
import { gapText, publicLink } from '../../admin/w3Logic.js';

const errText = (e) => e?.errors?.[0] ?? String(e);

/** Comp-off expiry (HCM-040): preview what would lapse, then take it off the balance. */
export function CompOffExpiry() {
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  const go = (dry) => run(async () => setRes(await w3.compOffExpire(dry)), dry ? 'Preview ready. Nothing was changed.' : 'Expired comp-off was taken off the balances.');
  const columns = [
    { key: 'claim', header: 'Claim', accessor: (r) => r.claim },
    { key: 'employee', header: 'Employee', accessor: (r) => r.employee },
    { key: 'expiredOn', header: 'Expired on', accessor: (r) => r.expiredOn },
    { key: 'granted', header: 'Granted (half days)', align: 'right', accessor: (r) => r.grantedHalfDays },
    { key: 'expired', header: 'Lapsed (half days)', align: 'right', accessor: (r) => r.expiredHalfDays },
  ];
  return (
    <>
      <PageHeader title="Comp-off expiry" subtitle="Unused compensatory time that has passed its expiry date is taken off the leave balance, oldest first. The expiry date comes from the policy; run a preview first." />
      <Feedback state={st} />
      <Card>
        <Button busy={st.busy} onClick={() => go(true)}>Preview</Button>{' '}
        <Button busy={st.busy} onClick={() => go(false)}>Expire now</Button>
      </Card>
      {res && (
        <>
          <TileGrid kind="stat" role="group" aria-label="Expiry result">
            <KpiTile label={res.dryRun ? 'Preview: claims' : 'Claims settled'} value={res.claims} tone="green" />
            <KpiTile label="Half days lapsed" value={res.expiredHalfDays} tone={res.expiredHalfDays ? 'orange' : 'green'} />
          </TileGrid>
          <Card title="Claims"><DataTable columns={columns} rows={res.rows} label="Expiring comp-off" empty="Nothing has expired." /></Card>
        </>
      )}
    </>
  );
}

/** Pre-boarding link (HCM-063): a one-time link so a new hire can complete the allowed pre-boarding tasks before they have a login. */
export function PreboardingAdmin() {
  const [run, st] = useAction();
  const [n, setN] = useState('');
  const [link, setLink] = useState(null);
  const full = link ? publicLink(window.location.origin, window.location.pathname, link.path) : '';
  return (
    <>
      <PageHeader title="Pre-boarding link" subtitle="Create a link for a new hire's onboarding case. They open it without signing in and complete only the listed tasks. The link expires and can be revoked." />
      <Feedback state={st} />
      <Card>
        <form onSubmit={(e) => { e.preventDefault(); run(async () => setLink(await w3.preboardLink(n.trim())), 'Link created. Copy it now.'); }}>
          <div className="form-grid"><label>Onboarding number <input aria-label="Onboarding number" value={n} onChange={(e) => setN(e.target.value)} required /></label></div>
          <Button type="submit" busy={st.busy}>Create link</Button>{' '}
          <Button busy={st.busy} onClick={() => run(async () => { const r = await w3.preboardRevoke(n.trim()); setLink(null); return r; }, 'Links revoked.')}>Revoke links</Button>
        </form>
        {link && <p role="status">Link for {link.onboarding} (valid to {link.validTo}): <code aria-label="Pre-boarding link">{full}</code></p>}
      </Card>
    </>
  );
}

/** Nurturing campaign report (HCM-062): per campaign, who can be reached and what was handed over. */
export function CampaignReport() {
  const [run, st] = useAction();
  const [tick, setTick] = useState(0);
  const [last, setLast] = useState(null);
  const q = useQuery(() => w3.campaignReport().then((rows) => ({ rows })).catch((e) => ({ error: errText(e) })), [tick]);
  const columns = [
    { key: 'campaign', header: 'Campaign', accessor: (r) => r.campaign },
    { key: 'name', header: 'Name', accessor: (r) => r.name },
    { key: 'status', header: 'State', render: (r) => <Badge tone={r.status === 'RUNNING' ? 'green' : 'neutral'}>{r.status}</Badge>, accessor: (r) => r.status },
    { key: 'pool', header: 'In pool', align: 'right', accessor: (r) => r.poolCandidates },
    { key: 'reach', header: 'Reachable (consent, no opt-out)', align: 'right', accessor: (r) => r.reachable },
    { key: 'steps', header: 'Handed over per step', accessor: (r) => Object.entries(r.handedOverPerStep ?? {}).map(([s, c]) => `step ${s}: ${c}`).join(', ') },
    { key: 'ns', header: 'Not transmitted', align: 'right', accessor: (r) => r.notTransmitted },
  ];
  return (
    <>
      <PageHeader title="Nurturing campaigns" subtitle="Only candidates who gave consent and have not opted out are reached. Every message carries a one-click opt-out." />
      <Feedback state={st} />
      <Card><Button busy={st.busy} onClick={() => run(async () => { setLast(await w3.runCampaigns()); setTick(tick + 1); }, 'Campaigns ran.')}>Run campaigns now</Button>
        {last && <p role="status">Handed over {last.handedOver}; skipped: no consent {last.skippedNoConsent}, opted out {last.skippedOptOut}, too soon {last.skippedGap}.</p>}</Card>
      {q.data?.error && <div className="alert" role="status">{q.data.error}</div>}
      {q.data?.rows && <Card title="Report"><DataTable columns={columns} rows={q.data.rows} label="Campaign report" empty="No campaigns." /></Card>}
    </>
  );
}

/** Data quality (HCM-011 country data and HCM-001 master completeness). */
export function DataGaps() {
  const [country, setCountry] = useState('');
  const c = useQuery(() => w3.countryGaps(country || undefined).catch((e) => ({ error: errText(e) })), [country]);
  const m = useQuery(() => w3.masterGaps().catch((e) => ({ error: errText(e) })), []);
  const cols = (label, key) => [
    { key: 'employee', header: 'Employee', accessor: (r) => r.employee },
    { key: 'name', header: 'Name', accessor: (r) => r.name ?? '' },
    ...(key === 'problems' ? [{ key: 'country', header: 'Country', accessor: (r) => r.country ?? '' }] : []),
    { key: 'gaps', header: label, accessor: (r) => gapText(r) },
  ];
  return (
    <>
      <PageHeader title="Employee data quality" subtitle="Country-specific field rules and required master data fields, as configured. Shows what to correct; changes nothing." />
      <Card><div className="form-grid"><label>Country (blank = all) <input aria-label="Country filter" value={country} onChange={(e) => setCountry(e.target.value)} /></label></div></Card>
      {c.data?.error && <div className="alert" role="status">{c.data.error}</div>}
      {c.data && !c.data.error && <Card title={`Country data: ${c.data.withProblems} of ${c.data.checked} with problems`}><DataTable columns={cols('Problems', 'problems')} rows={c.data.rows} label="Country data problems" empty="No problems found." /></Card>}
      {m.data?.error && <div className="alert" role="status">{m.data.error}</div>}
      {m.data && !m.data.error && <Card title={`Master data: ${m.data.incomplete} of ${m.data.checked} incomplete`}><DataTable columns={cols('Missing', 'missing')} rows={m.data.rows} label="Incomplete employee records" empty="Every checked record is complete." /></Card>}
    </>
  );
}

/** HR retention report (HCM-114): how many records are past their retention period. Numbers and record numbers only; nothing is deleted. */
export function RetentionReport() {
  const q = useQuery(() => w3.retention().catch((e) => ({ error: errText(e) })), []);
  const d = q.data;
  return (
    <>
      <PageHeader title="HR retention report" subtitle="Former employees and unsuccessful candidates past their retention period. Nothing is deleted here; erasure stays the audited data subject action." />
      {d?.error && <div className="alert" role="status">{d.error}</div>}
      {d && !d.error && (
        <>
          <TileGrid kind="stat" role="group" aria-label="Retention summary">
            <KpiTile label="Employees past retention" value={d.employeesDue.length} tone={d.employeesDue.length ? 'orange' : 'green'} />
            <KpiTile label="Candidates past retention" value={d.candidatesDue.length} tone={d.candidatesDue.length ? 'orange' : 'green'} />
            <KpiTile label="Employee period (years)" value={d.employeeRetentionYears} tone="green" />
            <KpiTile label="Applicant period (months)" value={d.applicantRetentionMonths} tone="green" />
          </TileGrid>
          <Card title="Record numbers">
            <p>Employees: <span aria-label="Employees due">{d.employeesDue.join(', ') || 'none'}</span></p>
            <p>Candidates: <span aria-label="Candidates due">{d.candidatesDue.join(', ') || 'none'}</span></p>
            <p className="muted">{d.note}</p>
          </Card>
        </>
      )}
    </>
  );
}

/** HR letter PDF (HCM-017, HCM-071): download the PDF of an issued letter. */
export function LetterDownload() {
  const [run, st] = useAction();
  const [n, setN] = useState('');
  return (
    <>
      <PageHeader title="HR letter PDF" subtitle="Download the PDF of a letter from its number. The wording comes from the letter template; pay is never a merge field." />
      <Feedback state={st} />
      <Card>
        <form onSubmit={(e) => { e.preventDefault(); run(async () => downloadPdf(await w3.letterPdf(n.trim())), 'The letter was downloaded.'); }}>
          <div className="form-grid"><label>Letter number <input aria-label="Letter number" value={n} onChange={(e) => setN(e.target.value)} required /></label></div>
          <Button type="submit" busy={st.busy}>Download PDF</Button>
        </form>
      </Card>
    </>
  );
}

/** Calendar files (PLATFORM-119): an invitation for a course session and your own approved leave, as .ics files for any calendar program. Nothing is e-mailed. */
export function CalendarFiles() {
  const [run, st] = useAction();
  const [session, setSession] = useState('');
  const [range, setRange] = useState({ from: '', to: '' });
  return (
    <>
      <PageHeader title="Calendar files" subtitle="Download a course session invitation or your own approved leave as a calendar file (.ics). Nothing is sent by e-mail." />
      <Feedback state={st} />
      <Card title="Course session">
        <form onSubmit={(e) => { e.preventDefault(); run(async () => { const r = await w3.sessionIcs(session.trim()); downloadText(r.filename, r.content, 'text/calendar'); }, 'The invitation was downloaded.'); }}>
          <div className="form-grid"><label>Session number <input aria-label="Session number" value={session} onChange={(e) => setSession(e.target.value)} required /></label></div>
          <Button type="submit" busy={st.busy}>Download invitation</Button>
        </form>
      </Card>
      <Card title="My leave">
        <form onSubmit={(e) => { e.preventDefault(); run(async () => { const r = await w3.myLeaveIcs(range.from, range.to); downloadText(r.filename, r.content, 'text/calendar'); }, 'Your leave was downloaded.'); }}>
          <div className="form-grid">
            <label>From <input type="date" aria-label="Leave from" value={range.from} onChange={(e) => setRange({ ...range, from: e.target.value })} required /></label>
            <label>To <input type="date" aria-label="Leave to" value={range.to} onChange={(e) => setRange({ ...range, to: e.target.value })} required /></label>
          </div>
          <Button type="submit" busy={st.busy}>Download my leave</Button>
        </form>
      </Card>
    </>
  );
}
