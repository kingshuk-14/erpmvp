import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Button, Card, DataTable, Dialog, EmptyState, ErrorState, KpiTile, TileGrid, PageHeader, StatusChip } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { BASES, docs, mm } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import { reviewTone, reviewLabel, canAct } from './invoiceReview.js';

const money = (v) => showValue({ type: 'MONEY' }, v);
const mmDocs = docs(BASES.mm);

/**
 * Invoice review (FI-002): every draft and blocked vendor invoice with its current three-way match. The actions are the invoice's own transitions (post, block for
 * review, release, reject) and keep their permissions and approval chain; there is no OCR capture and nothing is posted by looking at this page.
 */
export function InvoiceReviewPage() {
  const { can } = useAuth();
  const [company, setCompany] = useState('');
  const [picked, setPicked] = useState(null);
  const [rejecting, setRejecting] = useState(null);
  const [reason, setReason] = useState('');
  const [run, st] = useAction();
  const q = useQuery(() => mm.invoiceReview(company.trim() || undefined), [company]);
  const d = q.data;
  const rows = d?.rows ?? [];
  const sel = picked ? rows.find((r) => r.number === picked) : null;

  const act = async (number, action, params, ok) => {
    const r = await run(() => mmDocs.act('IV', number, action, params), ok);
    return r;
  };

  const columns = [
    { key: 'number', header: 'Invoice', render: (r) => <Link to={`/mm/iv/${r.number}`} className="mono">{r.number}</Link> },
    { key: 'status', header: 'Status', accessor: (r) => reviewLabel(r), render: (r) => <StatusChip tone={reviewTone(r)}>{reviewLabel(r)}</StatusChip> },
    { key: 'vendor', header: 'Vendor', mono: true },
    { key: 'invoiceNumber', header: 'Vendor invoice no.' },
    { key: 'po', header: 'Order', mono: true },
    { key: 'gross', header: 'Gross', align: 'right', render: (r) => <span className="num">{money(r.gross)}</span>, sortValue: (r) => r.gross },
    { key: 'variance', header: 'Price variance', align: 'right', render: (r) => <span className={`num${r.variance ? ' neg' : ''}`}>{money(r.variance)}</span>, sortValue: (r) => r.variance },
    { key: 'codes', header: 'Differences', accessor: (r) => (r.error ? 'Cannot be matched' : (r.codes ?? []).join(', ')) },
  ];

  return (
    <>
      <PageHeader title="Invoice review" subtitle="Draft and blocked vendor invoices with their three-way match against the order and goods receipts. Posting, blocking, releasing and rejecting are the invoice's own actions and keep their permissions and approval chain." />
      <TileGrid kind="stat" role="group" aria-label="Review summary">
        <KpiTile label="Blocked for review" value={d?.blocked ?? 0} loading={q.loading} hint={d ? `${money(d.blockedGross)} held` : undefined} tone={d?.blocked ? 'warning' : undefined} />
        <KpiTile label="Drafts that match" value={d?.clean ?? 0} loading={q.loading} />
        <KpiTile label="Drafts with differences" value={d?.withDifferences ?? 0} loading={q.loading} tone={d?.withDifferences ? 'warning' : undefined} />
        <KpiTile label="Cannot be matched" value={d?.cannotMatch ?? 0} loading={q.loading} tone={d?.cannotMatch ? 'error' : undefined} hint="correct the document first" />
      </TileGrid>
      <Feedback state={st} />
      <Card>
        <label className="inline"><span className="muted">Company code</span><input aria-label="Review company" value={company} onChange={(e) => setCompany(e.target.value)} placeholder="all" /></label>
        {q.error && !d ? <ErrorState errors={q.error.errors ?? [String(q.error)]} /> : (
          <DataTable columns={columns} rows={rows} rowKey={(r) => r.number} label="Invoices to review" loading={!d && !q.error} initialSort={{ key: 'status', dir: 'asc' }}
            onRowClick={(r) => setPicked(r.number)} empty="No draft or blocked vendor invoice. Create an invoice from a purchase order with received goods."
            emptyTitle="Nothing to review" />
        )}
      </Card>
      {sel && (
        <Card title={`Invoice ${sel.number}`} right={<StatusChip tone={reviewTone(sel)}>{reviewLabel(sel)}</StatusChip>}>
          {sel.error && <div className="alert error" role="alert"><strong>This invoice cannot be matched</strong><p>{sel.error}</p></div>}
          {(sel.exceptions ?? []).length > 0 && <div className="alert error" role="alert"><strong>Exceptions</strong><ul>{sel.exceptions.map((e) => <li key={e}>{e}</li>)}</ul></div>}
          {sel.match && (
            <table className="tbl compact" aria-label="Review match lines">
              <thead><tr><th>Line</th><th>Material</th><th className="r">Invoiced qty</th><th className="r">Received, not invoiced</th><th className="r">Order price</th><th className="r">Invoice price</th><th className="r">Difference</th><th className="r">Allowed</th></tr></thead>
              <tbody>{sel.match.lines.map((l) => (
                <tr key={l.lineNo}><td>{l.poLine}</td><td className="mono">{l.material}</td><td className="r num">{l.qtyMilli / 1000}</td><td className="r num">{l.openQtyMilli / 1000}</td>
                  <td className="r num">{money(l.poPrice)}</td><td className="r num">{money(l.invPrice)}</td><td className={`r num${l.codes.length ? ' neg' : ''}`}>{money(l.priceVariance)}</td><td className="r num">{money(l.allowedVariance)}</td></tr>))}
              </tbody>
            </table>
          )}
          <div className="actions">
            {canAct(sel, 'post', can) && <Button variant="primary" busy={st.busy} onClick={() => act(sel.number, 'post', {}, `Invoice ${sel.number} posted.`)}>Post invoice</Button>}
            {canAct(sel, 'park', can) && <Button busy={st.busy} onClick={() => act(sel.number, 'park', {}, `Invoice ${sel.number} blocked for review.`)}>Block for review</Button>}
            {canAct(sel, 'release', can) && <Button variant="primary" busy={st.busy} onClick={() => act(sel.number, 'release', {}, `Release of ${sel.number} requested or done (an approval chain may apply).`)}>Release despite the differences</Button>}
            {canAct(sel, 'reject', can) && <Button variant="danger" busy={st.busy} onClick={() => { setRejecting(sel.number); setReason(''); }}>Reject with reason</Button>}
          </div>
        </Card>
      )}
      {!sel && rows.length > 0 && <EmptyState title="Pick an invoice" icon="inbox">Select a row to see the match lines and the actions you may take.</EmptyState>}
      <Dialog open={!!rejecting} onClose={() => setRejecting(null)} title={`Reject ${rejecting ?? ''}`}
        footer={<><Button onClick={() => setRejecting(null)}>Cancel</Button><Button variant="danger" disabled={!reason.trim()} onClick={async () => { const n = rejecting; setRejecting(null); await act(n, 'reject', { reason: reason.trim() }, `Invoice ${n} rejected.`); }}>Reject invoice</Button></>}>
        <label>Reason (required)<textarea aria-label="Reject reason" value={reason} onChange={(e) => setReason(e.target.value)} rows={3} /></label>
      </Dialog>
    </>
  );
}
