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
        {doc.data?.noPartners && <div className="alert amber" role="note" data-testid="ic-no-partners">{doc.data.note}</div>}
        {pairs.length === 0 ? <Empty>{doc.data?.noPartners ? 'Nothing to eliminate: no intercompany partner is configured.' : 'No open intercompany balances at the date.'}</Empty> : (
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
                <thead><tr><th>Account</th><th>Name</th><th className="r">Book balance</th><th className="r">Balance in account currency</th><th className="r">Bank balance</th><th className="r">Difference</th></tr></thead>
                <tbody>{t.accounts.map((a) => <tr key={a.account}><td className="mono">{a.account}</td><td>{a.name ?? ''}</td><td className="r num">{money(a.bookBalance)}</td><td className="r num">{a.currency ? `${a.currency} ${money(a.bookBalanceTxn)}` : ''}</td><td className="r num">{a.bankBalance == null ? 'n/a' : money(a.bankBalance)}</td><td className="r num">{a.difference == null ? '' : money(a.difference)}</td></tr>)}</tbody>
              </table>
            )}
          </Card>
          <Card title="Weekly forecast">
            {t.warnings.map((w) => <div key={w} className="alert error" role="alert">{w}</div>)}
            <table className="tbl compact" aria-label="Cash forecast">
              <thead><tr><th>Week</th><th>From</th><th>To</th><th className="r">Inflow (open items)</th><th className="r">Outflow (open items)</th>{t.commitmentsIncluded && <th className="r">Outflow (purchase commitments)</th>}{t.commitmentsIncluded && <th className="r">Inflow (commitments)</th>}<th className="r">Closing</th></tr></thead>
              <tbody>{t.forecast.map((w) => <tr key={w.week}><td>{w.week}</td><td>{w.from}</td><td>{w.to}</td><td className="r num">{money(w.inflow)}</td><td className="r num">{money(w.outflow)}</td>{t.commitmentsIncluded && <td className="r num">{money(w.commitmentOutflow)}</td>}{t.commitmentsIncluded && <td className="r num">{money(w.commitmentInflow)}</td>}<td className="r num">{money(w.closing)} {w.belowMinimum && <Badge tone="red">below minimum</Badge>}</td></tr>)}</tbody>
            </table>
            <p className="muted small" role="note">{t.basis}{t.commitmentsIncluded ? ` Commitments in the forecast: ${(t.commitments ?? []).map((c) => `${c.source} ${c.count} item(s), ${money(c.total)}${c.beyondHorizon ? `, ${c.beyondHorizon} beyond the horizon` : ''}`).join('; ') || 'none'}.` : ''}</p>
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

/**
 * TDS receivable (WP-02): status, configuration check, register of deductions, threshold counters, exceptions Finance has to decide and the Form 26AS match view. Read only: deductions are
 * posted by the cash application on a customer receipt, a 26AS confirmation or a write-off are document transitions with their own permissions. No rate ships with the product.
 */
export function TdsPage() {
  const { company } = useView();
  const c = encodeURIComponent(company);
  const status = useQuery(() => http('GET', `/api/finance/tds/status?company=${c}`), [company]);
  const check = useQuery(() => http('GET', '/api/finance/tds/check'), []);
  const register = useQuery(() => http('GET', `/api/finance/tds/register?company=${c}&direction=RECEIVABLE`), [company]);
  const exceptions = useQuery(() => http('GET', `/api/finance/tds/exceptions?company=${c}`), [company]);
  const taxYear = status.data?.taxYear;
  const positions = useQuery(() => (taxYear ? http('GET', `/api/finance/tds/positions?company=${c}&taxYear=${encodeURIComponent(taxYear)}`) : Promise.resolve([])), [company, taxYear]);
  const match = useQuery(() => http('GET', `/api/finance/tds/26as/match?company=${c}`), [company]);
  const payReg = useQuery(() => http('GET', `/api/finance/tds/register?company=${c}&direction=PAYABLE`), [company]);
  const [ex, setEx] = useState({ taxYear: '', quarter: '' });
  const [exMsg, setExMsg] = useState(null);
  async function download(e) {
    e.preventDefault();
    setExMsg(null);
    try {
      const r = await http('GET', `/api/finance/tds/payable/extract?company=${c}&taxYear=${encodeURIComponent(ex.taxYear)}${ex.quarter ? `&quarter=${ex.quarter}` : ''}`);
      const url = URL.createObjectURL(new Blob([r.csv], { type: 'text/csv' }));
      const a = document.createElement('a'); a.href = url; a.download = r.fileName; a.click(); URL.revokeObjectURL(url);
      setExMsg(`${r.label}: ${(() => { const ls = r.csv.trim().split('\n'); return ls.length - (ls[0].startsWith('TDS data extract') ? 2 : 1); })()} row(s) in ${r.fileName}`);
    } catch (x) { setExMsg(String(x.message ?? x)); }
  }
  const [form, setForm] = useState({ party: '', code: '', date: new Date().toISOString().slice(0, 10), gross: '', tax: '' });
  const [result, setResult] = useState(null);
  const [errors, setErrors] = useState([]);
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value });
  async function preview(e) {
    e.preventDefault();
    setResult(null); setErrors([]);
    try {
      setResult(await http('POST', '/api/finance/tds/preview', { companyCode: company, party: form.party.trim(), direction: 'RECEIVABLE', code: form.code.trim() || null, date: form.date, lines: [{ ref: 'preview', gross: Number(form.gross), tax: Number(form.tax || 0), taxKnown: true }] }));
    } catch (x) { setErrors(x.errors ?? [String(x.message ?? x)]); }
  }
  return (
    <>
      <PageHeader title="TDS receivable" subtitle="Tax deducted by customers from their payments. Mechanism only: the rate table is reference data your chartered accountant signs (none ships), a deduction outside the tolerance is never written off by the system, and nothing is filed from this page." />
      <Card title="Status">
        <Async q={status}>{(s) => (
          <>
            <p role="status" aria-label="TDS status">Company {s.company}: TDS handling is <Badge tone={s.enabled ? 'green' : 'gray'}>{s.enabled ? 'ON' : 'OFF'}</Badge> (setting fi.tds.enabled; OFF means customer receipts are applied exactly as before).
              {' '}{s.codes} code(s), {s.signedCodes} signed, {s.unsignedCodes} unsigned; {s.partyAssignments} party assignment(s); {s.certificates} certificate(s). Current {s.periodLabel === 'tax_year' ? 'tax year' : s.periodLabel}: {s.taxYear}, {s.quarter}. Open exceptions: {s.openExceptions}.</p>
            <p className="muted">{s.note}</p>
          </>
        )}</Async>
      </Card>
      <Card title="Configuration check">
        <Async q={check}>{(rows) => rows.length === 0 ? <Empty>The TDS configuration is consistent.</Empty> : (
          <table className="tbl compact" aria-label="TDS configuration findings">
            <thead><tr><th>Severity</th><th>Subject</th><th>Finding</th></tr></thead>
            <tbody>{rows.map((r, i) => <tr key={i}><td><Badge tone={r.severity === 'ERROR' ? 'red' : r.severity === 'WARNING' ? 'amber' : 'gray'}>{r.severity}</Badge></td><td className="mono">{r.subject}</td><td>{r.message}</td></tr>)}</tbody>
          </table>
        )}</Async>
      </Card>
      <Card title="Exceptions for Finance">
        <Async q={exceptions}>{(rows) => rows.length === 0 ? <Empty>No open TDS exceptions.</Empty> : (
          <table className="tbl compact" aria-label="TDS exceptions">
            <thead><tr><th>Exception</th><th>Customer</th><th>Receipt</th><th>Why</th><th className="r">Actual shortfall</th><th className="r">Expected</th><th>Detail</th></tr></thead>
            <tbody>{rows.map((d) => (
              <tr key={d.number}><td className="mono">{d.number}</td><td>{d.data.party}</td><td className="mono">{d.data.receiptNumber}</td><td><Badge tone="red">{d.data.reasonCode}</Badge></td>
                <td className="r num">{money(d.data.actualShortMinor)}</td><td className="r num">{money(d.data.expectedMinor)}</td><td>{d.data.note}</td></tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
      <Card title="TDS register (receivable)">
        <Async q={register}>{(rows) => rows.length === 0 ? <Empty>No TDS has been booked.</Empty> : (
          <table className="tbl compact" aria-label="TDS register">
            <thead><tr><th>Entry</th><th>Customer</th><th>Code</th><th>Section</th><th>Tax year</th><th>Qtr</th><th>Invoice</th><th>Receipt</th><th className="r">Base</th><th className="r">Deducted</th><th>Certificate</th><th>Status</th></tr></thead>
            <tbody>{rows.map((r) => (
              <tr key={r.entry}><td className="mono">{r.entry}</td><td>{r.party}</td><td className="mono">{r.code}</td><td>{r.sectionRef}</td><td>{r.taxYear}</td><td>{r.quarter}</td><td className="mono">{r.invoice}</td><td className="mono">{r.receipt}</td>
                <td className="r num">{money(r.baseMinor)}</td><td className="r num">{money(r.deductedMinor)}</td><td>{r.certificateReceived ? 'Received' : 'Not received'}</td><td><Badge tone={r.status === 'OPEN' ? 'amber' : r.status === 'MATCHED_26AS' ? 'green' : 'gray'}>{r.status}</Badge></td></tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
      <Card title="Threshold counters">
        <Async q={positions}>{(rows) => rows.length === 0 ? <Empty>No payments counted yet in this tax year.</Empty> : (
          <table className="tbl compact" aria-label="TDS threshold counters">
            <thead><tr><th>Customer</th><th>Code</th><th className="r">Payments so far (base)</th><th className="r">Deducted</th><th className="r">Aggregate threshold</th><th className="r">Left before it applies</th></tr></thead>
            <tbody>{rows.map((p) => <tr key={p.party + p.code}><td>{p.party}</td><td className="mono">{p.code}</td><td className="r num">{money(p.ytdBaseMinor)}</td><td className="r num">{money(p.ytdDeductedMinor)}</td><td className="r num">{money(p.thresholdAggregateMinor)}</td><td className="r num">{money(p.remainingToThresholdMinor)}</td></tr>)}</tbody>
          </table>
        )}</Async>
      </Card>
      <Card title="Form 26AS match">
        <Async q={match}>{(rows) => rows.length === 0 ? <Empty>No deduction is waiting for a Form 26AS match.</Empty> : (
          <table className="tbl compact" aria-label="Form 26AS match view">
            <thead><tr><th>Entry</th><th>Customer</th><th>Section</th><th className="r">Deducted</th><th>Result</th><th>Candidate rows</th></tr></thead>
            <tbody>{rows.map((r) => <tr key={r.entry}><td className="mono">{r.entry}</td><td>{r.party}</td><td>{r.sectionRef}</td><td className="r num">{money(r.deductedMinor)}</td><td><Badge tone={r.result === 'UNIQUE' ? 'green' : r.result === 'AMBIGUOUS' ? 'amber' : 'gray'}>{r.result}</Badge></td><td>{r.candidates.map((x) => x.row).join(', ')}</td></tr>)}</tbody>
          </table>
        )}</Async>
        <p className="muted">A match is confirmed one entry at a time (TDS entry, Confirm a Form 26AS match). An ambiguous result is never guessed.</p>
      </Card>
      <Card title="TDS payable (withheld from vendor payments)">
        <Async q={payReg}>{(rows) => rows.length === 0 ? <Empty>Nothing has been withheld from a vendor payment (setting fi.tds.payable_enabled).</Empty> : (
          <table className="tbl compact" aria-label="TDS payable register">
            <thead><tr><th>Entry</th><th>Vendor</th><th>Code</th><th>Section</th><th>Tax year</th><th>Qtr</th><th>Payment run</th><th className="r">Base</th><th className="r">Withheld</th><th>Challan</th><th>Status</th></tr></thead>
            <tbody>{rows.map((r) => (
              <tr key={r.entry}><td className="mono">{r.entry}</td><td>{r.party}</td><td className="mono">{r.code}</td><td>{r.sectionRef}</td><td>{r.taxYear}</td><td>{r.quarter}</td><td className="mono">{r.receipt}</td>
                <td className="r num">{money(r.baseMinor)}</td><td className="r num">{money(r.deductedMinor)}</td><td className="mono">{r.challan ?? 'Not deposited'}</td><td><Badge tone={r.status === 'OPEN' ? 'amber' : 'gray'}>{r.status}</Badge></td></tr>
            ))}</tbody>
          </table>
        )}</Async>
        <form onSubmit={download} className="form-grid">
          <label>Tax year<input aria-label="Extract tax year" value={ex.taxYear} onChange={(e) => setEx({ ...ex, taxYear: e.target.value })} placeholder="2026-27" required /></label>
          <label>Quarter (blank = all)<select aria-label="Extract quarter" value={ex.quarter} onChange={(e) => setEx({ ...ex, quarter: e.target.value })}><option value="">All</option><option>Q1</option><option>Q2</option><option>Q3</option><option>Q4</option></select></label>
          <button className="btn" type="submit">Download data extract for your filing tool</button>
        </form>
        {exMsg && <p role="status" aria-label="TDS extract result">{exMsg}</p>}
        <p className="muted">A plain data extract: it is not a return, it is not validated and it makes no claim about any file layout. Deposits are recorded as TDS challans and cannot exceed the open payable of their section and quarter.</p>
      </Card>
      <Card title="Calculation preview">
        <form onSubmit={preview} className="form-grid">
          <label>Customer<input aria-label="TDS customer" value={form.party} onChange={set('party')} required /></label>
          <label>TDS code (blank = the customer's)<input aria-label="TDS code" value={form.code} onChange={set('code')} /></label>
          <label>Date<input type="date" aria-label="TDS date" value={form.date} onChange={set('date')} required /></label>
          <label>Invoice gross (minor units)<input type="number" min="0" aria-label="Invoice gross" value={form.gross} onChange={set('gross')} required /></label>
          <label>of which tax shown separately<input type="number" min="0" aria-label="Invoice tax" value={form.tax} onChange={set('tax')} /></label>
          <button className="btn" type="submit">Calculate</button>
        </form>
        {errors.map((m) => <div key={m} className="alert error" role="alert">{m}</div>)}
        {result && (
          <p role="status" aria-label="TDS preview result">{result.applicable ? `Deduction ${money(result.deductedMinor)} on base ${money(result.baseMinor)} at ${result.rateBp} bp (${result.code}, ${result.sectionRef}).` : (result.refused ? `Refused: ${result.reason}` : `No deduction: ${result.reason ?? 'not applicable'}`)}
            {result.thresholdCrossedOnThisPayment ? ' This payment crosses the aggregate threshold.' : ''}</p>
        )}
      </Card>
    </>
  );
}
