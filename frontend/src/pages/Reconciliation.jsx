import { api, useQuery } from '../api.js';
import { useView } from '../modules/finance/hooks.jsx';
import { PageHeader, Card, Badge, Amt, Async } from '../components/ui.jsx';

/** General-ledger balance of every reconciliation account against the sum of its open items. */
export default function Reconciliation() {
  const { company, currency } = useView();
  const q = useQuery(() => api.reconciliation(company), [company]);
  return (
    <>
      <PageHeader title="Sub-ledger reconciliation" subtitle={`Company ${company}. The general-ledger balance of each reconciliation account must equal its open items (${currency}).`} />
      <Async q={q}>
        {(rows) => (
          <Card right={<Badge tone={rows.every((r) => r.difference === 0) ? 'green' : 'red'}>{rows.every((r) => r.difference === 0) ? 'Reconciled' : 'DIFFERENCES'}</Badge>}>
            <table className="tbl">
              <thead><tr><th>Account</th><th>Sub-ledger</th><th className="r">General ledger</th><th className="r">Open items</th><th className="r">Difference</th><th className="r">Items</th></tr></thead>
              <tbody>
                {rows.map((r) => (
                  <tr key={r.account}><td><span className="mono">{r.account}</span> {r.name}</td><td>{r.subledger}</td>
                    <td className="r"><Amt v={r.glBalance} /></td><td className="r"><Amt v={r.subledgerBalance} /></td>
                    <td className="r"><Amt v={r.difference} /></td><td className="r">{r.openItems}</td></tr>
                ))}
                {rows.length === 0 && <tr><td colSpan={6} className="muted">No reconciliation accounts are assigned to this company code.</td></tr>}
              </tbody>
            </table>
            <p className="muted small">Debit-positive for receivables, shown credit-negative for payables (general-ledger sign).</p>
          </Card>
        )}
      </Async>
    </>
  );
}
