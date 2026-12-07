import { useState } from 'react';
import { api, useQuery } from '../api.js';
import { Async, Badge, Card, PageHeader, Amt } from '../components/ui.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { Feedback, Field, useAction } from './common.jsx';
import { todayISO } from '../modules/finance/dates.js';
import { parseAmount } from '../modules/finance/money.js';

const DIMS = [['companyCode', 'Company code'], ['materialGroup', 'Material group'], ['plant', 'Plant'], ['partnerGroup', 'Partner group'], ['taxCode', 'Tax code']];
const star = (v) => (v === '*' ? <span className="muted">any</span> : v);

/** Simulator: a dry run of PostingApi (same determination and ledger checks, nothing is written). */
function Simulator({ events, companies }) {
  const [f, setF] = useState({ businessEvent: events[0]?.code ?? '', companyCode: companies[0]?.code ?? '', postingDate: todayISO(), currency: companies[0]?.localCurrency ?? 'INR', partnerId: '', materialGroup: '', plant: '', partnerGroup: '', taxCode: '' });
  const [amounts, setAmounts] = useState({});
  const [result, setResult] = useState(null);
  const [run, st] = useAction();
  const ev = events.find((e) => e.code === f.businessEvent);
  const components = [...new Set((ev?.lines ?? []).map((l) => l.component))];
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const go = async (e) => {
    e.preventDefault();
    const dimensions = Object.fromEntries(['materialGroup', 'plant', 'partnerGroup', 'taxCode'].filter((k) => f[k]).map((k) => [k, f[k]]));
    const items = components.filter((c) => amounts[c]).map((c) => ({ component: c, amount: parseAmount(amounts[c]) }));
    const r = await run(() => api.simulate({ businessEvent: f.businessEvent, companyCode: f.companyCode, postingDate: f.postingDate, currency: f.currency, partnerId: f.partnerId || null, dimensions, items }), 'Simulation finished. Nothing was posted.');
    if (r) setResult(r);
  };
  return (
    <Card title="Posting simulator">
      <form onSubmit={go} className="form-grid" aria-label="Posting simulator">
        <Field label="Business event"><select value={f.businessEvent} onChange={(e) => { setF({ ...f, businessEvent: e.target.value }); setAmounts({}); setResult(null); }}>{events.filter((e) => e.postable).map((e) => <option key={e.code} value={e.code}>{e.code}</option>)}</select></Field>
        <Field label="Company code"><select value={f.companyCode} onChange={set('companyCode')}>{companies.map((c) => <option key={c.code} value={c.code}>{c.code}</option>)}</select></Field>
        <Field label="Posting date"><input type="date" value={f.postingDate} onChange={set('postingDate')} /></Field>
        <Field label="Currency"><input value={f.currency} onChange={set('currency')} maxLength={3} /></Field>
        {ev?.lines.some((l) => l.subledger) && <Field label="Business partner number"><input value={f.partnerId} onChange={set('partnerId')} /></Field>}
        <Field label="Material group"><input value={f.materialGroup} onChange={set('materialGroup')} placeholder="optional" /></Field>
        <Field label="Plant"><input value={f.plant} onChange={set('plant')} placeholder="optional" /></Field>
        <Field label="Partner group"><input value={f.partnerGroup} onChange={set('partnerGroup')} placeholder="optional" /></Field>
        <Field label="Tax code"><input value={f.taxCode} onChange={set('taxCode')} placeholder="optional" /></Field>
        {components.map((c) => <Field key={c} label={`Amount ${c}`}><input inputMode="decimal" value={amounts[c] ?? ''} onChange={(e) => setAmounts({ ...amounts, [c]: e.target.value })} aria-label={`Amount ${c}`} /></Field>)}
        <div className="self-end"><button className="btn primary" disabled={st.busy}>Simulate</button></div>
      </form>
      <Feedback state={{ ...st, done: '' }} />
      {result && (
        <div aria-label="Simulation result">
          <div className={`alert ${result.ok ? 'ok' : 'error'}`} role="status">{result.ok ? 'This posting would succeed.' : <><strong>This posting would be rejected</strong><ul>{result.errors.map((e) => <li key={e}>{e}</li>)}</ul></>}</div>
          {result.lines.length > 0 && (
            <table className="tbl compact">
              <thead><tr><th>Side</th><th>Account key</th><th>Account</th><th className="r">Amount</th><th>Rule</th></tr></thead>
              <tbody>{result.lines.map((l, i) => (
                <tr key={i}><td>{l.side === 'D' ? 'Debit' : 'Credit'}</td><td className="mono">{l.accountKey}</td><td><span className="mono">{l.account}</span> {l.accountName}</td>
                  <td className="r"><Amt v={l.amount} /> {l.currency}</td><td className="small">#{l.ruleId} {l.ruleDescription}</td></tr>
              ))}</tbody>
            </table>
          )}
        </div>
      )}
    </Card>
  );
}

export default function Determination() {
  const { can } = useAuth();
  const events = useQuery(api.events, []);
  const rules = useQuery(() => api.rules(), []);
  const companies = useQuery(api.companies, []);
  const accounts = useQuery(() => api.accounts(''), []);
  const [event, setEvent] = useState('');
  const [run, st] = useAction();
  const blank = { eventCode: '', accountKey: '', companyCode: '*', materialGroup: '*', plant: '*', partnerGroup: '*', taxCode: '*', accountCode: '', description: '' };
  const [f, setF] = useState(blank);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const canEdit = can('fi.determination.update');
  const add = async (e) => {
    e.preventDefault();
    const created = await run(() => api.createRule(f), 'Rule saved. It applies to the next posting.');
    if (created) setF({ ...blank, eventCode: f.eventCode });
  };

  return (
    <>
      <PageHeader title="Account determination" subtitle="Which GL account a business event posts to: rules keyed by event, account key and dimensions. The most specific matching rule wins (company, then tax code, partner group, material group, plant)." />
      <Feedback state={st} />
      <Async q={events}>{(evs) => (
        <Async q={rules}>{(all) => {
          const shown = all.filter((r) => !event || r.eventCode === event);
          const evOf = Object.fromEntries(evs.map((e) => [e.code, e]));
          const postable = (accounts.data ?? []).filter((a) => !a.group && a.active);
          return (
            <>
              <Card title="Rules" right={<select value={event} onChange={(e) => setEvent(e.target.value)} aria-label="Filter by event"><option value="">All events</option>{evs.map((e) => <option key={e.code} value={e.code}>{e.code}</option>)}</select>}>
                <table className="tbl compact">
                  <thead><tr><th>Event</th><th>Account key</th>{DIMS.map(([, l]) => <th key={l}>{l}</th>)}<th>Account</th><th>Status</th><th /></tr></thead>
                  <tbody>
                    {shown.map((r) => (
                      <tr key={r.id} className={r.active ? '' : 'muted'}>
                        <td className="mono">{r.eventCode}</td><td className="mono">{r.accountKey}</td>
                        <td>{star(r.companyCode)}</td><td>{star(r.materialGroup)}</td><td>{star(r.plant)}</td><td>{star(r.partnerGroup)}</td><td>{star(r.taxCode)}</td>
                        <td className="mono">{r.accountCode}</td><td><Badge tone={r.active ? 'green' : 'gray'}>{r.active ? 'Active' : 'Off'}</Badge></td>
                        <td>{canEdit && <button className="btn ghost" onClick={() => run(() => api.updateRule(r.id, { active: !r.active }), r.active ? 'Rule switched off.' : 'Rule switched on.')}>{r.active ? 'Switch off' : 'Switch on'}</button>}</td>
                      </tr>
                    ))}
                    {shown.length === 0 && <tr><td colSpan={DIMS.length + 5} className="muted">No rules.</td></tr>}
                  </tbody>
                </table>
                <p className="muted small">Starter rules are DEMO mappings for the default chart of accounts; review them before going live. Rules are switched off rather than deleted, and every change is audited.</p>
              </Card>
              {canEdit && (
                <Card title="New rule">
                  <form onSubmit={add} className="form-grid" aria-label="New determination rule">
                    <Field label="Business event"><select value={f.eventCode} onChange={(e) => setF({ ...f, eventCode: e.target.value, accountKey: '' })}><option value="">Select…</option>{evs.map((e) => <option key={e.code} value={e.code}>{e.code}</option>)}</select></Field>
                    <Field label="Account key"><select value={f.accountKey} onChange={set('accountKey')}><option value="">Select…</option>{(evOf[f.eventCode]?.accountKeys ?? []).map((k) => <option key={k}>{k}</option>)}</select></Field>
                    {DIMS.map(([k, l]) => <Field key={k} label={`${l} (* = any)`}><input value={f[k]} onChange={set(k)} /></Field>)}
                    <Field label="GL account"><select value={f.accountCode} onChange={set('accountCode')}><option value="">Select…</option>{postable.map((a) => <option key={a.code} value={a.code}>{a.code} · {a.name}</option>)}</select></Field>
                    <Field label="Description" className="span2"><input value={f.description} onChange={set('description')} /></Field>
                    <div className="self-end"><button className="btn primary" disabled={st.busy || !f.eventCode || !f.accountKey || !f.accountCode}>Save rule</button></div>
                  </form>
                </Card>
              )}
              {can('fi.determination.simulate') && companies.data && companies.data.length > 0 && <Simulator events={evs} companies={companies.data} />}
            </>
          );
        }}</Async>
      )}</Async>
    </>
  );
}
