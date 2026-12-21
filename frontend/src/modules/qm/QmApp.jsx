import { useState } from 'react';
import { Link, Navigate, Route, Routes, useNavigate, useParams } from 'react-router-dom';
import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { RequireAuth, useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { docs, BASES, qm, records } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import { a1Page } from '../a1/A1Reports.jsx';
import { ClaimCard, CertPdfButton, QmDashboard, QmResultsEntry, QmWarrantyAnalysis, QmWorklist, VisionStubNotice } from './QmPages.jsx';

const NAV = [
  ['/qm/overview', 'Overview', 'qm.summary.read'],
  ['/qm/dashboard', 'Quality dashboard', 'qm.dashboard.read'],
  ['/qm/worklist', 'Worklist', 'qm.worklist.read'],
  ['/qm/inspplan', 'Inspection plans', 'qm.inspplan.read'],
  ['/qm/insplot', 'Inspection lots', 'qm.insplot.read'],
  ['/qm/ncr', 'Non-conformance reports', 'qm.ncr.read'],
  ['/qm/capa', 'CAPA due and overdue', 'qm.capa.read'],
  ['/qm/receipt', 'Inspect a receipt', 'qm.flow.create'],
  ['/qm/cert', 'Certificates (CoC / MTC)', 'qm.cert.read'],
  ['/qm/calibration', 'Calibration schedule', 'qm.calibration.read'],
  ['/qm/calrec', 'Calibration records', 'qm.calrec.read'],
  ['/qm/warranty', 'Warranty claims', 'qm.warranty.read'],
  ['/qm/warranty-clusters', 'Defect clusters', 'qm.warranty.analyse'],
  ['/qm/warranty-analysis', 'Warranty analysis', 'qm.warranty.analyse'],
  ['/qm/supclaim', 'Supplier claims', 'qm.supclaim.read'],
  ['/qm/sampletable', 'Sample-size tables', 'qm.sampletable.read'],
  ['/qm/dynmod', 'Dynamic modification', 'qm.dynmod.read'],
  ['/qm/skiplot', 'Skipped receipts', 'qm.skiplot.read'],
  ['/qm/vision', 'Vision inspection summary', 'qm.visionresult.read'],
  ['/qm/visionresult', 'Vision results', 'qm.visionresult.read'],
  ['/qm/spc', 'SPC charts', 'qm.spc.read'],
  ['/qm/spcparam', 'SPC parameters', 'qm.spcparam.read'],
  ['/qm/spcsample', 'SPC readings', 'qm.spcsample.read'],
  ['/qm/supplier-quality', 'Supplier quality', 'qm.supplier.read'],
  ['/qm/audit-export', 'Audit export', 'qm.auditexport.read'],
  ['/qm/defect', 'Defects', 'qm.defect.read'],
  ['/qm/ncritem', 'Non-conformance tasks', 'qm.ncritem.read'],
  ['/qm/defect-pareto', 'Defect Pareto', 'qm.analysis.read'],
  ['/qm/characteristic-history', 'Characteristic history', 'qm.analysis.read'],
  ['/qm/batch-status', 'Batch quality status', 'qm.analysis.read'],
  ['/qm/mastchar-where-used', 'Master characteristic where-used', 'qm.inspplan.read'],
];
const R = '/qm';
const QmDefectPareto = a1Page('qm-defect-pareto'), QmCharHistory = a1Page('qm-characteristic-history'), QmBatchStatus = a1Page('qm-batch-status'), QmMastcharWhereUsed = a1Page('qm-mastchar-where-used');
const qty = (v) => showValue({ type: 'QTY' }, v / 1000);

function Overview() {
  const q = useQuery(() => qm.summary(), []);
  return (
    <>
      <PageHeader title="Quality overview" subtitle="Inspection lots by status and the rejection rate per product (accepted with deviation counts as accepted)." />
      <Card>
        <Async q={q}>{(s) => (
          <>
            <p role="status">Open non-conformance reports <strong>{s.openNcr}</strong>.</p>
            {Object.keys(s.lotsByStatus).length === 0 ? <Empty>No inspection lots yet.</Empty> : (
              <table className="tbl compact" aria-label="Lots by status"><thead><tr><th>Status</th><th className="r">Lots</th></tr></thead><tbody>{Object.entries(s.lotsByStatus).map(([k, v]) => <tr key={k}><td>{k}</td><td className="r">{v}</td></tr>)}</tbody></table>
            )}
            {s.byMaterial.length > 0 && (
              <table className="tbl compact" aria-label="Rejection rate"><thead><tr><th>Material</th><th className="r">Accepted</th><th className="r">Rejected</th><th className="r">Rejection %</th></tr></thead>
                <tbody>{s.byMaterial.map((r) => <tr key={r.material}><td className="mono">{r.material}</td><td className="r">{r.accepted}</td><td className="r">{r.rejected}</td><td className="r">{r.rejectionPercent}</td></tr>)}</tbody></table>
            )}
          </>
        )}</Async>
      </Card>
    </>
  );
}


const num = (v, d = 3) => (v == null ? '' : Number(v).toFixed(d));

/** One control chart as SVG: points, centre line, control limits and flagged points. */
function ControlChart({ title, label, values, center, ucl, lcl, flags }) {
  const W = 760, H = 220, P = 36;
  const all = [...values, ucl, lcl, center].filter((v) => v != null);
  const lo = Math.min(...all), hi = Math.max(...all), span = hi - lo || 1;
  const x = (i) => P + (values.length <= 1 ? 0 : (i * (W - 2 * P)) / (values.length - 1));
  const y = (v) => H - P - ((v - lo) / span) * (H - 2 * P);
  const line = (v, cls, name) => <g key={name}><line x1={P} x2={W - P} y1={y(v)} y2={y(v)} className={cls} strokeDasharray={name === 'center' ? '' : '5 4'} stroke={name === 'center' ? '#2f6f4e' : '#b34a2e'} /><text x={W - P + 2} y={y(v) + 3} fontSize="10">{name} {num(v)}</text></g>;
  return (
    <figure aria-label={title} style={{ margin: '0 0 1rem' }}>
      <figcaption style={{ fontWeight: 600 }}>{title}</figcaption>
      <svg viewBox={`0 0 ${W + 70} ${H}`} role="img" aria-label={label} style={{ width: '100%', maxWidth: 900 }}>
        {line(center, 'cl', 'center')}{line(ucl, 'ucl', 'UCL')}{line(lcl, 'lcl', 'LCL')}
        <polyline fill="none" stroke="#35557a" strokeWidth="1.5" points={values.map((v, i) => `${x(i)},${y(v)}`).join(' ')} />
        {values.map((v, i) => <circle key={i} cx={x(i)} cy={y(v)} r={flags[i] ? 5 : 3} fill={flags[i] ? '#c0392b' : '#35557a'} data-flag={flags[i] ? 'true' : 'false'}><title>{`#${i + 1}: ${num(v)}`}</title></circle>)}
      </svg>
    </figure>
  );
}

function SpcOverview() {
  const q = useQuery(() => qm.spc(), []);
  return (
    <>
      <PageHeader title="SPC charts" subtitle="X-bar and R control charts per process parameter. Record readings under SPC readings; parameters, specification limits and the signal rules are configuration." />
      <Card>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No SPC parameters yet. Create one under SPC parameters.</Empty> : (
          <table className="tbl compact" aria-label="SPC parameters overview"><thead><tr><th>Parameter</th><th>Name</th><th className="r">Subgroups</th><th className="r">Cp</th><th className="r">Cpk</th><th>Chart status</th><th className="r">Signals</th></tr></thead>
            <tbody>{rows.map((r) => <tr key={r.parameter}><td><Link to={`${R}/spc/${r.parameter}`}>{r.parameter}</Link></td><td>{r.name}</td><td className="r">{r.subgroups}</td><td className="r num">{num(r.cp, 2)}</td><td className="r num">{num(r.cpk, 2)}</td><td>{r.chartStatus}</td><td className="r">{r.signals}</td></tr>)}</tbody></table>
        )}</Async>
      </Card>
    </>
  );
}

function SpcChart() {
  const { parameter } = useParams();
  const q = useQuery(() => qm.spcChart(parameter), [parameter]);
  return (
    <>
      <PageHeader title={`SPC chart ${parameter}`} subtitle="Control limits come from the baseline subgroups; capability uses the within-subgroup sigma (Rbar / d2) for Cp and Cpk and the overall deviation for Pp and Ppk." />
      <Async q={q}>{(c) => (
        <>
          <Card>
            <p role="status">{c.name} ({c.unit ?? 'no unit'}), subgroups of {c.subgroupSize}, {c.subgroups} subgroups. Status <strong>{c.status}</strong>{c.message ? ` - ${c.message}` : ''}.</p>
            {c.xbarChart && (
              <>
                <ControlChart title="X-bar chart" label="X-bar chart" values={c.points.map((p) => p.xbar)} center={c.xbarChart.center} ucl={c.xbarChart.ucl} lcl={c.xbarChart.lcl} flags={c.points.map((p) => p.signals.some((s) => s.startsWith('XBAR')))} />
                <ControlChart title="R chart" label="R chart" values={c.points.map((p) => p.range)} center={c.rChart.center} ucl={c.rChart.ucl} lcl={c.rChart.lcl} flags={c.points.map((p) => p.signals.some((s) => s.startsWith('R-')))} />
              </>
            )}
          </Card>
          {c.capability && (
            <Card title="Capability">
              <table className="tbl compact" aria-label="Capability"><tbody>
                {[['Mean', c.capability.mean], ['Sigma within (Rbar / d2)', c.capability.sigmaWithin], ['Sigma overall', c.capability.sigmaOverall], ['Cp', c.capability.cp], ['Cpk', c.capability.cpk], ['Pp', c.capability.pp], ['Ppk', c.capability.ppk], ['Readings outside specification', c.capability.readingsOutsideSpecification]].map(([k, v]) => <tr key={k}><td>{k}</td><td className="r num">{v == null ? '-' : v}</td></tr>)}
              </tbody></table>
            </Card>
          )}
          {(c.signals ?? []).length > 0 && (
            <Card title="Signals">
              <table className="tbl compact" aria-label="Signals"><thead><tr><th>Chart</th><th>Rule</th><th>Subgroup</th><th>Reading set</th><th>Meaning</th></tr></thead>
                <tbody>{c.signals.map((s, i) => <tr key={i}><td>{s.chart}</td><td>{s.rule}</td><td>{s.point}</td><td className="mono">{s.sample}</td><td>{s.text}</td></tr>)}</tbody></table>
            </Card>
          )}
        </>
      )}</Async>
    </>
  );
}

function SupplierQuality() {
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const q = useQuery(() => qm.supplierQuality(from, to), [from, to]);
  return (
    <>
      <PageHeader title="Supplier quality" subtitle="Acceptance by quantity, parts per million rejected and non-conformances per supplier. The quality score feeds the sourcing supplier scorecard." />
      <Card>
        <div className="form-grid" role="group" aria-label="Period">
          <label>From<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
          <label>To<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
        </div>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No decided goods-receipt lots with a supplier in this period.</Empty> : (
          <table className="tbl compact" aria-label="Supplier quality"><thead><tr><th>Supplier</th><th className="r">Lots</th><th className="r">Rejected</th><th className="r">PPM</th><th className="r">Acceptance %</th><th className="r">Minor / Major / Critical</th><th className="r">Open NCR</th><th className="r">Score</th><th>Tier</th></tr></thead>
            <tbody>{rows.map((r) => <tr key={r.supplier}><td className="mono">{r.supplier}</td><td className="r">{r.lots}</td><td className="r">{r.rejected}</td><td className="r">{r.ppm}</td><td className="r">{(r.acceptanceBp / 100).toFixed(2)}</td><td className="r">{r.ncrMinor} / {r.ncrMajor} / {r.ncrCritical}</td><td className="r">{r.openNcr}</td><td className="r">{(r.qualityBp / 100).toFixed(2)}</td><td>{r.tier}</td></tr>)}</tbody></table>
        )}</Async>
      </Card>
    </>
  );
}

function AuditExport() {
  const q = useQuery(() => records.lookup('qm', 'AUDITPROFILE'), []);
  const [profile, setProfile] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [run, st] = useAction();
  const [out, setOut] = useState(null);
  const download = () => {
    const url = URL.createObjectURL(new Blob([out.csv], { type: 'text/csv' }));
    const a = document.createElement('a'); a.href = url; a.download = `audit-${out.profile}.csv`; a.click(); URL.revokeObjectURL(url);
  };
  return (
    <>
      <PageHeader title="Audit export" subtitle="Exports the audit trail of the documents a profile names, runs the profile's evidence checks and seals the event list with a SHA-256 digest. Profiles are maintained under Admin, Quality configuration; the shipped ones are demo examples." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Export" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => qm.auditExport(profile, from, to), 'Export prepared.'); if (r) setOut(r); }}>
          <label>Profile *<select aria-label="Profile" value={profile} onChange={(e) => setProfile(e.target.value)}><option value="">-</option>{(q.data ?? []).map((p) => <option key={p.code} value={p.code}>{p.code} - {p.name}</option>)}</select></label>
          <label>From<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
          <label>To<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !profile}>Prepare export</button></div>
        </form>
      </Card>
      {out && (
        <>
          <Card title="Result">
            <p role="status">{out.profileName}: <strong>{out.eventCount}</strong> events, digest <span className="mono" data-testid="digest">{out.eventDigest}</span>. {out.allChecksPassed ? 'All checks passed.' : 'Some checks failed.'}</p>
            <button className="btn" onClick={download}>Download CSV</button>
            <table className="tbl compact" aria-label="Checks"><thead><tr><th>Check</th><th className="r">Examined</th><th className="r">Failed</th><th>Result</th><th>Failures</th></tr></thead>
              <tbody>{out.checks.map((c) => <tr key={c.check}><td>{c.text}</td><td className="r">{c.examined}</td><td className="r">{c.failed}</td><td>{c.passed ? 'PASS' : 'FAIL'}</td><td>{c.failures.join('; ')}</td></tr>)}</tbody></table>
          </Card>
          <Card title="Events">
            <table className="tbl compact" aria-label="Events"><thead><tr><th>At</th><th>Actor</th><th>Action</th><th>Object</th><th>Status</th></tr></thead>
              <tbody>{out.events.map((e, i) => <tr key={i}><td className="mono">{e.at}</td><td>{e.actor}</td><td>{e.action}</td><td className="mono">{e.objectId}</td><td>{e.statusBefore ?? ''} {e.statusAfter ? `> ${e.statusAfter}` : ''}</td></tr>)}</tbody></table>
          </Card>
        </>
      )}
    </>
  );
}

function CertExtras({ doc }) {
  const [run, st] = useAction();
  const [seal, setSeal] = useState('');
  const [res, setRes] = useState(null);
  const pq = useQuery(() => qm.certPrint(doc.number), [doc.number, doc.version]);
  return (
    <>
      <Card title="Download"><CertPdfButton number={doc.number} /></Card>
      <Card title="Certificate content">
        <Async q={pq}>{(p) => (
          <>
            <p role="status">{p.certType === 'MTC' ? 'Material test certificate' : 'Certificate of conformance'} for <strong>{p.material}</strong>, lot {p.lot}, quantity {p.quantity}. Decision {p.decision}. Standard {p.standard ?? '-'}. Seal <span className="mono" data-testid="seal">{p.seal}</span></p>
            <table className="tbl compact" aria-label="Certified characteristics"><thead><tr><th>Characteristic</th><th>Lower</th><th>Upper</th>{p.certType === 'MTC' && <th>Measured</th>}<th>Verdict</th></tr></thead>
              <tbody>{p.rows.map((r, i) => <tr key={i}><td>{r.characteristic}</td><td>{r.lower ?? ''}</td><td>{r.upper ?? ''}</td>{p.certType === 'MTC' && <td>{r.measured ?? ''}</td>}<td>{r.verdict}</td></tr>)}</tbody></table>
          </>
        )}</Async>
      </Card>
      <Card title="Verify">
        <Feedback state={st} />
        <div className="form-grid">
          <label>Seal from a printed copy (optional)<input aria-label="Presented seal" value={seal} onChange={(e) => setSeal(e.target.value)} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => qm.certVerify(doc.number, seal)); if (r) setRes(r); }}>Verify certificate</button></div>
        </div>
        {res && (
          <>
            <p role="status" data-testid="verdict"><strong>{res.valid ? 'VALID' : 'NOT VALID'}</strong></p>
            <table className="tbl compact" aria-label="Verification checks"><tbody>{res.checks.map((c) => <tr key={c.name}><td>{c.name}</td><td>{c.ok ? 'OK' : 'FAILED'}</td><td>{c.detail}</td></tr>)}</tbody></table>
          </>
        )}
      </Card>
    </>
  );
}

function IssueCertificate({ lot }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  if (!can('qm.cert.create') || !['ACCEPTED', 'ACCEPTED_DEVIATION'].includes(lot.status)) return null;
  const issue = async (certType) => { const r = await run(() => docs(BASES.qm).create('CERT', { header: { certType, lot: lot.number }, lines: [] }), 'Certificate issued.'); if (r) nav(`${R}/cert/${r.number}`); };
  return (
    <Card title="Certificates">
      <Feedback state={st} />
      <button className="btn" disabled={st.busy} onClick={() => issue('COC')}>Issue certificate of conformance</button>{' '}
      <button className="btn" disabled={st.busy} onClick={() => issue('MTC')}>Issue material test certificate</button>
    </Card>
  );
}

function ReceiptLot() {
  const nav = useNavigate();
  const [run, st] = useAction();
  const [receipt, setReceipt] = useState('');
  return (
    <>
      <PageHeader title="Inspect a goods receipt" subtitle="Opens an inspection lot for a posted goods receipt when the received material has an active goods-receipt inspection plan." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Lot from receipt" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => qm.lotFromReceipt(receipt), 'Inspection lot created.'); if (r) nav(`${R}/insplot/${r.number}`); }}>
          <label>Goods receipt number *<input value={receipt} onChange={(e) => setReceipt(e.target.value)} placeholder="GRN-0000001" /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !receipt}>Create inspection lot</button></div>
        </form>
      </Card>
    </>
  );
}

function CalibrationSchedule() {
  const q = useQuery(() => qm.calibrationSchedule(), []);
  return (
    <>
      <PageHeader title="Calibration schedule" subtitle="Instruments from the asset register. An out-of-tolerance finding flags every lot that used the instrument since its last good calibration." />
      <Card>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No instruments registered.</Empty> : (
          <table className="tbl compact" aria-label="Calibration schedule"><thead><tr><th>Instrument</th><th>Name</th><th>State</th><th>Next due</th><th>Last result</th></tr></thead>
            <tbody>{rows.map((i) => <tr key={i.equipment}><td className="mono">{i.equipment}</td><td>{i.name}</td><td>{i.state}</td><td>{i.nextDue ?? '-'}</td><td>{i.lastResult ?? '-'}</td></tr>)}</tbody></table>
        )}</Async>
      </Card>
    </>
  );
}

function WarrantyClusters() {
  const [material, setMaterial] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const q = useQuery(() => qm.warrantyClusters({ material, from, to }), [material, from, to]);
  return (
    <>
      <PageHeader title="Defect clusters" subtitle="Warranty and defect-liability claims grouped by the similarity of their defect descriptions. The grouping provider is configuration; the built-in one is lexical, not a language model." />
      <Card><div className="form-grid" role="group" aria-label="Filter">
        <label>Material<input value={material} onChange={(e) => setMaterial(e.target.value)} /></label>
        <label>Claimed from<input value={from} onChange={(e) => setFrom(e.target.value)} placeholder="YYYY-MM-DD" /></label>
        <label>Claimed to<input value={to} onChange={(e) => setTo(e.target.value)} placeholder="YYYY-MM-DD" /></label>
      </div></Card>
      <Async q={q}>{(r) => (
        <>
          <Card><p role="status">{r.claims} claim(s) analysed by provider {r.provider}: {r.clusters.length} cluster(s), {r.unclustered.length} claim(s) not in a cluster.</p></Card>
          <Card title="Clusters">
            {r.clusters.length === 0 ? <Empty>No cluster of {r.minClusterSize} or more similar claims.</Empty> : (
              <table className="tbl compact" aria-label="Clusters"><thead><tr><th>#</th><th>Theme</th><th className="r">Claims</th><th>Materials</th><th className="r">In warranty</th><th>Root causes recorded</th><th>Claims</th></tr></thead>
                <tbody>{r.clusters.map((c) => <tr key={c.cluster}><td>{c.cluster}</td><td>{c.label}</td><td className="r">{c.size}</td><td>{Object.entries(c.materials).map(([m, n]) => `${m} (${n})`).join(', ')}</td><td className="r">{c.inWarranty}</td><td>{c.rootCauses.join('; ') || '-'}</td>
                  <td>{c.claims.map((n) => <Link key={n} to={`/qm/warranty/${n}`} className="mono">{n} </Link>)}</td></tr>)}</tbody></table>
            )}
          </Card>
        </>
      )}</Async>
    </>
  );
}

function VisionSummary() {
  const [line, setLine] = useState('');
  const q = useQuery(() => qm.visionSummary(line), [line]);
  return (
    <>
      <PageHeader title="Vision inspection summary" subtitle="Camera checkpoints per production line and process step: items passed, failed or waiting for a person to decide. A checkpoint is configuration (Reference data, Vision checkpoints)." />
      <VisionStubNotice />
      <Card><div className="form-grid" role="group" aria-label="Filter"><label>Production line<input value={line} onChange={(e) => setLine(e.target.value)} /></label></div></Card>
      <Async q={q}>{(r) => (
        <Card title="Per checkpoint">
          {r.rows.length === 0 ? <Empty>No vision results yet.</Empty> : (
            <table className="tbl compact" aria-label="Vision summary"><thead><tr><th>Checkpoint</th><th>Line</th><th>Step</th><th className="r">Items</th><th className="r">Pass</th><th className="r">Fail</th><th className="r">Awaiting review</th><th className="r">Fail rate %</th></tr></thead>
              <tbody>{r.rows.map((x) => <tr key={x.checkpoint}><td className="mono">{x.checkpoint}</td><td>{x.line ?? '-'}</td><td>{x.step ?? '-'}</td><td className="r">{x.total}</td><td className="r">{x.pass}</td><td className="r">{x.fail}</td><td className="r">{x.review}</td><td className="r">{(x.failRateBp / 100).toFixed(2)}</td></tr>)}</tbody></table>
          )}
          {Object.keys(r.defectTypes).length > 0 && <p role="note">Defect types on failed items: {Object.entries(r.defectTypes).map(([t, n]) => `${t} (${n})`).join(', ')}.</p>}
        </Card>
      )}</Async>
    </>
  );
}

function LotExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  const lines = doc.data.lines ?? [];
  return (
    <>
      <Card title="Characteristics and results">
        <p role="status">Lot quantity <strong>{qty(doc.data.qtyMilli ?? 0)}</strong>, sample <strong>{qty(doc.data.sampleQtyMilli ?? 0)}</strong>. Automatic result: <strong>{doc.data.autoResult ?? 'INCOMPLETE'}</strong>.{doc.data.decision && <> Decision {doc.data.decision} by {doc.data.decisionBy}.</>}</p>
        <table className="tbl compact" aria-label="Results"><thead><tr><th>#</th><th>Characteristic</th><th>Type</th><th className="r">Lower</th><th className="r">Upper</th><th className="r">Measured</th><th>Verdict</th></tr></thead>
          <tbody>{lines.map((l) => <tr key={l.lineNo}><td>{l.lineNo}</td><td>{l.characteristic}</td><td>{l.type}</td><td className="r num">{l.lowerMilli != null ? qty(l.lowerMilli) : ''}</td><td className="r num">{l.upperMilli != null ? qty(l.upperMilli) : ''}</td><td className="r num">{l.resultMilli != null ? qty(l.resultMilli) : ''}</td><td>{l.verdict ?? ''}</td></tr>)}</tbody></table>
      </Card>
      {doc.data.origin === 'GOODS_RECEIPT' && (
        <p role="note" aria-label="Stock status">Goods receipt {doc.data.reference}. Where the receipt put its stock in quality inspection, the usage decision releases it to the receiving storage location (accept, accept with deviation) or blocks it (reject).</p>
      )}
      {(doc.data.sampleNote || doc.data.dynLevel || doc.data.acceptNumber != null) && (
        <p role="note" aria-label="Sampling">{doc.data.dynLevel ? `Inspection level ${doc.data.dynLevel}${doc.data.dynScoreBp != null ? ` (supplier score ${(doc.data.dynScoreBp / 100).toFixed(2)} %)` : ''}. ` : ''}{doc.data.acceptNumber != null ? `Accept at most ${doc.data.acceptNumber} defective, reject at ${doc.data.rejectNumber}. ` : ''}{doc.data.defectiveUnits != null ? `Defective units found: ${doc.data.defectiveUnits}. ` : ''}{doc.data.sampleNote ?? ''}</p>
      )}
      {can('qm.insplot.record') && ['CREATED', 'IN_INSPECTION'].includes(doc.status) && <p><Link className="btn" to={`${R}/results/${doc.number}`}>Enter all results</Link></p>}
      {doc.data.calibrationAlert && <p role="alert" aria-label="Calibration alert">Calibration alert: {doc.data.calibrationAlert}</p>}
      <IssueCertificate lot={doc} />
      {can('qm.flow.create') && ['REJECTED', 'ACCEPTED_DEVIATION'].includes(doc.status) && (
        <Card title="Non-conformance">
          <Feedback state={st} />
          <button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => qm.ncrFromLot(doc.number), 'Report created.'); if (r) nav(`${R}/ncr/${r.number}`); }}>Raise non-conformance report</button>
        </Card>
      )}
    </>
  );
}

function CapaDue() {
  const [run, st] = useAction();
  const [n, setN] = useState(0);
  const q = useQuery(() => qm.capaDue(), [n]);
  return (
    <>
      <PageHeader title="Corrective and preventive actions" subtitle="Actions of non-conformance reports that are due within the reminder window or overdue. Reminders are queued once per action and kind for the notification adapter; nothing is e-mailed from here." />
      <Card>
        <button className="btn" disabled={st.busy} onClick={async () => { const r = await run(() => qm.capaRemind(), 'Reminders queued.'); if (r) setN((x) => x + 1); }}>Queue reminders now</button>
        <Feedback state={st} />
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No action is due or overdue.</Empty> : (
          <table className="tbl compact" aria-label="CAPA due"><thead><tr><th>Report</th><th>Action</th><th>Owner</th><th>Due</th><th>State</th></tr></thead>
            <tbody>{rows.map((r) => <tr key={r.ncr}><td><Link className="mono" to={`/qm/ncr/${r.ncr}`}>{r.ncr}</Link></td><td>{r.action}</td><td>{r.owner}</td><td>{r.dueDate}</td><td>{r.state} ({r.daysLeft} days)</td></tr>)}</tbody></table>
        )}</Async>
      </Card>
    </>
  );
}

function NcrExtras({ doc }) {
  const [run, st] = useAction();
  const [msg, setMsg] = useState('');
  const [notices, setNotices] = useState(doc.data.supplierNotices ?? []);
  if (!doc.data.supplier) return null;
  return (
    <Card title="Notice to the supplier">
      {notices.length === 0 ? <p>No notice sent yet.</p> : <table className="tbl compact" aria-label="Supplier notices"><thead><tr><th>When</th><th>By</th><th>Notice</th><th>Delivery</th></tr></thead><tbody>{notices.map((x, i) => <tr key={i}><td>{x.at}</td><td>{x.by}</td><td>{x.message}</td><td>{x.delivery}</td></tr>)}</tbody></table>}
      {doc.status !== 'CLOSED' && (
        <div className="form-grid">
          <label>Notice<textarea aria-label="Notice to the supplier" value={msg} onChange={(e) => setMsg(e.target.value)} /></label>
          <button className="btn" disabled={st.busy} onClick={async () => { const r = await run(() => qm.notifySupplier(doc.number, msg), 'Notice recorded and queued for delivery.'); if (r) { setNotices(r.data.supplierNotices ?? []); setMsg(''); } }}>Notify supplier</button>
        </div>
      )}
      <Feedback state={st} />
    </Card>
  );
}

function WarrantyExtras({ doc }) {
  const { can } = useAuth();
  const q = useQuery(() => (can('qm.warranty.analyse') ? qm.rootCauseSuggestion(doc.number) : Promise.resolve(null)), [doc.number]);
  return (
    <Async q={q}>{(r) => !r ? null : (
      <Card title="Root-cause suggestion">
        <p className="muted small">{r.note} Provider {r.provider} (a lexical grouping, not a language model).</p>
        {r.suggestions.length > 0 && <table className="tbl compact" aria-label="Root-cause suggestions"><thead><tr><th>Root cause on similar claims</th><th className="r">Claims</th><th>Which</th></tr></thead>
          <tbody>{r.suggestions.map((x) => <tr key={x.rootCause}><td>{x.rootCause}</td><td className="r">{x.count}</td><td className="mono">{x.claims.join(', ')}</td></tr>)}</tbody></table>}
      </Card>
    )}</Async>
  );
}

const extras = (doc, type) => (type.kind === 'WARRANTY' ? <WarrantyExtras doc={doc} /> : type.kind === 'NCR' ? <><NcrExtras doc={doc} /><ClaimCard ncr={doc} /></> : type.kind === 'INSPLOT' ? <LotExtras doc={doc} /> : type.kind === 'CERT' ? <CertExtras doc={doc} /> : null);

export default function QmApp() {
  return (
    <RequireAuth permission="qm.module.access">
      <Routes>
        <Route element={<ModuleShell title="Quality Management (QM)" tag="Inspection plans, lots, usage decision, non-conformance" module="qm" nav={NAV} />}>
          <Route index element={<Navigate to="overview" replace />} />
          <Route path="overview" element={<Overview />} />
          <Route path="dashboard" element={<QmDashboard />} />
          <Route path="worklist" element={<QmWorklist />} />
          <Route path="results/:lot" element={<QmResultsEntry />} />
          <Route path="warranty-analysis" element={<QmWarrantyAnalysis />} />
          <Route path="receipt" element={<ReceiptLot />} />
          <Route path="capa" element={<CapaDue />} />
          <Route path="calibration" element={<CalibrationSchedule />} />
          <Route path="warranty-clusters" element={<WarrantyClusters />} />
          <Route path="vision" element={<VisionSummary />} />
          <Route path="spc" element={<SpcOverview />} />
          <Route path="spc/:parameter" element={<SpcChart />} />
          <Route path="supplier-quality" element={<SupplierQuality />} />
          <Route path="audit-export" element={<AuditExport />} />
          <Route path="defect-pareto" element={<QmDefectPareto />} />
          <Route path="characteristic-history" element={<QmCharHistory />} />
          <Route path="batch-status" element={<QmBatchStatus />} />
          <Route path="mastchar-where-used" element={<QmMastcharWhereUsed />} />
          <Route path=":kind" element={<DocList module="qm" route={R} />} />
          <Route path=":kind/new" element={<DocForm module="qm" route={R} />} />
          <Route path=":kind/:number" element={<DocDetail module="qm" route={R} extras={extras} />} />
          <Route path=":kind/:number/edit" element={<DocForm module="qm" route={R} />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
