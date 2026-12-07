import { useState } from 'react';
import { useView } from '../modules/finance/hooks.jsx';
import { FRAMEWORKS } from '../modules/finance/frameworks.js';
import { api, useQuery } from '../api.js';
import { PageHeader, Card, AccountSelect, Amt, Empty, Async } from '../components/ui.jsx';

const drcr = (v) => (v === 0 ? '' : v > 0 ? 'Dr' : 'Cr');

export default function GeneralLedger() {
  const view = useView();
  const accounts = useQuery(() => api.accounts(view.company), [view.company]);
  const [code, setCode] = useState('160200');
  const [from, setFrom] = useState(view.from);
  const [to, setTo] = useState(view.to);
  const gl = useQuery(() => (code ? api.generalLedger(view.company, view.framework, code, from, to) : Promise.resolve(null)), [view.company, view.framework, code, from, to]);

  return (
    <>
      <PageHeader title="General ledger" subtitle={`${FRAMEWORKS[view.framework].name} ledger — running balance per account`} />
      <Async q={accounts}>
        {(list) => (
          <Card>
            <div className="form-grid">
              <label className="span2">Account<AccountSelect accounts={list} value={code} onChange={setCode} /></label>
              <label>From<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
              <label>To<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
            </div>
          </Card>
        )}
      </Async>
      {code && (
        <Async q={gl}>
          {(g) => g && (
            <Card title={`${g.account.code} · ${g.account.name}`}>
              <table className="tbl">
                <thead><tr><th>Date</th><th>Entry</th><th>Narration</th><th className="r">Debit</th><th className="r">Credit</th><th className="r">Balance</th></tr></thead>
                <tbody>
                  <tr className="muted"><td colSpan={5}>Opening balance</td><td className="r"><Amt v={Math.abs(g.opening)} plain /> {drcr(g.opening)}</td></tr>
                  {g.rows.map((r, i) => (
                    <tr key={i}><td>{r.date}</td><td className="mono">{r.number}</td><td className="grow">{r.narration}</td>
                      <td className="r"><Amt v={r.debit} /></td><td className="r"><Amt v={r.credit} /></td>
                      <td className="r"><Amt v={Math.abs(r.balance)} plain /> {drcr(r.balance)}</td></tr>
                  ))}
                  {g.rows.length === 0 && <tr><td colSpan={6}><Empty>No postings in this range.</Empty></td></tr>}
                  <tr className="total"><td colSpan={5}>Closing balance</td><td className="r"><Amt v={Math.abs(g.closing)} plain /> {drcr(g.closing)}</td></tr>
                </tbody>
              </table>
            </Card>
          )}
        </Async>
      )}
    </>
  );
}
