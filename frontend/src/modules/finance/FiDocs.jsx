import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Async, Amt, Badge, Button, Card, DataTable, Dialog, Empty, ErrorState, KpiTile, TileGrid, NotConfigured, PageHeader, StatusChip } from '../../components/ui.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { parseAmount } from './money.js';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { BASES, docs, fiAssets, fiAr, fiBank, fiAging, fiClose, reference } from '../../docs/docApi.js';
import { useView } from './hooks.jsx';
import { showValue } from '../../docs/fields.js';
import { IcElimPanel } from './FiExtPages.jsx';
import { FxBox, RealisedFxBox } from '../../docs/FxBox.jsx';

/**
 * Asset register (FI-004): cost, revaluation, accumulated depreciation and net book value per asset in both books, assets waiting to be capitalised, and the capitalise and
 * dispose actions. Book 1 is posted to the ledger; book 2 (US GAAP) is tracked in the sub-ledger only and is never posted. No rate and no useful life ships with the product.
 */
const fiDocs = docs(BASES.fi);

export function AssetRegister() {
  const { company } = useView();
  const { can } = useAuth();
  const [status, setStatus] = useState('');
  const [disposing, setDisposing] = useState(null);
  const [dispose, setDispose] = useState({ date: new Date().toISOString().slice(0, 10), proceeds: '0' });
  const [run, st] = useAction();
  const q = useQuery(() => fiAssets.register(company, status || undefined), [company, status]);
  const drafts = useQuery(() => fiDocs.list('ASSET', { company, status: 'DRAFT' }), [company]);
  const classes = useQuery(() => reference.list('fi', 'ASSET_CLASS'), []);
  const noRates = classes.data && !classes.data.some((c) => c.status === 'ACTIVE' && c.data && (c.data.defaultLifeMonths || c.data.defaultRateBp));
  const m = (v) => showValue({ type: 'MONEY' }, v);
  const r = q.data;
  const columns = [
    { key: 'asset', header: 'Asset', mono: true, render: (a) => <Link to={`/finance/docs/asset/${a.asset}`}>{a.asset}</Link> },
    { key: 'description', header: 'Description' },
    { key: 'assetClass', header: 'Class' },
    { key: 'status', header: 'Status', render: (a) => <StatusChip tone={a.status === 'ACTIVE' ? 'success' : 'neutral'}>{a.status}</StatusChip> },
    { key: 'cost', header: 'Cost', align: 'right', render: (a) => <Amt v={a.cost} />, sortValue: (a) => a.cost },
    { key: 'revaluation', header: 'Revaluation', align: 'right', render: (a) => <Amt v={a.revaluation} />, sortValue: (a) => a.revaluation, hidden: true },
    { key: 'accumulated', header: 'Accumulated, book 1', align: 'right', render: (a) => <Amt v={a.accumulated} />, sortValue: (a) => a.accumulated },
    { key: 'netBookValue', header: 'Net book value, book 1 (ledger)', align: 'right', render: (a) => <Amt v={a.netBookValue} />, sortValue: (a) => a.netBookValue },
    { key: 'netBookValue2', header: 'Net book value, book 2 (sub-ledger only)', align: 'right', render: (a) => <Amt v={a.netBookValue2} />, sortValue: (a) => a.netBookValue2 },
    { key: 'actions', header: '', sortable: false, filter: false, render: (a) => (a.status === 'ACTIVE' && can('fi.asset.dispose') ? <Button size="sm" onClick={() => setDisposing(a.asset)}>Dispose</Button> : null) },
  ];
  const act = async (number, action, params, ok) => run(() => fiDocs.act('ASSET', number, action, params), ok);
  return (
    <>
      <PageHeader title="Asset register" subtitle="Cost, revaluation, accumulated depreciation and net book value per asset. Book 1 is posted to the ledger; book 2 (US GAAP) is tracked in the sub-ledger only and is never posted (approval A-13)."
        actions={<><Link to="/finance/docs/asset/new" className="btn sm">New asset</Link> <Link to="/finance/docs/deprun/new" className="btn sm">New depreciation run</Link></>} />
      {noRates && <NotConfigured title="No depreciation rate or useful life is configured">No rate and no useful life ships with the product. Enter them per asset class (Asset classes) or per asset after your chartered accountant signs them off (approval A-13).</NotConfigured>}
      <Feedback state={st} />
      <TileGrid kind="stat" role="group" aria-label="Register totals">
        <KpiTile label="Cost and revaluation" value={r ? m(r.totalCost) : undefined} loading={q.loading} />
        <KpiTile label="Accumulated depreciation, book 1" value={r ? m(r.totalAccumulated) : undefined} loading={q.loading} />
        <KpiTile label="Net book value, book 1 (ledger)" value={r ? m(r.totalNetBookValue) : undefined} loading={q.loading} />
        <KpiTile label="Net book value, book 2" value={r ? m(r.rows.filter((x) => x.status !== 'DISPOSED').reduce((t, x) => t + x.netBookValue2, 0)) : undefined} loading={q.loading} hint="sub-ledger only, never posted" />
      </TileGrid>
      {(drafts.data ?? []).length > 0 && (
        <Card title="Waiting to be capitalised">
          <table className="tbl compact" aria-label="Assets to capitalise">
            <thead><tr><th>Asset</th><th>Description</th><th>Class</th><th>Acquired</th><th className="r">Cost</th><th /></tr></thead>
            <tbody>{drafts.data.map((a) => <tr key={a.number}><td className="mono"><Link to={`/finance/docs/asset/${a.number}`}>{a.number}</Link></td><td>{a.data.description}</td><td>{a.data.assetClass}</td><td>{a.data.acquisitionDate}</td><td className="r"><Amt v={a.amount} /></td>
              <td>{can('fi.asset.capitalise') && <Button size="sm" variant="primary" busy={st.busy} onClick={() => act(a.number, 'capitalise', {}, `Asset ${a.number} capitalised and posted.`)}>Capitalise</Button>}</td></tr>)}</tbody>
          </table>
        </Card>
      )}
      <Card>
        <label className="inline"><span className="muted">Status</span>
          <select aria-label="Asset status" value={status} onChange={(e) => setStatus(e.target.value)}><option value="">All</option><option value="ACTIVE">Active</option><option value="DISPOSED">Disposed</option></select></label>
        {q.error && !r ? <ErrorState errors={q.error.errors ?? [String(q.error)]} /> : !r ? <p className="muted" role="status">Loading the register...</p> : (
          <DataTable columns={columns} rows={r.rows} rowKey={(a) => a.asset} label="Asset register" empty={`No assets in company ${company}. Create an asset, then capitalise it.`} emptyTitle="No assets" />
        )}
      </Card>
      <Dialog open={!!disposing} onClose={() => setDisposing(null)} title={`Dispose of ${disposing ?? ''}`}
        footer={<><Button onClick={() => setDisposing(null)}>Cancel</Button><Button variant="danger" onClick={async () => {
          const n = disposing; const proceeds = parseAmount(dispose.proceeds);
          if (Number.isNaN(proceeds)) return;
          setDisposing(null);
          await act(n, 'dispose', { disposalDate: dispose.date, proceeds }, `Asset ${n} disposed.`);
        }}>Dispose</Button></>}>
        <p className="muted small">Depreciation must be run up to the month before the disposal date. Gain or loss is posted through the ledger; book 2 is not posted.</p>
        <label>Disposal date<input type="date" aria-label="Disposal date" value={dispose.date} onChange={(e) => setDispose({ ...dispose, date: e.target.value })} /></label>
        <label>Sale proceeds (0 = scrapped)<input aria-label="Sale proceeds" className="amt" value={dispose.proceeds} onChange={(e) => setDispose({ ...dispose, proceeds: e.target.value })} /></label>
      </Dialog>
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
  if (doc.status === 'POSTED' && doc.data.detail) {
    const m = (v) => showValue({ type: 'MONEY' }, v);
    return (
      <Card title="Depreciation by book">
        <table className="tbl compact" aria-label="Depreciation by book">
          <thead><tr><th>Book</th><th className="r">Depreciation</th><th>Where it is kept</th></tr></thead>
          <tbody>
            <tr><td>Book 1</td><td className="r num">{m(doc.data.totalBook1)}</td><td>Posted to the ledger (document {doc.data.fiDocument})</td></tr>
            <tr><td>Book 2 (US GAAP)</td><td className="r num">{m(doc.data.totalBook2)}</td><td>Asset sub-ledger only; never posted (approval A-13)</td></tr>
          </tbody>
        </table>
        <p className="muted small">{doc.data.assets} asset(s) depreciated through {doc.data.period}. Rates and useful lives come from your asset classes and assets; none ships with the product.</p>
      </Card>
    );
  }
  if (doc.status !== 'DRAFT' || !can('fi.asset.depreciate')) return null;
  return (
    <Card title="Preview" right={<button className="btn" onClick={() => setShown(true)}>Show what this run would depreciate</button>}>
      {!shown ? <p className="muted">Nothing is booked by the preview.</p> : (
        <Async q={q}>{(lines) => lines.length === 0 ? <Empty>Nothing to depreciate for this period.</Empty> : (
          <table className="tbl compact" aria-label="Depreciation preview"><thead><tr><th>Asset</th><th>Class</th><th className="r">Months</th><th className="r">Book 1 (posted to the ledger)</th><th className="r">Book 2 (sub-ledger only, never posted)</th></tr></thead>
            <tbody>{lines.map((l) => <tr key={l.asset}><td className="mono">{l.asset}</td><td>{l.assetClass}</td><td className="r">{l.months}</td><td className="r"><Amt v={l.book1} /></td><td className="r"><Amt v={l.book2} /></td></tr>)}
              <tr className="total"><th colSpan={3}>Total per book</th><th className="r"><Amt v={lines.reduce((t, l) => t + l.book1, 0)} /></th><th className="r"><Amt v={lines.reduce((t, l) => t + l.book2, 0)} /></th></tr></tbody></table>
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
  if (type.kind === 'CUSTRECEIPT') return <><FxBox doc={doc} /><RealisedFxBox doc={doc} /><CashSuggestions doc={doc} /></>;
  if (type.kind === 'DUNNINGRUN') return <DunningNotices doc={doc} />;
  if (type.kind === 'DEPRUN') return <DepreciationPreview doc={doc} />;
  if (type.kind === 'PAYRUN') return <Proposal doc={doc} />;
  if (type.kind === 'VENDSTMT') return <VendorStatementResults doc={doc} />;
  if (type.kind === 'BANKSTMT') return <BankLines doc={doc} />;
  if (type.kind === 'ICELIM') return <IcElimPanel doc={doc} />;
  return null;
};
