import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { api, useQuery } from '../api.js';
import { useView } from '../modules/finance/hooks.jsx';
import { masterdata } from '../platform/platformApi.js';
import { SCOPES, ENTRY_TYPES, toDraft, draftProblems } from '../modules/finance/meta.js';
import { formatMoney } from '../modules/finance/money.js';
import { todayISO } from '../modules/finance/dates.js';
import { PageHeader, Card, AccountSelect, Errors, Amt, Async } from '../components/ui.jsx';
import { useAuth } from '../platform/Auth.jsx';

const blank = () => ({ account: '', debit: '', credit: '', memo: '', currency: '' });
const initial = () => ({ date: todayISO(), type: 'STANDARD', scope: 'ALL', reference: '', narration: '', lines: [blank(), blank()] });

function EntryForm({ accounts, periods, currencies }) {
  const { company, currency } = useView();
  const [f, setF] = useState(initial);
  const [errors, setErrors] = useState([]);
  const [posted, setPosted] = useState(null);
  const [busy, setBusy] = useState(false);

  const minorUnits = useMemo(() => Object.fromEntries(currencies.map((c) => [c.code, c.minorUnits])), [currencies]);
  const draft = useMemo(() => toDraft({ ...f, localCurrency: currency }, minorUnits), [f, minorUnits, currency]);
  const mixed = new Set(draft.lines.map((l) => l.currency || '')).size > 1;
  const totals = draft.lines.reduce((t, l) => ({ d: t.d + (l.debit || 0), c: t.c + (l.credit || 0) }), { d: 0, c: 0 });
  const diff = totals.d - totals.c;
  const problems = useMemo(() => draftProblems(draft, accounts, periods), [draft, accounts, periods]);
  const touched = f.narration || f.lines.some((l) => l.account || l.debit || l.credit);

  const setLine = (i, patch) => setF({ ...f, lines: f.lines.map((l, j) => (j === i ? { ...l, ...patch } : l)) });
  const setAmt = (i, side, v) => setLine(i, side === 'debit' ? { debit: v, credit: v ? '' : f.lines[i].credit } : { credit: v, debit: v ? '' : f.lines[i].debit });

  const post = async (e) => {
    e.preventDefault();
    setBusy(true);
    try {
      const entry = await api.postEntry({
        companyCode: company, date: draft.date, type: draft.type, scope: draft.scope, narration: draft.narration, reference: draft.reference,
        lines: draft.lines.map((l) => ({ account: l.account, debit: l.debit, credit: l.credit, memo: l.memo, currency: l.currency && l.currency !== currency ? l.currency : null })),
      });
      setPosted(entry); setErrors([]); setF({ ...initial(), date: f.date });
    } catch (err) { setErrors(err.errors ?? [String(err)]); } finally { setBusy(false); }
  };

  return (
    <>
      {posted && <div className="alert ok" role="status">Posted <strong className="mono">{posted.number}</strong>. <Link to="/finance/journal">View in register</Link></div>}
      <form onSubmit={post}>
        <Card>
          <div className="form-grid">
            <label>Posting date<input type="date" value={f.date} onChange={(e) => setF({ ...f, date: e.target.value })} required /></label>
            <label>Entry type
              <select value={f.type} onChange={(e) => setF({ ...f, type: e.target.value })}>
                {Object.entries(ENTRY_TYPES).filter(([k]) => k !== 'REVERSAL').map(([k, v]) => <option key={k} value={k}>{v.label}</option>)}
              </select>
            </label>
            <label>Ledger scope
              <select value={f.scope} onChange={(e) => setF({ ...f, scope: e.target.value })}>
                {Object.entries(SCOPES).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
              </select>
            </label>
            <label>Reference<input value={f.reference} onChange={(e) => setF({ ...f, reference: e.target.value })} placeholder="Invoice / voucher no." /></label>
            <label className="span2">Narration<input value={f.narration} onChange={(e) => setF({ ...f, narration: e.target.value })} placeholder="What is this entry for?" /></label>
          </div>
          {f.scope !== 'ALL' && <p className="muted small">Use a single-ledger scope only for a recognised GAAP difference (for example Ind AS 38 development-cost capitalisation).</p>}
        </Card>
        <Card title="Lines">
          <table className="tbl lines">
            <thead><tr><th>Account</th><th>Currency</th><th className="r">Debit</th><th className="r">Credit</th><th>Line memo</th><th /></tr></thead>
            <tbody>
              {f.lines.map((l, i) => (
                <tr key={i}>
                  <td><AccountSelect accounts={accounts} value={l.account} onChange={(v) => setLine(i, { account: v })} /></td>
                  <td>
                    <select value={l.currency || currency} onChange={(e) => setLine(i, { currency: e.target.value === currency ? '' : e.target.value })} aria-label={`Line ${i + 1} currency`}>
                      <option value={currency}>{currency}</option>
                      {currencies.filter((c) => c.code !== currency && c.active !== false).map((c) => <option key={c.code} value={c.code}>{c.code}</option>)}
                    </select>
                  </td>
                  <td><input className="amt" inputMode="decimal" value={l.debit} onChange={(e) => setAmt(i, 'debit', e.target.value)} aria-label={`Line ${i + 1} debit`} /></td>
                  <td><input className="amt" inputMode="decimal" value={l.credit} onChange={(e) => setAmt(i, 'credit', e.target.value)} aria-label={`Line ${i + 1} credit`} /></td>
                  <td><input value={l.memo} onChange={(e) => setLine(i, { memo: e.target.value })} /></td>
                  <td><button type="button" className="btn ghost" disabled={f.lines.length <= 2} onClick={() => setF({ ...f, lines: f.lines.filter((_, j) => j !== i) })} aria-label={`Remove line ${i + 1}`}>✕</button></td>
                </tr>
              ))}
            </tbody>
            <tfoot>
              <tr className="total">
                <td><button type="button" className="btn" onClick={() => setF({ ...f, lines: [...f.lines, blank()] })}>+ Add line</button></td>
                <td />
                <td className="r">{mixed ? '' : <Amt v={totals.d} plain />}</td><td className="r">{mixed ? '' : <Amt v={totals.c} plain />}</td>
                <td colSpan={2}>
                  {mixed ? <span className="muted">Mixed currencies: the server converts each line at the master-data rate and checks the balance</span>
                    : totals.d + totals.c === 0 ? <span className="muted">Enter amounts</span>
                    : diff === 0 ? <span className="good">Balanced</span>
                    : <span className="bad">Difference {formatMoney(Math.abs(diff))} {diff > 0 ? '(more debit)' : '(more credit)'}</span>}
                </td>
              </tr>
            </tfoot>
          </table>
          {touched && problems.length > 0 && (
            <details className="hints"><summary>{problems.length} issue{problems.length > 1 ? 's' : ''} to resolve before posting</summary>
              <ul>{problems.map((p) => <li key={p}>{p}</li>)}</ul></details>
          )}
          <Errors errors={errors} title="The server rejected this entry" />
          <div className="actions">
            <button className="btn primary" type="submit" disabled={problems.length > 0 || busy}>{busy ? 'Posting…' : 'Post entry'}</button>
            <button type="button" className="btn" onClick={() => { setF(initial()); setErrors([]); setPosted(null); }}>Clear</button>
          </div>
        </Card>
      </form>
    </>
  );
}

export default function JournalEntry() {
  const { company } = useView();
  const { can } = useAuth();
  const q = useQuery(() => Promise.all([api.accounts(company), api.periods(company),
    can('masterdata.currency.read') ? masterdata.currencies() : Promise.resolve([])]), [company]);
  return (
    <>
      <PageHeader title="Post journal entry" subtitle="Debits must equal credits. Posted entries cannot be edited — only reversed. Customer and vendor accounts are posted by the sub-ledger, not by hand." />
      <Async q={q}>{([accounts, periods, currencies]) => <EntryForm key={company} accounts={accounts.filter((a) => a.assigned !== false && !a.reconType)} periods={periods} currencies={currencies} />}</Async>
    </>
  );
}
