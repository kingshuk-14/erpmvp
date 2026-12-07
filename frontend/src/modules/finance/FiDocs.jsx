import { useState } from 'react';
import { Async, Amt, Badge, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { fiAssets, fiAr, fiBank, fiAging, fiClose } from '../../docs/docApi.js';
import { useView } from './hooks.jsx';
import { showValue } from '../../docs/fields.js';
import { IcElimPanel } from './FiExtPages.jsx';

export function AssetRegister() {
  const { company } = useView();
  const q = useQuery(() => fiAssets.register(company), [company]);
  return (
    <>
      <PageHeader title="Asset register" subtitle="Cost, revaluation, accumulated depreciation and net book value per asset. Book 2 (US GAAP) is tracked in the sub-ledger only." />
      <Card>
        <Async q={q}>{(r) => r.rows.length === 0 ? <Empty>No assets in company {company}.</Empty> : (
          <table className="tbl compact" aria-label="Asset register">
            <thead><tr><th>Asset</th><th>Description</th><th>Class</th><th>Status</th><th className="r">Cost</th><th className="r">Revaluation</th><th className="r">Accumulated depreciation</th><th className="r">Net book value</th><th className="r">NBV book 2</th></tr></thead>
            <tbody>
              {r.rows.map((a) => <tr key={a.asset}><td className="mono">{a.asset}</td><td>{a.description}</td><td>{a.assetClass}</td><td><Badge tone={a.status === 'ACTIVE' ? 'green' : 'gray'}>{a.status}</Badge></td>
                <td className="r"><Amt v={a.cost} /></td><td className="r"><Amt v={a.revaluation} /></td><td className="r"><Amt v={a.accumulated} /></td><td className="r"><Amt v={a.netBookValue} /></td><td className="r"><Amt v={a.netBookValue2} /></td></tr>)}
              <tr><th colSpan={4}>Total</th><th className="r"><Amt v={r.totalCost} /></th><th /><th className="r"><Amt v={r.totalAccumulated} /></th><th className="r"><Amt v={r.totalNetBookValue} /></th><th /></tr>
            </tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

export function CustomerStatement() {
  const { company } = useView();
  const [customer, setCustomer] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState(new Date().toISOString().slice(0, 10));
  const q = useQuery(() => (customer.trim() ? fiAr.statement(company, customer.trim(), from || undefined, to) : Promise.resolve(null)), [company, customer, from, to]);
  const m = (v) => showValue({ type: 'MONEY' }, v);
  return (
    <>
      <PageHeader title="Customer account statement" subtitle="Balance forward, the items of the period with a running balance, open items with days overdue and any dunning block. Structure and arithmetic only: no letter text, interest or fee." />
      <Card>
        <div className="form-grid">
          <label>Customer<input aria-label="Customer" value={customer} onChange={(e) => setCustomer(e.target.value)} placeholder="Customer number" /></label>
          <label>From (optional)<input type="date" aria-label="From" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
          <label>Statement date<input type="date" aria-label="Statement date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
        </div>
      </Card>
      {!customer.trim() ? <Card><Empty>Enter a customer number.</Empty></Card> : (
        <Async q={q}>{(r) => r && (
          <>
            {r.customerDunningBlock && <div className="alert" role="status">Dunning is blocked for this customer: {r.customerDunningBlock}</div>}
            <Card title="Balance">
              <table className="tbl compact" aria-label="Statement lines">
                <thead><tr><th>Date</th><th>Document</th><th>Status</th><th className="r">Debit</th><th className="r">Credit</th><th className="r">Balance</th></tr></thead>
                <tbody>
                  <tr><td colSpan={5}>Opening balance</td><td className="r num">{m(r.openingBalance)}</td></tr>
                  {r.lines.map((l, i) => <tr key={i}><td>{l.date}</td><td className="mono">{l.document}</td><td>{l.status}</td><td className="r num">{l.amount >= 0 ? m(l.amount) : ''}</td><td className="r num">{l.amount < 0 ? m(-l.amount) : ''}</td><td className="r num">{m(l.balance)}</td></tr>)}
                  <tr className="total"><th colSpan={3}>Closing balance ({r.currency})</th><th className="r">{m(r.totalDebits)}</th><th className="r">{m(-r.totalCredits)}</th><th className="r" aria-label="Closing balance">{m(r.closingBalance)}</th></tr>
                </tbody>
              </table>
            </Card>
            <Card title="Open items">
              {r.openItems.length === 0 ? <Empty>No open items.</Empty> : (
                <table className="tbl compact" aria-label="Statement open items">
                  <thead><tr><th>Document</th><th>Date</th><th>Due</th><th className="r">Days overdue</th><th className="r">Open amount</th><th>Dunning</th></tr></thead>
                  <tbody>{r.openItems.map((o) => <tr key={o.document}><td className="mono">{o.document}</td><td>{o.date}</td><td>{o.dueDate ?? ''}</td><td className="r">{o.daysOverdue}</td><td className="r num">{m(o.residual)}</td>
                    <td>{o.dunningBlocked ? <Badge tone="amber" title={o.blockReason}>Blocked: {o.blockReason}</Badge> : ''}</td></tr>)}</tbody>
                </table>
              )}
              <p className="muted small">Open items show the state of clearing today. Overdue {m(r.overdueAmount)}; unapplied credits {m(r.unappliedCredits)}; blocked from dunning {m(r.dunningBlockedAmount)}.{r.reconciled === true ? ' The closing balance equals the open items.' : ''}</p>
              <table className="tbl compact" aria-label="Statement ageing">
                <thead><tr>{r.buckets.map((b) => <th key={b} className="r">{b}</th>)}</tr></thead>
                <tbody><tr>{r.bucketAmounts.map((a, i) => <td key={i} className="r num">{m(a)}</td>)}</tr></tbody>
              </table>
            </Card>
          </>
        )}</Async>
      )}
    </>
  );
}

export function AgingReport({ type }) {
  const { company } = useView();
  const [asOf, setAsOf] = useState(new Date().toISOString().slice(0, 10));
  const [buckets, setBuckets] = useState('30,60,90');
  const q = useQuery(() => fiAging.report(company, type, asOf, buckets), [company, type, asOf, buckets]);
  const m = (v) => showValue({ type: 'MONEY' }, v);
  return (
    <>
      <PageHeader title={type === 'AR' ? 'Receivables ageing' : 'Payables ageing'} subtitle="Open items by days past due (item date plus the configured payment term). Credits are shown apart, never netted into a bucket." />
      <Card>
        <div className="form-grid">
          <label>Key date<input type="date" aria-label="Key date" value={asOf} onChange={(e) => setAsOf(e.target.value)} /></label>
          <label>Bucket limits (days)<input aria-label="Bucket limits" value={buckets} onChange={(e) => setBuckets(e.target.value)} /></label>
        </div>
        <Async q={q}>{(r) => r.rows.length === 0 ? <Empty>No open items.</Empty> : (
          <table className="tbl compact" aria-label="Ageing">
            <thead><tr><th>Partner</th>{r.labels.map((l) => <th key={l} className="r">{l}</th>)}<th className="r">Credits</th><th className="r">Total</th></tr></thead>
            <tbody>
              {r.rows.map((x) => <tr key={x.partner}><td className="mono">{x.partner}</td>{x.buckets.map((b, i) => <td key={i} className="r num">{m(b)}</td>)}<td className="r num">{m(x.credits)}</td><td className="r num">{m(x.total)}</td></tr>)}
              <tr className="total"><th>Total</th>{r.totalBuckets.map((b, i) => <th key={i} className="r">{m(b)}</th>)}<th className="r">{m(r.totalCredits)}</th><th className="r">{m(r.total)}</th></tr>
            </tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

function DepreciationPreview({ doc }) {
  const { can } = useAuth();
  const [shown, setShown] = useState(false);
  const q = useQuery(() => (shown ? fiAssets.preview(doc.companyCode, doc.data.period) : Promise.resolve(null)), [shown, doc.number]);
  if (doc.status !== 'DRAFT' || !can('fi.asset.depreciate')) return null;
  return (
    <Card title="Preview" right={<button className="btn" onClick={() => setShown(true)}>Show what this run would depreciate</button>}>
      {!shown ? <p className="muted">Nothing is booked by the preview.</p> : (
        <Async q={q}>{(lines) => lines.length === 0 ? <Empty>Nothing to depreciate for this period.</Empty> : (
          <table className="tbl compact" aria-label="Depreciation preview"><thead><tr><th>Asset</th><th>Class</th><th className="r">Months</th><th className="r">Book 1</th><th className="r">Book 2</th></tr></thead>
            <tbody>{lines.map((l) => <tr key={l.asset}><td className="mono">{l.asset}</td><td>{l.assetClass}</td><td className="r">{l.months}</td><td className="r"><Amt v={l.book1} /></td><td className="r"><Amt v={l.book2} /></td></tr>)}</tbody></table>
        )}</Async>
      )}
    </Card>
  );
}

function Proposal({ doc }) {
  const pay = doc.data.payments ?? [];
  const skipped = doc.data.skipped ?? [];
  if (pay.length === 0 && skipped.length === 0) return null;
  return (
    <Card title={doc.status === 'POSTED' ? 'Payments made' : 'Proposed payments'}>
      <table className="tbl compact" aria-label="Payments">
        <thead><tr><th>Vendor</th><th className="r">Due invoices</th><th className="r">Days overdue</th><th className="r">Amount</th><th>Currency</th></tr></thead>
        <tbody>{pay.map((p) => <tr key={p.vendor}><td className="mono">{p.vendor}</td><td className="r">{p.invoices}</td><td className="r">{p.daysOverdue}</td><td className="r num">{showValue({ type: 'MONEY' }, p.amount)}</td><td>{p.currency}</td></tr>)}</tbody>
      </table>
      {skipped.length > 0 && <div className="alert error" role="status"><strong>Left out of the proposal</strong><ul>{skipped.map((s) => <li key={s.vendor + s.currency}>{s.vendor} ({s.currency}): {s.reason}</li>)}</ul></div>}
      <p className="muted small">Payment terms: {doc.data.termsDays ?? '?'} days from the invoice date (Admin Console, Configuration items fi.ap.payment_terms_days). No bank file is produced yet.</p>
    </Card>
  );
}

function CashSuggestions({ doc }) {
  const { can } = useAuth();
  const q = useQuery(() => fiAr.suggestions(doc.companyCode, doc.partnerId, doc.amount, doc.data.bankReference ?? ''), [doc.number, doc.version]);
  if (doc.status !== 'POSTED' || !can('fi.open_item.read')) return null;
  const applications = doc.data.applications ?? [];
  return (
    <Card title="Cash application">
      <p className="muted small">Unapplied amount on account: <span className="num">{showValue({ type: 'MONEY' }, doc.data.unapplied ?? 0)}</span>. Suggestions are rule-based (exact amount, document numbers in the remittance text, oldest first), not a trained model.</p>
      <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No open invoices for this customer.</Empty> : (
        <table className="tbl compact" aria-label="Suggestions">
          <thead><tr><th>Rule</th><th>FI documents</th><th className="r">Covers</th><th>Confidence</th></tr></thead>
          <tbody>{rows.map((r) => <tr key={r.rule}><td>{r.rule}</td><td className="mono">{r.documents.join(', ')}</td><td className="r num">{showValue({ type: 'MONEY' }, r.covers)}</td><td>{r.confidence}</td></tr>)}</tbody>
        </table>
      )}</Async>
      {applications.length > 0 && (
        <table className="tbl compact" aria-label="Applications">
          <thead><tr><th>Cleared FI documents</th><th className="r">Applied</th><th>By</th></tr></thead>
          <tbody>{applications.map((a, i) => <tr key={i}><td className="mono">{(a.documents ?? []).join(', ')}</td><td className="r num">{showValue({ type: 'MONEY' }, a.applied)}</td><td>{a.by}</td></tr>)}</tbody>
        </table>
      )}
    </Card>
  );
}

function DunningNotices({ doc }) {
  const rows = doc.data.notices ?? [];
  if (doc.status === 'DRAFT') return null;
  return (
    <Card title="Proposed notices">
      {rows.length === 0 ? <Empty>No customer is overdue far enough for a level of this procedure, or every overdue one is blocked.</Empty> : (
        <table className="tbl compact" aria-label="Notices">
          <thead><tr><th>Customer</th><th className="r">Level</th><th className="r">Overdue amount</th><th className="r">Days overdue</th><th className="r">Fee (not posted)</th><th>Notice text</th></tr></thead>
          <tbody>{rows.map((n) => <tr key={n.customer}><td className="mono">{n.customer}</td><td className="r">{n.level}</td><td className="r num">{showValue({ type: 'MONEY' }, n.overdueAmount)}</td><td className="r">{n.daysOverdue}</td><td className="r num">{showValue({ type: 'MONEY' }, n.fee ?? 0)}</td><td>{n.noticeText ?? ''}</td></tr>)}</tbody>
        </table>
      )}
      {(doc.data.blockedCustomers ?? []).length > 0 && (
        <table className="tbl compact" aria-label="Blocked customers">
          <caption>Customers held back by a dunning block</caption>
          <thead><tr><th>Customer</th><th className="r">Level reached</th><th className="r">Overdue amount</th><th>Reason</th></tr></thead>
          <tbody>{doc.data.blockedCustomers.map((b) => <tr key={b.customer}><td className="mono">{b.customer}</td><td className="r">{b.level}</td><td className="r num">{showValue({ type: 'MONEY' }, b.overdueAmount)}</td><td>{b.reason}</td></tr>)}</tbody>
        </table>
      )}
      {(doc.data.blockedItems ?? []).length > 0 && (
        <table className="tbl compact" aria-label="Blocked invoices">
          <caption>Invoices left out by a dunning block</caption>
          <thead><tr><th>Customer</th><th>Document</th><th className="r">Amount</th><th>Reason</th></tr></thead>
          <tbody>{doc.data.blockedItems.map((b) => <tr key={b.document}><td className="mono">{b.customer}</td><td className="mono">{b.document}</td><td className="r num">{showValue({ type: 'MONEY' }, b.amount)}</td><td>{b.reason}</td></tr>)}</tbody>
        </table>
      )}
      <p className="muted small">Structure only: the wording and fees come from the dunning levels you configure; nothing is posted and no letter is produced.</p>
    </Card>
  );
}

function BankLines({ doc }) {
  const lines = doc.data.stmtLines ?? [];
  const q = useQuery(() => (doc.status === 'IMPORTED' ? fiBank.position(doc.companyCode) : Promise.resolve(null)), [doc.number, doc.version]);
  if (lines.length === 0) return null;
  const tone = { MATCHED: 'green', PARKED: 'amber', OPEN: 'red' };
  return (
    <>
      <Card title="Statement lines">
        <table className="tbl compact" aria-label="Statement lines">
          <thead><tr><th>#</th><th>Date</th><th>Reference</th><th>Description</th><th className="r">Amount</th><th>Status</th><th>Book item / reason</th></tr></thead>
          <tbody>{lines.map((l) => <tr key={l.n}><td>{l.n}</td><td>{l.date}</td><td>{l.reference}</td><td>{l.description}</td><td className="r num">{showValue({ type: 'MONEY' }, l.amount)}</td>
            <td><Badge tone={tone[l.status] ?? 'gray'}>{l.status}</Badge></td><td className="mono">{l.item ? `${l.item} (${l.rule})` : l.reason ?? l.hint ?? ''}</td></tr>)}</tbody>
        </table>
        <p className="muted small">Matching is rule-based (reference text, then exact amount within the date tolerance fi.bank.match_days). Nothing is posted by reconciliation; bank charges and other lines without a book document are parked for the accountant. Bank formats such as MT940 are not imported (approval A-28).</p>
      </Card>
      {doc.status === 'IMPORTED' && (
        <Card title="Posted receipts and payments not yet on a statement">
          <Async q={q}>{(p) => !p ? null : p.outstandingBookItems.length === 0 ? <Empty>Every posted receipt and payment is on a statement.</Empty> : (
            <table className="tbl compact" aria-label="Outstanding book items">
              <thead><tr><th>Book item</th><th>Party</th><th>Date</th><th className="r">Amount</th></tr></thead>
              <tbody>{p.outstandingBookItems.map((o) => <tr key={o.item}><td className="mono">{o.item}</td><td>{o.party}</td><td>{o.date}</td><td className="r num">{showValue({ type: 'MONEY' }, o.amount)}</td></tr>)}</tbody>
            </table>
          )}</Async>
        </Card>
      )}
    </>
  );
}

function VendorStatementResults({ doc }) {
  const rows = doc.data.results ?? [];
  const sum = doc.data.summary;
  if (!sum) return null;
  const tone = { MATCHED: 'green', CLEARED_IN_BOOKS: 'amber', AMOUNT_DIFFERS: 'red', NOT_IN_BOOKS: 'red' };
  const m = (v) => showValue({ type: 'MONEY' }, v);
  return (
    <Card title="Comparison with our open items">
      <table className="tbl compact" aria-label="Vendor statement results">
        <thead><tr><th>Reference</th><th>Date</th><th className="r">Vendor shows</th><th className="r">We show</th><th>Result</th><th>FI document</th></tr></thead>
        <tbody>{rows.map((r) => <tr key={r.n}><td className="mono">{r.reference}</td><td>{r.date}</td><td className="r num">{m(r.statementAmount)}</td><td className="r num">{r.bookAmount == null ? '' : m(r.bookAmount)}</td><td><Badge tone={tone[r.result] ?? 'gray'}>{r.result}</Badge></td><td className="mono">{r.fiDocument ?? ''}</td></tr>)}</tbody>
      </table>
      {(doc.data.notOnStatement ?? []).length > 0 && (
        <table className="tbl compact" aria-label="Open on our side only">
          <thead><tr><th>We owe, vendor does not list</th><th>Reference</th><th>Date</th><th className="r">Amount</th></tr></thead>
          <tbody>{doc.data.notOnStatement.map((r) => <tr key={r.fiDocument}><td className="mono">{r.fiDocument}</td><td>{r.reference}</td><td>{r.date}</td><td className="r num">{m(r.bookAmount)}</td></tr>)}</tbody>
        </table>
      )}
      <p className="muted small">Vendor statement total <span className="num">{m(sum.statementTotal)}</span>; our open payables <span className="num">{m(sum.bookOpenTotal)}</span>; difference <span className="num">{m(sum.difference)}</span>, unexplained <span className="num">{m(sum.unexplained)}</span>. Nothing is posted by this comparison.</p>
    </Card>
  );
}

function CloseTasks({ doc }) {
  const tasks = doc.data.tasks ?? [];
  const q = useQuery(() => fiClose.analytics(doc.companyCode), [doc.number, doc.version]);
  if (tasks.length === 0) return null;
  const tone = { OPEN: 'gray', DONE: 'green', FAILED: 'red', SKIPPED: 'amber' };
  return (
    <>
      <Card title="Checklist">
        <table className="tbl compact" aria-label="Close tasks">
          <thead><tr><th>#</th><th>Task</th><th>Kind</th><th>Owner</th><th>Status</th><th>Result</th><th>By</th></tr></thead>
          <tbody>{tasks.map((t) => <tr key={t.no}><td>{t.no}</td><td>{t.name}</td><td>{t.kind}</td><td>{t.owner ?? ''}</td><td><Badge tone={tone[t.status] ?? 'gray'}>{t.status}</Badge></td><td>{t.message}</td><td>{t.doneBy ?? ''}</td></tr>)}</tbody>
        </table>
        <p className="muted small">Automatic checks read the ledger; manual tasks are signed off by their owner. The period can be closed only when every task is done or skipped with a reason.</p>
      </Card>
      {(doc.data.accruals ?? []).length > 0 && (
        <Card title="Accrual and deferral journals">
          <table className="tbl compact" aria-label="Accrual journals">
            <thead><tr><th>Template</th><th>Entry</th><th className="r">Amount</th><th>Reversal</th></tr></thead>
            <tbody>{doc.data.accruals.map((a) => <tr key={a.template}><td className="mono">{a.template}</td><td className="mono">{a.entry}</td><td className="r num">{showValue({ type: 'MONEY' }, a.amount)}</td><td className="mono">{a.reversal ?? 'none'}</td></tr>)}</tbody>
          </table>
        </Card>
      )}
      <Card title="Close-cycle analytics">
        <Async q={q}>{(a) => (
          <p className="small" aria-label="Close analytics">Closed checklists: <span className="num">{a.closedRuns}</span>; open: <span className="num">{a.openRuns}</span>; average duration <span className="num">{Math.round(a.averageMinutes)}</span> min; longest <span className="num">{a.longestMinutes}</span> min.</p>
        )}</Async>
      </Card>
    </>
  );
}

export const fiExtras = (doc, type) => {
  if (type.kind === 'CLOSERUN') return <CloseTasks doc={doc} />;
  if (type.kind === 'CUSTRECEIPT') return <CashSuggestions doc={doc} />;
  if (type.kind === 'DUNNINGRUN') return <DunningNotices doc={doc} />;
  if (type.kind === 'DEPRUN') return <DepreciationPreview doc={doc} />;
  if (type.kind === 'PAYRUN') return <Proposal doc={doc} />;
  if (type.kind === 'VENDSTMT') return <VendorStatementResults doc={doc} />;
  if (type.kind === 'BANKSTMT') return <BankLines doc={doc} />;
  if (type.kind === 'ICELIM') return <IcElimPanel doc={doc} />;
  return null;
};
