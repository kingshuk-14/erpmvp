import { Link } from 'react-router-dom';
import { useView } from '../modules/finance/hooks.jsx';
import { FRAMEWORKS } from '../modules/finance/frameworks.js';
import { formatMoney } from '../modules/finance/money.js';
import { api, useQuery } from '../api.js';
import { PageHeader, Card, Stat, TileGrid, Badge, Amt, Async } from '../components/ui.jsx';

export default function Dashboard() {
  const { framework, from, to, fy, company, currency } = useView();
  const other = framework === 'IND_AS' ? 'US_GAAP' : 'IND_AS';
  const q = useQuery(
    () => Promise.all([api.incomeStatement(company, framework, from, to), api.balanceSheet(company, framework, to),
      api.incomeStatement(company, other, from, to), api.entries(company)]),
    [company, framework, from, to],
  );
  const fw = FRAMEWORKS[framework];

  return (
    <>
      <PageHeader title="Finance dashboard" subtitle={fw.long} />
      <Async q={q}>
        {([is, bs, otherIs, entries]) => {
          const lines = bs.assets.concat(bs.equityLiab).flatMap((b) => b.lines);
          const bal = (k) => lines.find((l) => l.key === k)?.amount ?? 0;
          const indProfit = framework === 'IND_AS' ? is.profit : otherIs.profit;
          const gaapProfit = framework === 'US_GAAP' ? is.profit : otherIs.profit;
          const diffEntries = entries.filter((e) => e.scope !== 'ALL');
          return (
            <>
              <TileGrid kind="stat" role="group" aria-label="Key figures">
                <Stat label="Revenue" value={formatMoney(is.values[fw.revenueId] ?? 0)} unit={currency} hint={`FY ${fy}-${String((fy + 1) % 100).padStart(2, '0')}`} />
                <Stat label={framework === 'IND_AS' ? 'Profit for the year' : 'Net income'} value={formatMoney(is.profit)} unit={currency} tone={is.profit < 0 ? 'neg' : 'pos'} />
                <Stat label="Cash & equivalents" value={formatMoney(bal(fw.cashKey))} unit={currency} />
                <Stat label="Receivables" value={formatMoney(bal(fw.receivablesKey))} unit={currency} />
                <Stat label="Payables" value={formatMoney(bal(fw.payablesKey))} unit={currency} />
                <Stat label="Balance sheet" value={bs.balanced ? 'Balanced' : 'OUT OF BALANCE'} tone={bs.balanced ? 'pos' : 'neg'} hint={`Total ${currency} ${formatMoney(bs.totalAssets)}`} />
              </TileGrid>

              <TileGrid kind="chart">
                <Card span={2} title="Framework difference" right={<Link to="/finance/statements">Statements →</Link>}>
                  <table className="tbl compact">
                    <tbody>
                      <tr><td>{FRAMEWORKS.IND_AS.name} profit</td><td className="r"><Amt v={indProfit} /></td></tr>
                      <tr><td>{FRAMEWORKS.US_GAAP.name} net income</td><td className="r"><Amt v={gaapProfit} /></td></tr>
                      <tr className="total"><td>Difference</td><td className="r"><Amt v={indProfit - gaapProfit} /></td></tr>
                    </tbody>
                  </table>
                  <p className="muted small">Entries posted to a single ledger scope explain the difference:</p>
                  {diffEntries.length === 0 ? <p className="muted small">None — both ledgers are identical.</p> : (
                    <ul className="plain">
                      {diffEntries.map((e) => (
                        <li key={e.number}><Badge tone={e.scope === 'IND_AS' ? 'maroon' : 'orange'}>{e.scope === 'IND_AS' ? 'Ind AS only' : 'US GAAP only'}</Badge> <span className="mono">{e.number}</span> {e.narration}</li>
                      ))}
                    </ul>
                  )}
                </Card>
                <Card span={2} title="Latest postings" right={<Link to="/finance/journal">Register →</Link>}>
                  <table className="tbl compact">
                    <tbody>
                      {entries.slice(-6).reverse().map((e) => (
                        <tr key={e.number}>
                          <td className="mono">{e.number}</td><td>{e.date}</td><td className="grow">{e.narration}</td>
                          <td className="r"><Amt v={e.lines.reduce((s, l) => s + l.debit, 0)} /></td>
                        </tr>
                      ))}
                      {entries.length === 0 && <tr><td className="muted">No entries yet.</td></tr>}
                    </tbody>
                  </table>
                  <Link className="btn primary" to="/finance/journal/new">Post journal entry</Link>
                </Card>
              </TileGrid>
            </>
          );
        }}
      </Async>
    </>
  );
}
