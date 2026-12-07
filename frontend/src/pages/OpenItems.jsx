import { useState } from 'react';
import { api, useQuery } from '../api.js';
import { useView } from '../modules/finance/hooks.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { formatMoney } from '../modules/finance/money.js';
import { PageHeader, Card, Badge, Amt, Errors, Empty, Async } from '../components/ui.jsx';

/** AP / AR open items per partner, with manual clearing (an invoice against payments / credit memos). */
export default function OpenItems({ type }) {
  const { company, currency } = useView();
  const { can } = useAuth();
  const label = type === 'AR' ? 'Customer' : 'Vendor';
  const [partner, setPartner] = useState('');
  const [all, setAll] = useState(false);
  const [picked, setPicked] = useState([]);
  const [note, setNote] = useState('');
  const [errors, setErrors] = useState([]);
  const [flash, setFlash] = useState('');
  const q = useQuery(() => api.openItems(company, type, partner.trim(), all), [company, type, partner, all]);

  const toggle = (id) => setPicked((p) => (p.includes(id) ? p.filter((x) => x !== id) : [...p, id]));
  const clear = async () => {
    try {
      await api.clearItems(company, picked, note);
      setFlash(`${picked.length} items cleared.`); setPicked([]); setNote(''); setErrors([]);
    } catch (e) { setErrors(e.errors ?? [String(e)]); setFlash(''); }
  };

  return (
    <>
      <PageHeader title={`${label} open items`} subtitle={`${type === 'AR' ? 'Receivables' : 'Payables'} of company ${company}, per business partner. Invoices are positive; payments and credit memos negative.`} />
      {flash && <div className="alert ok" role="status">{flash}</div>}
      <Async q={q}>
        {(items) => {
          const selected = items.filter((i) => picked.includes(i.id));
          const net = selected.reduce((s, i) => s + i.residualLocal, 0);
          return (
            <Card right={
              <div className="row-gap">
                <input className="search" placeholder={`${label} number`} value={partner} onChange={(e) => { setPartner(e.target.value); setPicked([]); }} aria-label={`${label} number`} />
                <label className="inline"><input type="checkbox" checked={all} onChange={(e) => setAll(e.target.checked)} />Show cleared</label>
              </div>}>
              {items.length === 0 ? <Empty>No open items.</Empty> : (
                <table className="tbl">
                  <thead><tr><th /><th>{label}</th><th>Document</th><th>Date</th><th>Currency</th><th className="r">Amount</th><th className="r">Open (transaction)</th><th className="r">Open ({currency})</th><th>Status</th></tr></thead>
                  <tbody>
                    {items.map((i) => (
                      <tr key={i.id}>
                        <td><input type="checkbox" disabled={i.status !== 'OPEN' || !can('fi.open_item.clear')} checked={picked.includes(i.id)} onChange={() => toggle(i.id)} aria-label={`Select item ${i.id}`} /></td>
                        <td className="mono">{i.partnerId}</td><td className="mono">{i.entryNumber}</td><td>{i.itemDate}</td><td>{i.currency}</td>
                        <td className="r"><Amt v={i.amountTxn} /></td><td className="r"><Amt v={i.residualTxn} /></td><td className="r"><Amt v={i.residualLocal} /></td>
                        <td><Badge tone={i.status === 'OPEN' ? 'green' : 'gray'}>{i.status}</Badge></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
              {can('fi.open_item.clear') && (
                <div className="reverse-box">
                  <span className="small">{selected.length} selected · net {formatMoney(net)} {currency}</span>
                  <input placeholder="Clearing note (e.g. bank statement no.)" value={note} onChange={(e) => setNote(e.target.value)} aria-label="Clearing note" />
                  <button className="btn primary" disabled={selected.length < 2} onClick={clear}>Clear selected items</button>
                </div>
              )}
              <p className="muted small">Select an invoice and its payment(s). Items in a foreign currency must net to zero; partial clearing is supported in the company currency. Realised exchange-rate differences are not posted yet.</p>
              <Errors errors={errors} title="Cannot clear" />
            </Card>
          );
        }}
      </Async>
    </>
  );
}
