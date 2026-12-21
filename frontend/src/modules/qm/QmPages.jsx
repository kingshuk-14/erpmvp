import { useMemo, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { Async, Card, Empty, PageHeader, TileGrid } from '../../components/ui.jsx';
import { KpiTile } from '../../components/Kpi.jsx';
import BarChart from '../../charts/BarChart.jsx';
import LineChart from '../../charts/LineChart.jsx';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { BASES, docs, qm } from '../../docs/docApi.js';
import { downloadPdf } from '../../docs/pdfDownload.js';

const CLAIM_TYPES = ['RETURN_TO_VENDOR', 'CREDIT_NOTE', 'REPLACEMENT', 'REWORK_AT_SUPPLIER'];
const pct = (bp) => `${(Number(bp ?? 0) / 100).toFixed(2)} %`;
const milli = (v) => (Number(v ?? 0) / 1000).toLocaleString(undefined, { maximumFractionDigits: 3 });

/** Quality dashboard: KPIs, rejection by material, monthly trend, supplier PPM, NCR ageing, SPC signals. All figures come from the server. */
export function QmDashboard() {
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const q = useQuery(() => qm.dashboard(from, to), [from, to]);
  return (
    <>
      <PageHeader title="Quality dashboard" subtitle="Decided lots, rejection, supplier PPM, open reports and signals. Accepted with deviation counts as accepted. Figures are counted from the records; nothing is estimated." />
      <Card>
        <div className="form-grid" role="group" aria-label="Period">
          <label>From<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
          <label>To<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
        </div>
      </Card>
      <Async q={q}>{(d) => {
        const k = d.kpi;
        return (
          <>
            <TileGrid kind="stat" role="group" aria-label="Key figures">
              <KpiTile label="Lot rejection" value={pct(k.lotRejectionBp)} hint={`${k.lotsRejected} of ${k.lotsDecided} decided lots`} good="down" />
              <KpiTile label="Receipt PPM" value={k.ppm} hint="rejected quantity per million received" good="down" />
              <KpiTile label="Open non-conformances" value={k.openNcr} to="/qm/ncr" good="down" />
              <KpiTile label="CAPA overdue" value={k.capaOverdue} hint={`${k.capaDue} due`} to="/qm/capa" good="down" tone={k.capaOverdue > 0 ? 'error' : undefined} />
              <KpiTile label="Instruments overdue" value={k.calibrationOverdue} hint={`${k.calibrationLockedOut} locked out, ${k.calibrationDueSoon} due soon`} to="/qm/calibration" good="down" />
              <KpiTile label="SPC signals" value={k.spcSignals} to="/qm/spc" good="down" />
              <KpiTile label="Open supplier claims" value={k.openSupplierClaims} to="/qm/supclaim" good="down" />
              <KpiTile label="Skipped receipts" value={k.skippedReceipts} hint="skip-lot rule" />
            </TileGrid>
            <Card title="Rejection by material">
              <BarChart title="Rejection rate by material (percent)" kind="pct" orientation="horizontal"
                labels={d.rejectionByMaterial.map((r) => r.material)} series={[{ key: 'rej', label: 'Rejection %', values: d.rejectionByMaterial.map((r) => r.rejectionBp / 100) }]} />
            </Card>
            <Card title="Monthly trend">
              <LineChart title="Lot rejection per month (percent)" kind="pct" labels={d.trend.map((t) => t.month)} series={[{ key: 'rej', label: 'Rejection %', values: d.trend.map((t) => t.rejectionBp / 100) }]} yMin={0} />
            </Card>
            <Card title="Supplier PPM">
              <BarChart title="PPM by supplier" labels={d.suppliers.map((s) => s.supplier)} series={[{ key: 'ppm', label: 'PPM', values: d.suppliers.map((s) => s.ppm) }]} orientation="horizontal" emptyText="No decided goods-receipt lots with a supplier in this period." />
            </Card>
            <Card title="Open non-conformance reports by age">
              <BarChart title="Open reports by age" labels={d.ncrAgeing.map((a) => a.bucket)} series={[{ key: 'n', label: 'Reports', values: d.ncrAgeing.map((a) => a.count) }]} />
            </Card>
            <Card title="SPC signals">
              {d.spc.length === 0 ? <Empty>No SPC parameter shows a signal.</Empty> : (
                <table className="tbl compact" aria-label="SPC signals"><thead><tr><th>Parameter</th><th>Chart</th><th className="r">Signals</th></tr></thead>
                  <tbody>{d.spc.map((r) => <tr key={r.parameter}><td><Link className="mono" to={`/qm/spc/${r.parameter}`}>{r.parameter}</Link></td><td>{r.chartStatus}</td><td className="r">{r.signals}</td></tr>)}</tbody></table>
              )}
            </Card>
          </>
        );
      }}</Async>
    </>
  );
}

function Section({ title, rows, empty, cols, to }) {
  return (
    <Card title={`${title} (${rows.length})`}>
      {rows.length === 0 ? <Empty>{empty}</Empty> : (
        <table className="tbl compact" aria-label={title}><thead><tr>{cols.map(([, h]) => <th key={h}>{h}</th>)}</tr></thead>
          <tbody>{rows.map((r, i) => <tr key={i}>{cols.map(([k], j) => <td key={k}>{j === 0 && to ? <Link className="mono" to={to(r)}>{r[k]}</Link> : String(r[k] ?? '')}</td>)}</tr>)}</tbody></table>
      )}
    </Card>
  );
}

/** What the quality department has to do now. */
export function QmWorklist() {
  const { can } = useAuth();
  const q = useQuery(() => qm.worklist(), []);
  return (
    <>
      <PageHeader title="Quality worklist" subtitle="Lots waiting for results, lots waiting for a usage decision, actions due, instruments to calibrate, supplier claims and open reports." />
      <Async q={q}>{(w) => (
        <>
          <Card title={`Lots to inspect (${w.lotsToInspect.length})`}>
            {w.lotsToInspect.length === 0 ? <Empty>No lot is waiting for results.</Empty> : (
              <table className="tbl compact" aria-label="Lots to inspect"><thead><tr><th>Lot</th><th>Material</th><th>Origin</th><th className="r">Sample</th><th className="r">Missing</th><th>Opened</th><th /></tr></thead>
                <tbody>{w.lotsToInspect.map((l) => <tr key={l.lot}><td><Link className="mono" to={`/qm/insplot/${l.lot}`}>{l.lot}</Link></td><td className="mono">{l.material}</td><td>{l.origin}</td><td className="r">{milli(l.sampleQtyMilli)}</td><td className="r">{l.missing} of {l.characteristics}</td><td>{l.openedOn}</td>
                  <td>{can('qm.insplot.record') && <Link className="btn" to={`/qm/results/${l.lot}`}>Enter results</Link>}</td></tr>)}</tbody></table>
            )}
          </Card>
          <Section title="Lots to decide" rows={w.lotsToDecide} empty="No lot is waiting for a usage decision." to={(r) => `/qm/insplot/${r.lot}`}
            cols={[['lot', 'Lot'], ['material', 'Material'], ['autoResult', 'Automatic result'], ['openedOn', 'Opened']]} />
          <Section title="Actions due" rows={w.capa} empty="No action is due or overdue." to={(r) => `/qm/ncr/${r.ncr}`}
            cols={[['ncr', 'Report'], ['action', 'Action'], ['owner', 'Owner'], ['dueDate', 'Due'], ['state', 'State']]} />
          <Section title="Instruments" rows={w.instruments} empty="No instrument needs attention." to={(r) => `/qm/calibration`}
            cols={[['equipment', 'Instrument'], ['name', 'Name'], ['state', 'State'], ['nextDue', 'Next due']]} />
          <Section title="Supplier claims" rows={w.supplierClaims} empty="No open supplier claim." to={(r) => `/qm/supclaim/${r.claim}`}
            cols={[['claim', 'Claim'], ['ncr', 'Report'], ['supplier', 'Supplier'], ['status', 'Status'], ['claimType', 'Type']]} />
          <Section title="Open reports" rows={w.openNcr} empty="No open non-conformance report." to={(r) => `/qm/ncr/${r.ncr}`}
            cols={[['ncr', 'Report'], ['title', 'Title'], ['severity', 'Severity'], ['status', 'Status'], ['ageDays', 'Age (days)']]} />
        </>
      )}</Async>
    </>
  );
}

/** Inspector sheet: every characteristic of a lot on one page, live verdict preview, one save (one transaction on the server). */
export function QmResultsEntry() {
  const { lot } = useParams();
  const nav = useNavigate();
  const [run, st] = useAction();
  const q = useQuery(() => docs(BASES.qm).get('INSPLOT', lot), [lot]);
  const eq = useQuery(() => qm.calibrationSchedule(), []);
  const [vals, setVals] = useState({});
  const [defective, setDefective] = useState('');
  const set = (n, k, v) => setVals((s) => ({ ...s, [n]: { ...(s[n] ?? {}), [k]: v } }));
  return (
    <Async q={q}>{(doc) => {
      const lines = (doc.data.lines ?? []).filter((l) => l.verdict == null);
      const hasAc = doc.data.acceptNumber != null;
      const preview = (l) => {
        const v = vals[l.lineNo] ?? {};
        if (l.type !== 'QUANTITATIVE') return v.verdict ?? '';
        if (v.value === undefined || v.value === '') return '';
        const x = Number(v.value) * 1000;
        if (Number.isNaN(x)) return 'Not a number';
        return (l.lowerMilli != null && x < l.lowerMilli) || (l.upperMilli != null && x > l.upperMilli) ? 'FAIL' : 'PASS';
      };
      const save = async () => {
        const results = lines.map((l) => ({ l, v: vals[l.lineNo] ?? {} })).filter(({ l, v }) => (l.type === 'QUANTITATIVE' ? v.value : v.verdict))
          .map(({ l, v }, i, arr) => ({ line: l.lineNo, value: l.type === 'QUANTITATIVE' ? v.value : undefined, verdict: l.type === 'QUANTITATIVE' ? undefined : v.verdict, note: v.note || undefined, instrument: v.instrument || undefined,
            defectiveUnits: hasAc && i === arr.length - 1 && defective !== '' ? Number(defective) : undefined }));
        const r = await run(() => qm.recordResults(lot, results), 'Results saved.');
        if (r) nav(`/qm/insplot/${lot}`);
      };
      return (
        <>
          <PageHeader title={`Enter results for ${lot}`} subtitle={`${doc.data.material}, sample ${milli(doc.data.sampleQtyMilli)}.${doc.data.sampleNote ? ` ${doc.data.sampleNote}` : ''} All entries are saved together; one refused entry saves none.`} />
          <Feedback state={st} />
          <Card>
            {lines.length === 0 ? <Empty>Every characteristic has a result.</Empty> : (
              <form aria-label="Results" onSubmit={(e) => { e.preventDefault(); save(); }}>
                <table className="tbl compact" aria-label="Results entry"><thead><tr><th>Characteristic</th><th className="r">Lower</th><th className="r">Upper</th><th>Result</th><th>Instrument</th><th>Preview</th></tr></thead>
                  <tbody>{lines.map((l) => (
                    <tr key={l.lineNo}><td>{l.characteristic}</td><td className="r num">{l.lowerMilli != null ? milli(l.lowerMilli) : ''}</td><td className="r num">{l.upperMilli != null ? milli(l.upperMilli) : ''}</td>
                      <td>{l.type === 'QUANTITATIVE'
                        ? <input aria-label={`Value for ${l.characteristic}`} inputMode="decimal" value={vals[l.lineNo]?.value ?? ''} onChange={(e) => set(l.lineNo, 'value', e.target.value)} />
                        : <select aria-label={`Verdict for ${l.characteristic}`} value={vals[l.lineNo]?.verdict ?? ''} onChange={(e) => set(l.lineNo, 'verdict', e.target.value)}><option value="">-</option><option value="PASS">PASS</option><option value="FAIL">FAIL</option></select>}</td>
                      <td><select aria-label={`Instrument for ${l.characteristic}`} value={vals[l.lineNo]?.instrument ?? ''} onChange={(e) => set(l.lineNo, 'instrument', e.target.value)}><option value="">-</option>{(eq.data ?? []).map((i) => <option key={i.equipment} value={i.equipment}>{i.equipment} ({i.state})</option>)}</select></td>
                      <td aria-live="polite">{preview(l)}</td></tr>
                  ))}</tbody></table>
                {hasAc && <div className="form-grid"><label>Defective units in the sample (accept at most {doc.data.acceptNumber}, reject at {doc.data.rejectNumber})<input aria-label="Defective units" inputMode="numeric" value={defective} onChange={(e) => setDefective(e.target.value)} /></label></div>}
                <button className="btn primary" disabled={st.busy}>Save results</button>{' '}
                <Link className="btn" to={`/qm/insplot/${lot}`}>Back to the lot</Link>
              </form>
            )}
          </Card>
        </>
      );
    }}</Async>
  );
}

/** Pareto of failure modes and monthly claims and cost per currency. */
export function QmWarrantyAnalysis() {
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const q = useQuery(() => qm.warrantyAnalysis({ from, to }), [from, to]);
  return (
    <>
      <PageHeader title="Warranty analysis" subtitle="Pareto of failure modes and claims per month, counted from the recorded claims. Costs are the remedy costs entered on the claims, not an accrual." />
      <Card><div className="form-grid" role="group" aria-label="Period">
        <label>From<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
        <label>To<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
      </div></Card>
      <Async q={q}>{(a) => (
        <>
          <p role="status">{a.claims} claims, {a.inWarranty} in warranty, {a.outOfWarranty} out of warranty. Grouping: {a.provider}. <span className="muted small">{a.note}</span></p>
          <Card title="Failure modes">
            <BarChart title="Claims by failure mode" labels={a.pareto.map((p) => p.mode)} series={[{ key: 'n', label: 'Claims', values: a.pareto.map((p) => p.count) }]} />
            {a.pareto.length > 0 && <table className="tbl compact" aria-label="Pareto"><thead><tr><th>Failure mode</th><th className="r">Claims</th><th className="r">Share</th><th className="r">Cumulative</th></tr></thead>
              <tbody>{a.pareto.map((p) => <tr key={p.mode}><td>{p.mode}</td><td className="r">{p.count}</td><td className="r">{pct(p.shareBp)}</td><td className="r">{pct(p.cumulativeBp)}</td></tr>)}</tbody></table>}
          </Card>
          <Card title="Claims per month">
            <LineChart title="Claims per month" labels={a.monthly.map((m) => m.month)} series={[{ key: 'n', label: 'Claims', values: a.monthly.map((m) => m.claims) }]} yMin={0} />
          </Card>
        </>
      )}</Async>
    </>
  );
}

/** NCR card: draft supplier claims from the report. Records only; no stock or posting (approval A-923). */
export function ClaimCard({ ncr }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  const [f, setF] = useState({ claimType: '', reason: '', claimAmount: '', currency: '' });
  if (!ncr.data.supplier || !can('qm.flow.create')) return null;
  const set = (k) => (e) => setF((s) => ({ ...s, [k]: e.target.value }));
  const create = async () => {
    const body = Object.fromEntries(Object.entries(f).filter(([, v]) => v !== ''));
    const r = await run(() => qm.claimFromNcr(ncr.number, body), 'Draft claim created.');
    if (r) nav(`/qm/supclaim/${r.number}`);
  };
  return (
    <Card title="Supplier claim">
      <p className="muted small">Creates a draft claim against {ncr.data.supplier}. It records the claim only: no stock is returned and no credit note is posted.</p>
      <Feedback state={st} />
      <div className="form-grid">
        <label>Claim type *<select aria-label="Claim type" value={f.claimType} onChange={set('claimType')}><option value="">-</option>{CLAIM_TYPES.map((t) => <option key={t} value={t}>{t}</option>)}</select></label>
        <label>Reason<input aria-label="Claim reason" value={f.reason} onChange={set('reason')} /></label>
        <label>Amount<input aria-label="Claim amount" inputMode="decimal" value={f.claimAmount} onChange={set('claimAmount')} /></label>
        <label>Currency<input aria-label="Claim currency" maxLength={3} value={f.currency} onChange={set('currency')} /></label>
        <div className="self-end"><button className="btn" disabled={st.busy || !f.claimType} onClick={create}>Create draft claim</button></div>
      </div>
    </Card>
  );
}

/** Certificate PDF download. */
export function CertPdfButton({ number }) {
  const [run, st] = useAction();
  return (
    <>
      <Feedback state={st} />
      <button className="btn" disabled={st.busy} onClick={async () => { const r = await run(() => qm.certPdf(number)); if (r) downloadPdf(r); }}>Download PDF</button>
      <p className="muted small">The PDF carries the certificate seal. It is not an electronic signature.</p>
    </>
  );
}

/** Honest notice for the stub vision provider (A-30). */
export const VisionStubNotice = () => <p role="note" className="muted small" aria-label="Vision provider notice">Vision results come from the stand-in provider. No camera or vision service is connected; results are entered or imported, not produced by image analysis.</p>;
