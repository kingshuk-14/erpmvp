import { useState } from 'react';
import { Button, Card, DataTable, EmptyState, ErrorState, KpiTile, TileGrid, PageHeader, StatusChip } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { fiRecon } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import { downloadText } from '../../docs/download.js';
import { useView } from './hooks.jsx';
import { reconSummary } from './ledgerRecon.js';

const m = (v) => showValue({ type: 'MONEY' }, v);

/**
 * Ind AS and US GAAP over one posting set (FI-006): per account the entries both ledgers share, each ledger's own adjustments and the difference, the checks that both
 * ledgers balance and agree to their trial balances, and a CSV for the chartered accountant to sign. Management information, not a statutory statement.
 */
export function LedgerReconciliationPage() {
  const view = useView();
  const { company } = view;
  const [period, setPeriod] = useState({ from: '', to: '' });
  const from = period.from || view.from, to = period.to || view.to;
  const [asked, setAsked] = useState(null);
  const q = useQuery(() => (asked ? fiRecon.run(asked.company, asked.from, asked.to) : Promise.resolve(null)), [asked?.company, asked?.from, asked?.to]);
  const r = q.data;
  const s = r ? reconSummary(r) : null;
  const exp = async () => { const x = await fiRecon.exportCsv(asked.company, asked.from, asked.to); downloadText(x.filename, x.content, x.mediaType); };
  const columns = [
    { key: 'code', header: 'Account', mono: true },
    { key: 'name', header: 'Name' },
    { key: 'common', header: 'Both ledgers', align: 'right', render: (x) => <span className="num">{m(x.common)}</span>, sortValue: (x) => x.common },
    { key: 'indAsOnly', header: 'Ind AS only', align: 'right', render: (x) => <span className="num">{m(x.indAsOnly)}</span>, sortValue: (x) => x.indAsOnly },
    { key: 'usGaapOnly', header: 'US GAAP only', align: 'right', render: (x) => <span className="num">{m(x.usGaapOnly)}</span>, sortValue: (x) => x.usGaapOnly },
    { key: 'indAs', header: 'Ind AS total', align: 'right', render: (x) => <span className="num">{m(x.indAs)}</span>, sortValue: (x) => x.indAs },
    { key: 'usGaap', header: 'US GAAP total', align: 'right', render: (x) => <span className="num">{m(x.usGaap)}</span>, sortValue: (x) => x.usGaap },
    { key: 'difference', header: 'Difference', align: 'right', render: (x) => <span className={`num${x.difference ? ' neg' : ''}`}>{m(x.difference)}</span>, sortValue: (x) => x.difference },
  ];
  return (
    <>
      <PageHeader title="Ind AS and US GAAP reconciliation" subtitle="One posting set feeds both ledgers: entries marked for both, plus adjustments marked for one ledger only. Debit minus credit per account; the difference is exactly the adjustments." />
      <Card>
        <div className="form-grid">
          <label>From<input type="date" aria-label="Reconciliation from" value={from} onChange={(e) => setPeriod({ ...period, from: e.target.value })} /></label>
          <label>To<input type="date" aria-label="Reconciliation to" value={to} onChange={(e) => setPeriod({ ...period, to: e.target.value })} /></label>
          <div className="self-end"><Button variant="primary" disabled={!company || !to} onClick={() => setAsked({ company, from, to })}>Reconcile</Button></div>
        </div>
      </Card>
      {!asked && <EmptyState title="Not run yet" icon="inbox">Choose the period and reconcile.</EmptyState>}
      {q.error && <ErrorState errors={q.error.errors ?? [String(q.error)]} />}
      {r && (
        <>
          <div className="alert amber" role="note">{r.notes.map((n) => <p key={n}>{n}</p>)}</div>
          <TileGrid kind="stat" role="group" aria-label="Reconciliation result">
            <KpiTile label="Result" value={r.reconciled ? 'Reconciled' : 'Does not reconcile'} tone={r.reconciled ? undefined : 'error'} />
            <KpiTile label="Accounts with a difference" value={s.differing} hint={`${r.adjustments.length} one-ledger adjustment(s)`} />
            <KpiTile label="Profit, Ind AS" value={m(r.indAsProfit)} />
            <KpiTile label="Profit, US GAAP" value={m(r.usGaapProfit)} hint={`difference ${m(r.profitDifference)}`} />
          </TileGrid>
          <Card title="Checks">
            <ul className="plain">
              <li><StatusChip tone={r.indAsBalanced ? 'success' : 'error'}>{r.indAsBalanced ? 'Yes' : 'No'}</StatusChip> The Ind AS ledger balances</li>
              <li><StatusChip tone={r.usGaapBalanced ? 'success' : 'error'}>{r.usGaapBalanced ? 'Yes' : 'No'}</StatusChip> The US GAAP ledger balances</li>
              <li><StatusChip tone={r.agreesToTrialBalances ? 'success' : 'error'}>{r.agreesToTrialBalances ? 'Yes' : 'No'}</StatusChip> Each ledger agrees to its own trial balance, account by account</li>
            </ul>
          </Card>
          <Card title={`Accounts, ${r.currency}`} right={<Button size="sm" onClick={exp}>Download CSV for CA sign-off</Button>}>
            <DataTable columns={columns} rows={r.rows} rowKey={(x) => x.code} label="Ledger reconciliation by account" empty="No postings in this period." />
          </Card>
          {r.adjustments.length > 0 && (
            <Card title="Entries for one ledger only">
              <table className="tbl compact" aria-label="One-ledger entries"><thead><tr><th>Entry</th><th>Date</th><th>Ledger</th><th>Narration</th><th className="r">Amount</th></tr></thead>
                <tbody>{r.adjustments.map((a) => <tr key={a.number}><td className="mono">{a.number}</td><td>{a.date}</td><td>{a.scope === 'IND_AS' ? 'Ind AS only' : 'US GAAP only'}</td><td>{a.narration}</td><td className="r num">{m(a.amount)}</td></tr>)}</tbody></table>
            </Card>
          )}
        </>
      )}
    </>
  );
}
