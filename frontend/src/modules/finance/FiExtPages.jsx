import { useState } from 'react';
import { Async, Badge, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useView } from './hooks.jsx';
import { useQuery, http } from '../../api.js';
import { showValue } from '../../docs/fields.js';

const money = (v) => showValue({ type: 'MONEY' }, v);

/** Result of an intercompany elimination run and the consolidated trial balance (FI-010). */
export function IcElimPanel({ doc }) {
  const ready = ['CALCULATED', 'RELEASED'].includes(doc.status);
  const q = useQuery(() => (ready ? http('GET', `/api/finance/consolidation/${encodeURIComponent(doc.number)}/trial-balance`) : Promise.resolve(null)), [doc.number, doc.status, doc.version]);
  if (!ready) return null;
  const pairs = doc.data?.pairs ?? [];
  return (
    <>
      <Card title="Intercompany reconciliation and eliminations">
        {pairs.length === 0 ? <Empty>No open intercompany balances at the date.</Empty> : (
          <table className="tbl compact" aria-label="Intercompany pairs">
            <thead><tr><th>Receivable in</th><th>Payable in</th><th>Currency</th><th className="r">Receivable</th><th className="r">Payable</th><th className="r">Eliminated</th><th className="r">Difference</th><th className="r">Eliminated (group)</th><th>Status</th></tr></thead>
            <tbody>{pairs.map((p, i) => (
              <tr key={i}><td>{p.receivableCompany}</td><td>{p.payableCompany}</td><td>{p.currency}</td><td className="r num">{money(p.receivable)}</td><td className="r num">{money(p.payable)}</td><td className="r num">{money(p.eliminated)}</td>
                <td className="r num">{money(p.difference)}</td><td className="r num">{money(p.eliminatedGroup)}</td><td><Badge tone={p.status === 'MATCHED' ? 'green' : 'red'}>{p.status}</Badge></td></tr>
            ))}</tbody>
          </table>
        )}
      </Card>
      <Card title="Consolidated trial balance">
        <Async q={q}>{(tb) => tb && (
          <>
            <p role="status" aria-label="Consolidation summary">In {tb.currency} as of {tb.asOf}: debit <strong className="num">{money(tb.totalDebit)}</strong>, credit <strong className="num">{money(tb.totalCredit)}</strong> {tb.balanced ? <Badge tone="green">Balanced</Badge> : <Badge tone="red">Out of balance</Badge>}; {tb.unmatchedPairs} pair(s) with a difference.</p>
            <table className="tbl compact" aria-label="Consolidated trial balance">
              <thead><tr><th>Account</th><th className="r">Before eliminations</th><th className="r">Eliminations</th><th className="r">Debit</th><th className="r">Credit</th></tr></thead>
              <tbody>{tb.rows.map((r) => <tr key={r.account}><td className="mono">{r.account}</td><td className="r num">{money(r.beforeEliminations)}</td><td className="r num">{money(r.eliminations)}</td><td className="r num">{money(r.debit)}</td><td className="r num">{money(r.credit)}</td></tr>)}</tbody>
            </table>
          </>
        )}</Async>
      </Card>
    </>
  );
}

/** Cash position and weekly forecast (FI-011). */
export function TreasuryPage() {
  const { company } = useView();
  const q = useQuery(() => http('GET', `/api/finance/treasury/position?company=${encodeURIComponent(company)}&asOf=${new Date().toISOString().slice(0, 10)}&weeks=8`), [company]);
  return (
    <>
      <PageHeader title="Treasury: cash position and forecast" subtitle="Book balance of the cash accounts set under Admin Console, Reference data (Treasury cash accounts), and eight weeks of expected receipts and payments from open items. Nothing is posted." />
      <Async q={q}>{(t) => (
        <>
          <Card title="Cash position">
            <p role="status" aria-label="Cash position">Company {t.company}, {t.currency}, as of {t.asOf}: <strong className="num">{money(t.cashPosition)}</strong>. Bank connection: <Badge tone={t.bankLive ? 'green' : 'gray'}>{t.bankConnection}</Badge></p>
            {!t.configured ? <Empty>No treasury cash accounts are configured for this company.</Empty> : (
              <table className="tbl compact" aria-label="Cash accounts">
                <thead><tr><th>Account</th><th>Name</th><th className="r">Book balance</th><th className="r">Bank balance</th><th className="r">Difference</th></tr></thead>
                <tbody>{t.accounts.map((a) => <tr key={a.account}><td className="mono">{a.account}</td><td>{a.name ?? ''}</td><td className="r num">{money(a.bookBalance)}</td><td className="r num">{a.bankBalance == null ? 'n/a' : money(a.bankBalance)}</td><td className="r num">{a.difference == null ? '' : money(a.difference)}</td></tr>)}</tbody>
              </table>
            )}
          </Card>
          <Card title="Weekly forecast">
            {t.warnings.map((w) => <div key={w} className="alert error" role="alert">{w}</div>)}
            <table className="tbl compact" aria-label="Cash forecast">
              <thead><tr><th>Week</th><th>From</th><th>To</th><th className="r">Inflow</th><th className="r">Outflow</th><th className="r">Closing</th></tr></thead>
              <tbody>{t.forecast.map((w) => <tr key={w.week}><td>{w.week}</td><td>{w.from}</td><td>{w.to}</td><td className="r num">{money(w.inflow)}</td><td className="r num">{money(w.outflow)}</td><td className="r num">{money(w.closing)} {w.belowMinimum && <Badge tone="red">below minimum</Badge>}</td></tr>)}</tbody>
            </table>
          </Card>
        </>
      )}</Async>
    </>
  );
}

/**
 * Tax engine skeleton (FI-008): status, configuration check and a calculation preview. No tax code, rate or rule ships with the product; they are entered under
 * Admin Console, Reference data (Tax codes, Tax rules) and signed off by the tax reviewer. Nothing is posted from this page.
 */
export function TaxPage() {
  const { company } = useView();
  const status = useQuery(() => http('GET', `/api/finance/tax/status?company=${encodeURIComponent(company)}`), [company]);
  const check = useQuery(() => http('GET', '/api/finance/tax/check'), []);
  const [form, setForm] = useState({ taxCode: '', date: new Date().toISOString().slice(0, 10), base: '', direction: 'OUTPUT' });
  const [result, setResult] = useState(null);
  const [errors, setErrors] = useState([]);
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value });
  async function calculate(e) {
    e.preventDefault();
    setResult(null); setErrors([]);
    try {
      setResult(await http('POST', '/api/finance/tax/calculate', { companyCode: company, taxCode: form.taxCode.trim(), date: form.date, base: Number(form.base), direction: form.direction }));
    } catch (x) { setErrors(x.errors ?? [String(x.message ?? x)]); }
  }
  return (
    <>
      <PageHeader title="Tax engine" subtitle="Structure only: tax codes and rules are configuration you enter (none ships), a calculation uses only the rules valid on the date and is refused when none exists. Nothing is posted from this page." />
      <Card title="Status">
        <Async q={status}>{(s) => (
          <>
            <p role="status" aria-label="Tax engine status">Company {s.company}: the tax engine is <Badge tone={s.engineEnabled ? 'green' : 'gray'}>{s.engineEnabled ? 'ON' : 'OFF'}</Badge>
              {' '}(setting fi.tax.engine_enabled; OFF means tax amounts are typed on documents). {s.taxCodes} tax code(s), {s.taxRules} tax rule(s). Rounding {s.rounding}. Transmission to external services: <Badge tone={s.transmissionEnabled ? 'amber' : 'gray'}>{s.transmissionEnabled ? 'ON' : 'OFF'}</Badge>.</p>
            <table className="tbl compact" aria-label="Installed tax service adapters">
              <thead><tr><th>Installed adapters</th></tr></thead>
              <tbody>{s.providers.map((p) => <tr key={p}><td>{p}</td></tr>)}</tbody>
            </table>
            <p className="muted">{s.note}</p>
          </>
        )}</Async>
      </Card>
      <Card title="Configuration check">
        <Async q={check}>{(rows) => rows.length === 0 ? <Empty>The configured tax codes and rules are consistent.</Empty> : (
          <table className="tbl compact" aria-label="Tax configuration findings">
            <thead><tr><th>Severity</th><th>Subject</th><th>Finding</th></tr></thead>
            <tbody>{rows.map((r, i) => <tr key={i}><td><Badge tone={r.severity === 'ERROR' ? 'red' : r.severity === 'WARNING' ? 'amber' : 'gray'}>{r.severity}</Badge></td><td className="mono">{r.subject}</td><td>{r.message}</td></tr>)}</tbody>
          </table>
        )}</Async>
      </Card>
      <Card title="Calculation preview">
        <form onSubmit={calculate} className="form-grid">
          <label>Tax code<input aria-label="Tax code" value={form.taxCode} onChange={set('taxCode')} required /></label>
          <label>Date<input type="date" aria-label="Calculation date" value={form.date} onChange={set('date')} required /></label>
          <label>Taxable base (minor units)<input type="number" min="0" aria-label="Taxable base" value={form.base} onChange={set('base')} required /></label>
          <label>Used on<select aria-label="Direction" value={form.direction} onChange={set('direction')}><option value="OUTPUT">Output (billing)</option><option value="INPUT">Input (vendor invoice)</option></select></label>
          <button className="btn" type="submit">Calculate</button>
        </form>
        {errors.map((m) => <div key={m} className="alert error" role="alert">{m}</div>)}
        {result && (
          <table className="tbl compact" aria-label="Calculation result">
            <thead><tr><th>Rule</th><th>Component</th><th>Jurisdiction</th><th className="r">Rate (bp)</th><th>Account key</th><th className="r">Tax</th></tr></thead>
            <tbody>
              {result.components.map((c) => <tr key={c.rule}><td className="mono">{c.rule}</td><td>{c.component}</td><td>{c.jurisdiction ?? ''}</td><td className="r num">{c.rateBp}</td><td className="mono">{c.determinationKey}</td><td className="r num">{money(c.taxMinor)}</td></tr>)}
              <tr className="total"><th colSpan={5}>Total on base {money(result.baseMinor)}</th><th className="r" aria-label="Total tax">{money(result.taxMinor)}</th></tr>
            </tbody>
          </table>
        )}
      </Card>
    </>
  );
}
