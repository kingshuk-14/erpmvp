import { useState } from 'react';
import { api, useQuery } from '../api.js';
import { useView } from '../modules/finance/hooks.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { fyLabel } from '../modules/finance/dates.js';
import { PageHeader, Card, Badge, Amt, Errors, Async } from '../components/ui.jsx';

function Revaluation() {
  const { company, currency, to } = useView();
  const [asOf, setAsOf] = useState(to);
  const [errors, setErrors] = useState([]);
  const [flash, setFlash] = useState('');
  const q = useQuery(() => (asOf ? api.revaluationPreview(company, asOf) : Promise.resolve(null)), [company, asOf]);
  const run = async () => {
    try { const r = await api.revaluationRun(company, asOf); setFlash(`Posted ${r.entryNumber}. ${r.note}`); setErrors([]); } catch (e) { setErrors(e.errors ?? [String(e)]); setFlash(''); }
  };
  return (
    <Card title="Foreign-currency revaluation (unrealised)" right={<input type="date" value={asOf} onChange={(e) => setAsOf(e.target.value)} aria-label="Key date" />}>
      {flash && <div className="alert ok" role="status">{flash}</div>}
      <Async q={q}>
        {(p) => p && (
          <>
            <table className="tbl compact">
              <thead><tr><th>Sub-ledger</th><th>Partner</th><th>Document</th><th>Currency</th><th className="r">Open (transaction)</th><th className="r">Carrying ({currency})</th><th className="r">At key date</th><th className="r">Difference</th></tr></thead>
              <tbody>
                {p.rows.map((r) => (
                  <tr key={r.itemId}><td>{r.subledger}</td><td className="mono">{r.partnerId}</td><td className="mono">{r.entryNumber}</td><td>{r.currency}</td>
                    <td className="r"><Amt v={r.residualTxn} /></td><td className="r"><Amt v={r.carryingLocal} /></td><td className="r"><Amt v={r.revaluedLocal} /></td><td className="r"><Amt v={r.difference} /></td></tr>
                ))}
                {p.rows.length === 0 && <tr><td colSpan={8} className="muted">No open foreign-currency items.</td></tr>}
              </tbody>
            </table>
            <p className="small">Receivables difference <Amt v={p.arDifference} /> · payables difference <Amt v={p.apDifference} />. The difference is booked to adjustment accounts against unrealised gain / loss and reversed automatically the next day. Needs a rate valid on the key date.</p>
          </>
        )}
      </Async>
      <Errors errors={errors} title="Cannot run revaluation" />
      <div className="actions"><button className="btn" onClick={run} disabled={!asOf}>Post revaluation</button></div>
    </Card>
  );
}

export default function YearEnd() {
  const { company, currency, years, fy } = useView();
  const { can } = useAuth();
  const [year, setYear] = useState(fy ?? years[0]);
  const [errors, setErrors] = useState([]);
  const [flash, setFlash] = useState('');
  const [confirm, setConfirm] = useState(false);
  const pre = useQuery(() => (year ? api.yearEndPreview(company, year) : Promise.resolve(null)), [company, year]);
  const closed = useQuery(() => api.yearEndClosed(company), [company]);

  const close = async () => {
    try {
      const r = await api.yearEndClose(company, year);
      setFlash(`${fyLabel(year)} closed. Closing entries: ${r.closingEntries.join(', ') || 'none (no profit-and-loss activity)'}.`);
      setErrors([]); setConfirm(false);
    } catch (e) { setErrors(e.errors ?? [String(e)]); setFlash(''); }
  };

  return (
    <>
      <PageHeader title="Period end" subtitle={`Company ${company}. Year-end close moves the result of the year to retained earnings and closes the year for good.`}
        actions={<label className="inline"><span className="muted">Fiscal year</span>
          <select value={year ?? ''} onChange={(e) => { setYear(Number(e.target.value)); setConfirm(false); }} aria-label="Fiscal year to close">
            {years.map((y) => <option key={y} value={y}>{fyLabel(y)}</option>)}
          </select></label>} />
      {flash && <div className="alert ok" role="status">{flash}</div>}
      <Async q={pre}>
        {(p) => p && (
          <Card title={`Year-end close ${fyLabel(p.fy)}`} right={<span className="muted small">{p.from} to {p.to}</span>}>
            {p.blockers.length > 0 && <div className="alert error" role="alert"><strong>Cannot close yet</strong><ul>{p.blockers.map((b) => <li key={b}>{b}</li>)}</ul></div>}
            {p.plans.length === 0 && p.blockers.length === 0 && <p className="muted">No profit-and-loss activity: closing only locks the year.</p>}
            {p.plans.map((pl) => (
              <div key={pl.scope}>
                <h3>{pl.scope === 'ALL' ? 'Both ledgers' : pl.scope === 'IND_AS' ? 'Ind AS only' : 'US GAAP only'} <Badge tone={pl.profit >= 0 ? 'green' : 'red'}>{pl.profit >= 0 ? 'Profit' : 'Loss'} <Amt v={pl.profit} /> {currency}</Badge></h3>
                <table className="tbl compact">
                  <thead><tr><th>Account</th><th className="r">Debit</th><th className="r">Credit</th></tr></thead>
                  <tbody>{pl.lines.map((l) => <tr key={l.account}><td><span className="mono">{l.account}</span> {l.accountName}</td><td className="r"><Amt v={l.debit} /></td><td className="r"><Amt v={l.credit} /></td></tr>)}</tbody>
                </table>
              </div>
            ))}
            <Errors errors={errors} title="Cannot close the year" />
            {can('fi.year_end.close') && (
              <div className="actions">
                {!confirm ? <button className="btn danger" disabled={p.blockers.length > 0} onClick={() => setConfirm(true)}>Close {fyLabel(p.fy)}…</button> : (
                  <>
                    <span className="small">This cannot be undone: the periods of {fyLabel(p.fy)} are closed for good.</span>
                    <button className="btn danger" onClick={close}>Yes, close {fyLabel(p.fy)}</button>
                    <button className="btn" onClick={() => setConfirm(false)}>Cancel</button>
                  </>
                )}
              </div>
            )}
          </Card>
        )}
      </Async>
      <Async q={closed}>
        {(rows) => (
          <Card title="Closed fiscal years">
            {rows.length === 0 ? <p className="muted small">No fiscal year has been closed yet.</p> : (
              <table className="tbl compact"><thead><tr><th>Year</th><th>Closed by</th><th>Closed at</th><th>Closing entries</th></tr></thead>
                <tbody>{rows.map((c) => <tr key={c.fy}><td>{fyLabel(c.fy)}</td><td>{c.closedBy}</td><td>{String(c.closedAt).replace('T', ' ').slice(0, 19)} UTC</td><td className="mono">{c.closingEntries || '-'}</td></tr>)}</tbody></table>
            )}
          </Card>
        )}
      </Async>
      {can('fi.revaluation.run') && <Revaluation />}
    </>
  );
}
