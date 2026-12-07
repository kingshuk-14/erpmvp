import { Fragment, useState } from 'react';
import { api, useQuery } from '../api.js';
import { useView } from '../modules/finance/hooks.jsx';
import DocumentFlow from '../components/DocumentFlow.jsx';
import { SCOPES } from '../modules/finance/meta.js';
import { PageHeader, Card, Badge, Amt, Errors, Empty, Async } from '../components/ui.jsx';

export default function JournalRegister() {
  const { company, currency } = useView();
  const q = useQuery(() => Promise.all([api.entries(company), api.accounts(company)]), [company]);
  const [search, setSearch] = useState('');
  const [scope, setScope] = useState('');
  const [openNo, setOpenNo] = useState(null);
  const [reason, setReason] = useState('');
  const [errors, setErrors] = useState([]);
  const [flash, setFlash] = useState('');

  const reverse = async (no) => {
    try {
      const r = await api.reverseEntry(company, no, reason);
      setFlash(`${no} reversed by ${r.number}.`); setReason(''); setErrors([]); setOpenNo(null);
    } catch (err) { setErrors(err.errors ?? [String(err)]); }
  };

  return (
    <>
      <PageHeader title="Journal register" subtitle="Immutable, SHA-256 hash-chained posting history." />
      {flash && <div className="alert ok" role="status">{flash}</div>}
      <Async q={q}>
        {([entries, accounts]) => {
          const names = Object.fromEntries(accounts.map((a) => [a.code, a.name]));
          const rows = [...entries].reverse().filter((e) =>
            (!scope || e.scope === scope) &&
            (!search || `${e.number} ${e.narration} ${e.reference}`.toLowerCase().includes(search.toLowerCase())));
          return (
            <Card right={
              <div className="row-gap">
                <select value={scope} onChange={(e) => setScope(e.target.value)} aria-label="Filter by scope">
                  <option value="">All scopes</option>
                  {Object.entries(SCOPES).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
                </select>
                <input className="search" placeholder="Search number, narration, reference" value={search} onChange={(e) => setSearch(e.target.value)} aria-label="Search entries" />
              </div>}>
              {rows.length === 0 ? <Empty>No matching entries.</Empty> : (
                <table className="tbl">
                  <thead><tr><th>Number</th><th>Date</th><th>Narration</th><th>Scope</th><th className="r">Amount ({currency})</th><th>Status</th></tr></thead>
                  <tbody>
                    {rows.map((e) => {
                      const isOpen = openNo === e.number;
                      return (
                        <Fragment key={e.number}>
                          <tr className="clickable" onClick={() => { setOpenNo(isOpen ? null : e.number); setErrors([]); }}>
                            <td className="mono">{e.number}</td><td>{e.date}</td><td className="grow">{e.narration}</td>
                            <td><Badge tone={e.scope === 'ALL' ? 'gray' : e.scope === 'IND_AS' ? 'maroon' : 'orange'}>{e.scope === 'ALL' ? 'Both' : e.scope === 'IND_AS' ? 'Ind AS' : 'US GAAP'}</Badge></td>
                            <td className="r"><Amt v={e.lines.reduce((s, l) => s + l.debit, 0)} plain /></td>
                            <td>{e.reversedBy ? <Badge tone="red">Reversed</Badge> : e.type === 'REVERSAL' ? <Badge tone="brown">Reversal</Badge> : <Badge tone="green">Posted</Badge>}</td>
                          </tr>
                          {isOpen && (
                            <tr className="detail"><td colSpan={6}>
                              <table className="tbl compact inner">
                                <thead><tr><th>Account</th><th className="r">Debit</th><th className="r">Credit</th><th>Transaction currency</th><th>Partner</th><th>Memo</th></tr></thead>
                                <tbody>{e.lines.map((l, i) => (
                                  <tr key={i}><td>{l.account} · {names[l.account]}</td><td className="r"><Amt v={l.debit} /></td><td className="r"><Amt v={l.credit} /></td>
                                    <td className="small">{l.currency !== e.localCurrency ? <>{l.currency} <Amt v={l.txnDebit || l.txnCredit} /> @ {Number(l.rate)}</> : <span className="muted">local</span>}</td>
                                    <td className="mono small">{l.partner ?? ''}</td><td className="muted">{l.memo}</td></tr>
                                ))}</tbody>
                              </table>
                              <div className="meta small muted">
                                {e.reference && <>Ref {e.reference} · </>}Posted by {e.postedBy} at {e.postedAt.replace('T', ' ').slice(0, 19)} UTC · hash <span className="mono">{e.hash.slice(0, 12)}…</span>
                                {e.reversalOf && <> · reverses {e.reversalOf}</>}{e.reversedBy && <> · reversed by {e.reversedBy}</>}
                              </div>
                              {!e.reversedBy && e.type !== 'REVERSAL' && (
                                <div className="reverse-box">
                                  <input placeholder="Reason for reversal (required)" value={reason} onChange={(ev) => setReason(ev.target.value)} aria-label="Reversal reason" />
                                  <button className="btn danger" onClick={() => reverse(e.number)}>Reverse entry</button>
                                </div>
                              )}
                              <Errors errors={errors} title="Cannot reverse" />
                              <DocumentFlow type="FI_DOC" id={`${company}:${e.number}`} />
                            </td></tr>
                          )}
                        </Fragment>
                      );
                    })}
                  </tbody>
                </table>
              )}
            </Card>
          );
        }}
      </Async>
    </>
  );
}
