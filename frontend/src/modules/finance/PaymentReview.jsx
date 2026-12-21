import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Card, DataTable, EmptyState, ErrorState, KpiTile, TileGrid, PageHeader, StatusChip } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { BASES, docs, fiPay } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import { useView } from './hooks.jsx';

const money = (v) => showValue({ type: 'MONEY' }, v);
const fiDocs = docs(BASES.fi);

/** Payment proposal review (FI-002): what posting a proposed run would pay and clear, per vendor and item, and whether posting would still be accepted. Posts nothing. */
export function PaymentReviewPage() {
  const { company } = useView();
  const [picked, setPicked] = useState('');
  const runs = useQuery(() => fiDocs.list('PAYRUN', { company, status: 'PROPOSED' }), [company]);
  const list = runs.data ?? [];
  const number = picked || list[0]?.number || '';
  const q = useQuery(() => (number ? fiPay.review(number) : Promise.resolve(null)), [number]);
  const r = q.data;
  const vendorCols = [
    { key: 'vendor', header: 'Vendor', mono: true },
    { key: 'invoices', header: 'Invoices', align: 'right', accessor: (v) => v.items.filter((i) => i.kind === 'INVOICE').length },
    { key: 'daysOverdue', header: 'Days overdue', align: 'right' },
    { key: 'amount', header: 'Gross payment', align: 'right', render: (v) => <span className="num">{money(v.amount)}</span>, sortValue: (v) => v.amount },
    { key: 'tds', header: 'Withholding (preview)', align: 'right', render: (v) => <span className="num">{money(v.tds)}</span>, sortValue: (v) => v.tds },
    { key: 'bank', header: 'To bank', align: 'right', render: (v) => <span className="num">{money(v.bank)}</span>, sortValue: (v) => v.bank },
    { key: 'check', header: 'Posting check', accessor: (v) => (v.vendorBlock ? 'Blocked' : v.changedSinceProposal ? 'Changed' : 'OK'),
      render: (v) => (v.vendorBlock || v.changedSinceProposal ? <StatusChip tone="error" title={v.vendorBlock ?? 'Open items changed since the proposal'}>{v.vendorBlock ? 'Blocked' : 'Changed'}</StatusChip> : <StatusChip tone="success">OK</StatusChip>) },
  ];
  return (
    <>
      <PageHeader title="Payment proposal review" subtitle="What posting a proposed payment run would pay and clear, vendor by vendor and item by item, and whether posting would still be accepted. Posting itself is the run's own action and needs its permission and approval." />
      <Card>
        <label className="inline"><span className="muted">Proposed run</span>
          <select aria-label="Proposed run" value={number} onChange={(e) => setPicked(e.target.value)}>
            {list.length === 0 && <option value="">None proposed</option>}
            {list.map((x) => <option key={x.number} value={x.number}>{x.number} (due up to {x.data.dueUntil})</option>)}
          </select></label>
        {' '}<Link to="/finance/docs/payrun/new" className="btn sm">New payment run</Link>
      </Card>
      {runs.error && <ErrorState errors={runs.error.errors ?? [String(runs.error)]} />}
      {!number && !runs.loading && <EmptyState title="No proposed run" icon="inbox">Create a payment run and use Propose payments; it appears here for review before posting.</EmptyState>}
      {q.error && <ErrorState errors={q.error.errors ?? [String(q.error)]} />}
      {r && (
        <>
          <TileGrid kind="stat" role="group" aria-label="Proposal summary">
            <KpiTile label="Gross payments" value={money(r.totalGross)} hint={`${r.invoices} invoice(s)`} />
            <KpiTile label="Withholding (preview)" value={money(r.totalTds)} hint="shown only when TDS payable is switched on" />
            <KpiTile label="To bank" value={money(r.totalBank)} />
            <KpiTile label="Posting check" value={r.readyToPost ? 'Ready' : 'Not ready'} tone={r.readyToPost ? undefined : 'error'} hint={`${r.problems.length} problem(s)`} />
          </TileGrid>
          {r.problems.length > 0 && <div className="alert error" role="alert"><strong>Posting would be refused</strong><ul>{r.problems.map((p) => <li key={p}>{p}</li>)}</ul></div>}
          <Card title={`Run ${r.number}`} right={<Link to={`/finance/docs/payrun/${r.number}`} className="btn sm">Open the run to post it</Link>}>
            <DataTable columns={vendorCols} rows={r.vendors} rowKey={(v) => v.vendor} label="Vendors in the proposal" paginated={false} empty="No vendor in the proposal." />
          </Card>
          {r.vendors.map((v) => (
            <Card key={v.vendor} title={`Items of vendor ${v.vendor}`}>
              <table className="tbl compact" aria-label={`Items of ${v.vendor}`}>
                <thead><tr><th>Document</th><th>Kind</th><th>Item date</th><th>Due</th><th className="r">Days overdue</th><th className="r">Amount</th><th>Note</th></tr></thead>
                <tbody>{v.items.map((i) => <tr key={i.document}><td className="mono">{i.document}</td><td>{i.kind === 'CREDIT' ? 'Credit netted' : 'Invoice'}</td><td>{i.itemDate}</td><td>{i.kind === 'CREDIT' ? '' : i.dueDate}</td><td className="r">{i.kind === 'CREDIT' ? '' : i.daysOverdue}</td><td className="r num">{money(i.residual)}</td>
                  <td>{i.blocked ? <StatusChip tone="error">Blocked: {i.blocked}</StatusChip> : i.kind === 'INVOICE' && !i.due ? <span className="muted">not yet due; paid with the vendor's due items</span> : ''}</td></tr>)}</tbody>
              </table>
            </Card>
          ))}
          {r.skipped.length > 0 && (
            <Card title="Left out of the proposal">
              <table className="tbl compact" aria-label="Skipped vendors"><thead><tr><th>Vendor</th><th>Currency</th><th className="r">Amount</th><th>Reason</th></tr></thead>
                <tbody>{r.skipped.map((s) => <tr key={s.vendor + s.currency + s.reason}><td className="mono">{s.vendor}</td><td>{s.currency}</td><td className="r num">{money(s.amount)}</td><td>{s.reason}</td></tr>)}</tbody></table>
            </Card>
          )}
          <p className="muted small" role="note">{r.note}</p>
        </>
      )}
    </>
  );
}
