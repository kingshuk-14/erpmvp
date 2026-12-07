import { useState } from 'react';
import { api, useQuery } from '../api.js';
import { org } from '../platform/platformApi.js';
import { Async, Badge, Card, PageHeader } from '../components/ui.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { Feedback, Field, useAction } from './common.jsx';

const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];

/** Switches Finance on for company codes of the organisation structure: group currency, fiscal-year start, chart assignment. */
export default function FinanceSetup() {
  const { can } = useAuth();
  const companies = useQuery(api.companies, []);
  const orgUnits = useQuery(() => (can('org.unit.read') ? org.units('COMPANY_CODE') : Promise.resolve([])), []);
  const [run, st] = useAction();
  const blank = { companyCode: '', groupCurrency: '', fyStartMonth: 4, firstFiscalYear: new Date().getFullYear(), copyChartFrom: '', retainedEarningsAccount: '320200' };
  const [f, setF] = useState(blank);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const enable = async (e) => {
    e.preventDefault();
    const body = { ...f, groupCurrency: f.groupCurrency || null, copyChartFrom: f.copyChartFrom || null, fyStartMonth: Number(f.fyStartMonth), firstFiscalYear: Number(f.firstFiscalYear) };
    const created = await run(() => api.enableCompany(body), `Finance switched on for company code ${f.companyCode}.`);
    if (created) setF(blank);
  };
  const setUp = new Set((companies.data ?? []).map((c) => c.code));
  const available = (orgUnits.data ?? []).filter((u) => !setUp.has(u.code) && u.active !== false);

  return (
    <>
      <PageHeader title="Finance setup" subtitle="Switch Finance on for a company code: ledger currency comes from the organisation record; group currency, fiscal-year start and chart of accounts are set here." />
      <Feedback state={st} />
      <Card title="Company codes in Finance">
        <Async q={companies}>{(rows) => (
          <table className="tbl compact">
            <thead><tr><th>Company code</th><th>Local (ledger) currency</th><th>Group currency</th><th>Fiscal year starts</th><th>Retained earnings account</th></tr></thead>
            <tbody>
              {rows.map((c) => (
                <tr key={c.code}><td className="mono">{c.code}</td><td>{c.localCurrency}</td><td>{c.groupCurrency}{c.groupCurrency !== c.localCurrency && <> <Badge tone="brown">converted</Badge></>}</td>
                  <td>{MONTHS[c.fyStartMonth - 1]}</td><td className="mono">{c.retainedEarningsAccount}</td></tr>
              ))}
              {rows.length === 0 && <tr><td colSpan="5" className="muted">Finance is not switched on for any company code you may access.</td></tr>}
            </tbody>
          </table>
        )}</Async>
      </Card>
      {can('fi.company.create') && (
        <Card title="Switch Finance on for a company code">
          <form onSubmit={enable} className="form-grid" aria-label="Enable Finance for a company code">
            <Field label="Company code">
              {available.length > 0
                ? <select value={f.companyCode} onChange={set('companyCode')}><option value="">Select…</option>{available.map((u) => <option key={u.code} value={u.code}>{u.code} · {u.name} ({u.currency})</option>)}</select>
                : <input value={f.companyCode} onChange={set('companyCode')} placeholder="Code from Organisation" />}
            </Field>
            <Field label="Group currency (blank = same as local)"><input value={f.groupCurrency} onChange={set('groupCurrency')} maxLength={3} placeholder="e.g. EUR" /></Field>
            <Field label="Fiscal year starts in"><select value={f.fyStartMonth} onChange={set('fyStartMonth')}>{MONTHS.map((m, i) => <option key={m} value={i + 1}>{m}</option>)}</select></Field>
            <Field label="First fiscal year (start year)"><input type="number" value={f.firstFiscalYear} onChange={set('firstFiscalYear')} /></Field>
            <Field label="Copy chart of accounts from"><select value={f.copyChartFrom} onChange={set('copyChartFrom')}><option value="">All accounts</option>{(companies.data ?? []).map((c) => <option key={c.code} value={c.code}>{c.code}</option>)}</select></Field>
            <Field label="Retained earnings account"><input value={f.retainedEarningsAccount} onChange={set('retainedEarningsAccount')} maxLength={6} /></Field>
            <div className="self-end"><button className="btn primary" disabled={st.busy || !f.companyCode}>Switch on</button></div>
          </form>
          <p className="muted small">The ledger currency cannot change once postings exist. The company code must already exist under Organisation.</p>
        </Card>
      )}
    </>
  );
}
