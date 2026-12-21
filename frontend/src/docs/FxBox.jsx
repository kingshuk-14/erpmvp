import { Badge, Card } from '../components/ui.jsx';
import { fxFacts, fxMoney, gainLossLabel, realisedRows } from './fx.js';

/** Currency, rate and company-currency value of a foreign-currency order, invoice, credit memo or receipt (WP-06). Renders nothing for a document in the company currency. */
export function FxBox({ doc }) {
  const f = fxFacts(doc);
  if (!f) return null;
  return (
    <Card title="Foreign currency">
      <dl className="kv" aria-label="Foreign currency">
        <div><dt>Document currency</dt><dd>{f.currency}</dd></div>
        <div><dt>Exchange rate (type M, RBI reference rate)</dt><dd className="num">1 {f.currency} = {f.rate} {f.localCurrency}</dd></div>
        <div><dt>Rate source</dt><dd>{f.source}{f.rateDate ? `, date ${f.rateDate}` : ''}</dd></div>
        {f.amount !== null && <div><dt>Amount in {f.currency}</dt><dd className="num">{fxMoney(f.amount, f.currency)}</dd></div>}
        {f.amountLocal !== null && <div><dt>Value in {f.localCurrency} (the ledger)</dt><dd className="num">{fxMoney(f.amountLocal, f.localCurrency)}</dd></div>}
      </dl>
    </Card>
  );
}

/** Realised exchange difference per invoice cleared by a foreign-currency receipt. */
export function RealisedFxBox({ doc }) {
  const rows = realisedRows(doc);
  if (rows.length === 0) return null;
  return (
    <Card title="Realised exchange difference per invoice">
      <table className="tbl compact" aria-label="Realised exchange differences">
        <thead><tr><th>Invoice (FI document)</th><th className="r">Booked in INR</th><th className="r">Settled in INR</th><th className="r">Difference</th><th>Result</th></tr></thead>
        <tbody>{rows.map((r) => (
          <tr key={r.document}><td className="mono">{r.document}</td><td className="r num">{fxMoney(r.bookedLocal, 'INR')}</td><td className="r num">{fxMoney(r.settledLocal, 'INR')}</td>
            <td className="r num">{fxMoney(Math.abs(r.gainLoss), 'INR')}</td><td><Badge tone={r.gainLoss > 0 ? 'green' : r.gainLoss < 0 ? 'red' : 'gray'}>{gainLossLabel(r.gainLoss)}</Badge></td></tr>
        ))}</tbody>
      </table>
    </Card>
  );
}
