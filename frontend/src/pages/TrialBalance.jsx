import { useState } from 'react';
import { useView } from '../modules/finance/hooks.jsx';
import { FRAMEWORKS } from '../modules/finance/frameworks.js';
import { api, useQuery } from '../api.js';
import { PageHeader, Card, Amt, Badge, Async } from '../components/ui.jsx';

export default function TrialBalance() {
  const view = useView();
  const [asOf, setAsOf] = useState(view.to);
  const [basis, setBasis] = useState('LOCAL');
  const q = useQuery(() => api.trialBalance(view.company, view.framework, asOf, basis), [view.company, view.framework, asOf, basis]);
  const ccy = basis === 'GROUP' ? view.groupCurrency : view.currency;

  return (
    <>
      <PageHeader title="Trial balance" subtitle={`${FRAMEWORKS[view.framework].name} ledger, cumulative`}
        actions={<>
          <label className="inline"><span className="muted">Amounts in</span><select value={basis} onChange={(e) => setBasis(e.target.value)} aria-label="Currency basis"><option value="LOCAL">Local ({view.currency})</option><option value="GROUP">Group ({view.groupCurrency})</option></select></label>
          <label className="inline"><span className="muted">As of</span><input type="date" value={asOf} onChange={(e) => setAsOf(e.target.value)} /></label></>} />
      <Async q={q}>
        {(tb) => (
          <Card right={<Badge tone={tb.balanced ? 'green' : 'red'}>{tb.balanced ? 'Debits = Credits' : 'OUT OF BALANCE'}</Badge>}>
            <table className="tbl">
              <thead><tr><th>Code</th><th>Account</th><th className="r">Debit ({ccy})</th><th className="r">Credit ({ccy})</th></tr></thead>
              <tbody>
                {tb.rows.map((r) => (
                  <tr key={r.code}><td className="mono">{r.code}</td><td>{r.name}</td><td className="r"><Amt v={r.debit} /></td><td className="r"><Amt v={r.credit} /></td></tr>
                ))}
                <tr className="total"><td colSpan={2}>Total</td><td className="r"><Amt v={tb.totalDebit} plain /></td><td className="r"><Amt v={tb.totalCredit} plain /></td></tr>
              </tbody>
            </table>
          </Card>
        )}
      </Async>
    </>
  );
}
