import { useEffect, useState } from 'react';
import { Badge, Card, Empty, PageHeader } from '../components/ui.jsx';
import { migrationRecon } from '../docs/docApi.js';
import { useAuth } from '../platform/Auth.jsx';
import { Feedback, useAction } from './common.jsx';
import { download } from './migrationLogic.js';
import { STATUS_TONE, minorToText, noteOk, signOffState, summaryLine, visibleRows } from './reconLogic.js';

const KINDS = [['trial-balance', 'Legacy trial balance (required)', 'tb'], ['control-totals', 'AR / AP control totals (optional)', 'controls'], ['asset-register', 'Legacy asset register (optional)', 'assets']];

export default function MigrationRecon() {
  const { me, can } = useAuth();
  const [company, setCompany] = useState('');
  const [cutOver, setCutOver] = useState('');
  const [files, setFiles] = useState({ tb: '', controls: '', assets: '' });
  const [runs, setRuns] = useState([]);
  const [current, setCurrent] = useState(null);
  const [onlyDiff, setOnlyDiff] = useState(true);
  const [note, setNote] = useState('');
  const [run, st] = useAction();

  const refresh = async () => { try { setRuns(await migrationRecon.runs({ limit: 30 })); } catch { /* the list stays as it was */ } };
  useEffect(() => { refresh(); }, []);

  const pick = (key) => async (e) => { const f = e.target.files?.[0]; if (f) { const t = await f.text(); setFiles((p) => ({ ...p, [key]: t })); } };
  const template = async (kind) => { const f = await run(() => migrationRecon.template(kind, true), 'Template downloaded.'); if (f) download(f.filename, f.csv); };
  const start = async () => {
    const r = await run(() => migrationRecon.run({ companyCode: company.trim(), cutOverDate: cutOver.trim(), trialBalanceCsv: files.tb, controlTotalsCsv: files.controls || null, assetRegisterCsv: files.assets || null }),
      'Reconciliation recorded. Nothing in the ledger was changed.');
    if (r) { setCurrent(r); setNote(''); refresh(); }
  };
  const open = async (id) => { const r = await run(() => migrationRecon.get(id), ''); if (r) { setCurrent(r); setNote(''); } };
  const file = async (what) => { const f = await run(() => migrationRecon.download(current.id, what), ''); if (f) download(f.filename, f.csv); };
  const sign = async () => {
    const r = await run(() => migrationRecon.signOff(current.id, { reportHash: current.reportHash, note }), 'Signed off.');
    if (r) { setCurrent(r); refresh(); }
  };

  const rep = current?.report ?? {};
  const mu = rep.minorUnits ?? 2;
  const money = (v) => minorToText(v, mu);
  const so = signOffState(current, me?.username, can('fi.migration_recon.signoff'));

  return (
    <>
      <PageHeader title="Migration reconciliation" subtitle="After loading opening balances and open items, compare the legacy figures with the new ledger and record the controller's sign-off. Running a reconciliation writes nothing to the ledger." />
      <Feedback state={st} />
      {can('fi.migration_recon.run') && (
        <Card title="1. Run a reconciliation">
          <div className="form-grid">
            <label>Company code<input value={company} onChange={(e) => setCompany(e.target.value)} aria-label="Company code" /></label>
            <label>Cut-over date<input value={cutOver} onChange={(e) => setCutOver(e.target.value)} placeholder="YYYY-MM-DD" aria-label="Cut-over date" /></label>
            {KINDS.map(([kind, label, key]) => (
              <div key={kind} className="span2">
                <label>{label}<textarea rows={4} className="mono" value={files[key]} onChange={(e) => setFiles({ ...files, [key]: e.target.value })} aria-label={label} /></label>
                <div className="actions">
                  <input type="file" accept=".csv,text/csv,text/plain" onChange={pick(key)} aria-label={`File for ${label}`} />
                  <button className="btn small" onClick={() => template(kind)}>Template for {kind}</button>
                </div>
              </div>
            ))}
          </div>
          <div className="actions"><button className="btn primary" disabled={st.busy || !company.trim() || !cutOver.trim() || !files.tb.trim()} onClick={start}>Run reconciliation</button></div>
        </Card>
      )}

      {current && (
        <Card title={`2. Result: run ${current.id} for company ${current.companyCode}, cut-over ${current.cutOverDate}`} right={<Badge tone={STATUS_TONE[current.status] ?? 'gray'}>{current.status}</Badge>}>
          <p aria-label="Run summary">{summaryLine(current)} <span className="muted small">Run by {current.createdBy}. Report hash <span className="mono">{current.reportHash.slice(0, 12)}</span>{current.hashValid ? '' : ' (DOES NOT MATCH)'}.</span></p>
          <p className="muted small">{rep.basis}</p>
          <label><input type="checkbox" checked={onlyDiff} onChange={(e) => setOnlyDiff(e.target.checked)} aria-label="Only differences" /> Show only the lines that differ</label>

          <h3>Trial balance by account (legacy against ledger)</h3>
          {rep.trialBalance && (
            <>
              <p className="muted small">Legacy debit {money(rep.trialBalance.legacyDebit)} · credit {money(rep.trialBalance.legacyCredit)} · {rep.trialBalance.legacyBalanced ? 'balanced' : 'NOT balanced'} · {rep.trialBalance.accounts} accounts</p>
              {visibleRows(rep.trialBalance.rows, onlyDiff).length === 0 ? <Empty>Every account agrees.</Empty> : (
                <table className="tbl compact" aria-label="Trial balance differences">
                  <thead><tr><th>Account</th><th>Legacy accounts</th><th className="num">Legacy (debit minus credit)</th><th className="num">Ledger</th><th className="num">Difference</th><th>Status</th></tr></thead>
                  <tbody>{visibleRows(rep.trialBalance.rows, onlyDiff).map((r) => (
                    <tr key={r.account}><td>{r.account} {r.name}</td><td>{(r.legacyAccounts ?? []).join(', ')}</td><td className="num">{money(r.legacyNet)}</td><td className="num">{money(r.ledgerNet)}</td><td className="num">{money(r.difference)}</td>
                      <td><Badge tone={r.status === 'OK' ? 'green' : 'red'}>{r.status}</Badge></td></tr>))}</tbody>
                </table>
              )}
            </>
          )}

          <h3>Receivables and payables: legacy, ledger and sub-ledger</h3>
          <table className="tbl compact" aria-label="Control totals">
            <thead><tr><th>Kind</th><th className="num">Legacy total</th><th>Source</th><th className="num">Ledger control accounts</th><th className="num">Sub-ledger open items</th><th className="num">Ledger minus legacy</th><th className="num">Ledger minus sub-ledger</th><th>Status</th></tr></thead>
            <tbody>{(rep.controls ?? []).map((c) => (
              <tr key={c.kind}><td>{c.kind}</td><td className="num">{money(c.legacyTotal)}</td><td>{c.legacySource === 'CONTROL_FILE' ? 'control file' : 'trial balance'}</td><td className="num">{money(c.ledgerTotal)}</td><td className="num">{money(c.subledgerOpenItems)} ({c.openItemCount})</td>
                <td className="num">{money(c.ledgerMinusLegacy)}</td><td className="num">{money(c.ledgerMinusSubledger)}</td><td><Badge tone={c.status === 'OK' ? 'green' : 'red'}>{c.status}</Badge></td></tr>))}</tbody>
          </table>

          <h3>Fixed assets: legacy register against the ledger</h3>
          {rep.assets?.supplied ? (
            <>
              <p className="muted small">{rep.assets.assetCount} assets read · cost {money(rep.assets.legacyCost)} · accumulated depreciation {money(rep.assets.legacyAccumulatedDepreciation)} · written-down value {money(rep.assets.legacyWdv)}. {rep.assets.register?.note}</p>
              {visibleRows(rep.assets.rows, onlyDiff).length === 0 ? <Empty>Every asset account agrees.</Empty> : (
                <table className="tbl compact" aria-label="Asset account differences">
                  <thead><tr><th>Account</th><th className="num">Legacy register</th><th className="num">Ledger</th><th className="num">Difference</th><th>Status</th></tr></thead>
                  <tbody>{visibleRows(rep.assets.rows, onlyDiff).map((r) => (
                    <tr key={r.account}><td>{r.account} {r.name}</td><td className="num">{money(r.legacyNet)}</td><td className="num">{money(r.ledgerNet)}</td><td className="num">{money(r.difference)}</td><td><Badge tone={r.status === 'OK' ? 'green' : 'red'}>{r.status}</Badge></td></tr>))}</tbody>
                </table>
              )}
            </>
          ) : <Empty>No asset register was supplied.</Empty>}

          <h3>Rejected rows</h3>
          {(rep.rejects ?? []).length === 0 ? <Empty>No row was rejected.</Empty> : (
            <table className="tbl compact" aria-label="Rejected rows">
              <thead><tr><th>File</th><th>Row</th><th>Reason</th><th>Values</th></tr></thead>
              <tbody>{rep.rejects.map((r, i) => <tr key={i}><td>{r.section}</td><td>{r.row}</td><td>{r.reason}</td><td className="mono small">{r.values}</td></tr>)}</tbody>
            </table>
          )}
          <div className="actions">
            <button className="btn" onClick={() => file('differences')}>Download differences</button>
            <button className="btn" onClick={() => file('rejects')}>Download reject file</button>
          </div>

          <h3>Controller sign-off</h3>
          {current.status === 'SIGNED_OFF' && <p aria-label="Sign-off record">Signed off by {current.signedBy} at {current.signedAt}.{current.signNote ? ` Note: ${current.signNote}` : ''}</p>}
          {!so.canSign && <p className="muted small">{so.reason}</p>}
          {so.canSign && (
            <div className="form-grid">
              <label className="wide">{so.noteRequired ? 'Explanation of the differences (required, at least 10 characters)' : 'Note (optional)'}<textarea rows={3} value={note} onChange={(e) => setNote(e.target.value)} aria-label="Sign-off note" /></label>
              <div className="actions"><button className="btn primary" disabled={st.busy || !noteOk(current, note)} onClick={sign}>Sign off this report</button></div>
            </div>
          )}
        </Card>
      )}

      <Card title="Recent reconciliation runs" right={<button className="btn" onClick={refresh}>Refresh</button>}>
        {runs.length === 0 ? <Empty>No reconciliation has been run yet.</Empty> : (
          <table className="tbl compact" aria-label="Runs">
            <thead><tr><th>Run</th><th>Company</th><th>Cut-over</th><th>Status</th><th className="num">Differences</th><th>Run by</th><th>Signed by</th><th /></tr></thead>
            <tbody>{runs.map((r) => (
              <tr key={r.id}><td>{r.id}</td><td>{r.companyCode}</td><td>{r.cutOverDate}</td><td><Badge tone={STATUS_TONE[r.status] ?? 'gray'}>{r.status}</Badge></td><td className="num">{r.differences}</td><td>{r.createdBy}</td><td>{r.signedBy ?? ''}</td>
                <td><button className="btn small" onClick={() => open(r.id)}>Open</button></td></tr>))}</tbody>
          </table>
        )}
      </Card>
    </>
  );
}
