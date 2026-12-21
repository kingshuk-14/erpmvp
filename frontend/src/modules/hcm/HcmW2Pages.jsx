import { useState } from 'react';
import { Badge, Button, Card, DataTable, PageHeader, KpiTile } from '../../components/ui.jsx';
import { TileGrid } from '../../components/Tile.jsx';
import { useQuery } from '../../api.js';
import { w2 } from '../../docs/w2Api.js';
import { Feedback, useAction } from '../../admin/common.jsx';
import { bpsText, minorText } from '../../admin/w2Logic.js';
import { stamp } from '../../admin/systemLogic.js';

const Off = ({ message }) => (message ? <div className="alert" role="status">{message}</div> : null);
const reason = (st) => (st.errors?.[0] ?? '');

/** Compa-ratio (HCM-085): pay against the pay-grade midpoint, per grade. */
export function CompaRatio() {
  const [grade, setGrade] = useState('');
  const q = useQuery(() => w2.compa(grade || undefined).catch((e) => ({ error: e.errors?.[0] ?? String(e) })), [grade]);
  const d = q.data;
  const columns = [
    { key: 'grade', header: 'Pay grade', accessor: (r) => r.grade },
    { key: 'people', header: 'People', align: 'right', accessor: (r) => r.people },
    { key: 'avg', header: 'Average compa-ratio', align: 'right', accessor: (r) => bpsText(r.avgCompaRatioBps) },
    { key: 'below', header: 'Below minimum', align: 'right', accessor: (r) => r.belowMin },
    { key: 'above', header: 'Above maximum', align: 'right', accessor: (r) => r.aboveMax },
    { key: 'nc', header: 'Not computable', align: 'right', accessor: (r) => r.notComputable },
  ];
  const rcolumns = [
    { key: 'employee', header: 'Employee', accessor: (r) => r.employee },
    { key: 'grade', header: 'Grade', accessor: (r) => r.grade },
    { key: 'base', header: 'Annual base', align: 'right', accessor: (r) => minorText(r.annualBaseMinor) },
    { key: 'mid', header: 'Midpoint', align: 'right', accessor: (r) => minorText(r.midMinor) },
    { key: 'ratio', header: 'Compa-ratio', align: 'right', accessor: (r) => bpsText(r.compaRatioBps) },
    { key: 'pos', header: 'Position', render: (r) => <Badge tone={r.position === 'IN_RANGE' ? 'green' : 'orange'}>{r.position}</Badge>, accessor: (r) => r.position },
  ];
  return (
    <>
      <PageHeader title="Compa-ratio" subtitle="Pay against the midpoint of the pay grade (100 % = at the midpoint). Shown per grade; individual rows only when the switch for them is on. HR with all-scope access only." />
      <Card><div className="form-grid"><label>Pay grade (blank = all) <input aria-label="Grade filter" value={grade} onChange={(e) => setGrade(e.target.value)} /></label></div></Card>
      {d?.error && <Off message={d.error} />}
      {d && !d.error && (
        <>
          <TileGrid kind="stat" role="group" aria-label="Compa-ratio summary">
            <KpiTile label="Grades" value={d.grades.length} tone="green" />
            <KpiTile label="People" value={d.grades.reduce((a, g) => a + g.people, 0)} tone="green" />
            <KpiTile label="Outside range" value={d.grades.reduce((a, g) => a + g.belowMin + g.aboveMax, 0)} tone={d.grades.some((g) => g.belowMin + g.aboveMax) ? 'orange' : 'green'} />
          </TileGrid>
          <Card title="By pay grade"><DataTable columns={columns} rows={d.grades} label="Compa-ratio by grade" empty="No salary records." /></Card>
          {d.individual && <Card title="Individuals"><DataTable columns={rcolumns} rows={d.rows} label="Compa-ratio by person" empty="Nobody." paginated pageSize={20} /></Card>}
          <p className="muted">{d.note}</p>
        </>
      )}
    </>
  );
}

/** Per-diem and mileage rate lookup (HCM-102); the tables themselves are reference data under Module configuration. */
export function RateLookup() {
  const [run, st] = useAction();
  const [pd, setPd] = useState({ locationClass: '', grade: '', date: '', days: '1' });
  const [mi, setMi] = useState({ vehicleType: '', date: '', km: '10' });
  const [r1, setR1] = useState(null);
  const [r2, setR2] = useState(null);
  const Out = ({ r, unit }) => (r ? <p role="status" aria-label="Rate result">Rate {r.rate}: {minorText(r[unit])} {r.currency} per {unit === 'ratePerDayMinor' ? 'day' : 'km'}; total {minorText(r.totalMinor)} {r.currency} (valid on {r.validOn}).</p> : null);
  return (
    <>
      <PageHeader title="Rates: per diem and mileage" subtitle="Look up the rate valid on a date. Rates are entered as reference data (Module configuration, Human Capital). Nothing here is a built-in rate." />
      <Feedback state={st} />
      <Card title="Per diem">
        <form onSubmit={(e) => { e.preventDefault(); run(async () => setR1(await w2.perDiem({ locationClass: pd.locationClass, grade: pd.grade || undefined, date: pd.date || undefined, days: pd.days })), 'Rate found.'); }}>
          <div className="form-grid">
            <label>Location class <input aria-label="Location class" value={pd.locationClass} onChange={(e) => setPd({ ...pd, locationClass: e.target.value })} required /></label>
            <label>Grade (optional) <input aria-label="Rate grade" value={pd.grade} onChange={(e) => setPd({ ...pd, grade: e.target.value })} /></label>
            <label>Date (blank = today) <input aria-label="Rate date" value={pd.date} onChange={(e) => setPd({ ...pd, date: e.target.value })} placeholder="2026-12-01" /></label>
            <label>Days <input aria-label="Days" type="number" min="1" value={pd.days} onChange={(e) => setPd({ ...pd, days: e.target.value })} required /></label>
          </div>
          <Button type="submit" busy={st.busy}>Look up per diem</Button>
        </form>
        <Out r={r1} unit="ratePerDayMinor" />
      </Card>
      <Card title="Mileage">
        <form onSubmit={(e) => { e.preventDefault(); run(async () => setR2(await w2.mileage({ vehicleType: mi.vehicleType, date: mi.date || undefined, km: mi.km })), 'Rate found.'); }}>
          <div className="form-grid">
            <label>Vehicle type <input aria-label="Vehicle type" value={mi.vehicleType} onChange={(e) => setMi({ ...mi, vehicleType: e.target.value })} required /></label>
            <label>Date (blank = today) <input aria-label="Mileage date" value={mi.date} onChange={(e) => setMi({ ...mi, date: e.target.value })} /></label>
            <label>Kilometres <input aria-label="Kilometres" type="number" min="1" value={mi.km} onChange={(e) => setMi({ ...mi, km: e.target.value })} required /></label>
          </div>
          <Button type="submit" busy={st.busy}>Look up mileage</Button>
        </form>
        <Out r={r2} unit="ratePerKmMinor" />
      </Card>
    </>
  );
}

/** Candidates that look like the same person (HCM-056). */
export function CandidateDuplicates() {
  const q = useQuery(() => w2.duplicates(), []);
  const columns = [
    { key: 'name', header: 'Name', accessor: (r) => r.name },
    { key: 'candidates', header: 'Candidate records', accessor: (r) => (r.candidates ?? []).join(', ') },
  ];
  return (
    <>
      <PageHeader title="Possible duplicate candidates" subtitle="Candidates with the same e-mail address or phone number. Open the records and withdraw or merge by hand." />
      <Card><DataTable columns={columns} rows={q.data} loading={!q.data && !q.error} label="Duplicate candidates" empty="No duplicates found." /></Card>
    </>
  );
}

/** Data subject export and erasure (HCM-115). */
export function SubjectActions() {
  const [run, st] = useAction();
  const [employee, setEmployee] = useState('');
  const [dsar, setDsar] = useState('');
  const [data, setData] = useState(null);
  const [erased, setErased] = useState(null);
  const download = () => {
    const url = URL.createObjectURL(new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' }));
    const a = document.createElement('a'); a.href = url; a.download = `${employee}-export.json`; a.click(); URL.revokeObjectURL(url);
  };
  return (
    <>
      <PageHeader title="Subject export and erasure" subtitle="Answer an access request with everything HR holds about one person, or anonymise a former employee after the retention period. Erasure needs a data subject request of type ERASURE that is in progress, and is refused under a legal hold." />
      <Feedback state={st} />
      <Card title="Export">
        <form onSubmit={(e) => { e.preventDefault(); run(async () => setData(await w2.dsarExport(employee.trim())), 'Export ready.'); }}>
          <div className="form-grid"><label>Employee number <input aria-label="Employee number" value={employee} onChange={(e) => setEmployee(e.target.value)} required /></label></div>
          <Button type="submit" busy={st.busy}>Prepare export</Button>{' '}
          {data && <Button onClick={download} aria-label="Download export">Download as file</Button>}
        </form>
        {data && <p role="status">Export of {employee}: {Object.keys(data.records).length} kind(s) of records. Not exported: {(data.notExported ?? []).join(', ')}.</p>}
      </Card>
      <Card title="Erase a former employee">
        <form onSubmit={(e) => { e.preventDefault(); if (!window.confirm(`Anonymise ${employee}? This cannot be undone.`)) return; run(async () => setErased(await w2.dsarErase(employee.trim(), dsar.trim())), 'Employee record anonymised.'); }}>
          <div className="form-grid">
            <label>Employee number <input aria-label="Erase employee number" value={employee} onChange={(e) => setEmployee(e.target.value)} required /></label>
            <label>Data subject request number <input aria-label="Request number" value={dsar} onChange={(e) => setDsar(e.target.value)} required /></label>
          </div>
          <Button type="submit" busy={st.busy}>Erase</Button>
        </form>
        {erased && <p role="status">Anonymised {erased.employee}: {erased.linkedRecordsAnonymised} linked record(s), {erased.filesRemoved} file(s) removed.</p>}
      </Card>
    </>
  );
}

/** Who read HR records (HCM-025): the read log filtered to HCM. */
export function AccessLog() {
  const [actor, setActor] = useState('');
  const q = useQuery(() => w2.hcmAccessLog(actor || undefined), [actor]);
  const columns = [
    { key: 'at', header: 'When', accessor: (r) => stamp(r.at) },
    { key: 'actor', header: 'Who', accessor: (r) => r.actor },
    { key: 'object', header: 'Record', accessor: (r) => r.object },
    { key: 'dataClass', header: 'Class', accessor: (r) => r.dataClass ?? '' },
    { key: 'rows', header: 'Rows', align: 'right', accessor: (r) => r.rows },
  ];
  return (
    <>
      <PageHeader title="Access log" subtitle="Who read HR records that are logged (the kinds are chosen in the read-log configuration). Empty while the read log is off." />
      <Card title="Reads" right={<label>Who <input aria-label="Access log reader" value={actor} onChange={(e) => setActor(e.target.value)} /></label>}>
        <DataTable columns={columns} rows={q.data} loading={!q.data && !q.error} label="HR access log" empty="No reads recorded." paginated pageSize={20} />
      </Card>
    </>
  );
}

/** Offer link (HCM-059): HR creates the one-time link for a sent offer. */
export function OfferLink() {
  const [run, st] = useAction();
  const [offer, setOffer] = useState('');
  const [link, setLink] = useState(null);
  const full = link ? `${window.location.origin}${window.location.pathname}#${link.path}` : '';
  return (
    <>
      <PageHeader title="Offer acceptance link" subtitle="Create a one-time link for an offer that has been sent. The candidate opens it, types their full name and accepts or declines. The link works once and expires." />
      <Feedback state={st} />
      <Card>
        <form onSubmit={(e) => { e.preventDefault(); run(async () => setLink(await w2.offerLink(offer.trim())), 'Link created. Copy it now.'); }}>
          <div className="form-grid"><label>Offer number <input aria-label="Offer number" value={offer} onChange={(e) => setOffer(e.target.value)} required /></label></div>
          <Button type="submit" busy={st.busy}>Create link</Button>
        </form>
        {link && <p role="status">Link for {link.offer} (valid to {link.validTo}): <code aria-label="Offer link">{full}</code></p>}
      </Card>
    </>
  );
}
