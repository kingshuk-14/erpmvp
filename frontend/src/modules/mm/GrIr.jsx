import { useState } from 'react';
import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { mm } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import { BUCKET_LABELS, bucketsAdd, lastMonthEnd, overdueShare } from './grir.js';

const money = (v) => showValue({ type: 'MONEY' }, v);
const qty = (m) => String(Number(m) / 1000);

/** GR/IR balance per vendor and purchase order line, aged (WP-05). Read only: nothing is posted and nothing is reversed automatically. */
export function GrIrPage() {
  const [f, setF] = useState({ company: '1000', asOf: lastMonthEnd(), vendor: '', kind: '' });
  const q = useQuery(() => mm.grir({ company: f.company, asOf: f.asOf, vendor: f.vendor || undefined, kind: f.kind || undefined }), [f.company, f.asOf, f.vendor, f.kind]);
  return (
    <>
      <PageHeader title="GR/IR balance" subtitle="Received and not yet invoiced, at the order price, aged from the receipt date. A report only: there is no automatic accrual reversal and nothing is posted." />
      <Card>
        <div className="form-grid" role="group" aria-label="GR/IR filter">
          <label>Company code<input aria-label="GRIR company" value={f.company} onChange={(e) => setF({ ...f, company: e.target.value })} /></label>
          <label>As of<input aria-label="GRIR as of" value={f.asOf} onChange={(e) => setF({ ...f, asOf: e.target.value })} placeholder="YYYY-MM-DD" /></label>
          <label>Vendor<input aria-label="GRIR vendor" value={f.vendor} onChange={(e) => setF({ ...f, vendor: e.target.value })} /></label>
          <label>Lines<select aria-label="GRIR kind" value={f.kind} onChange={(e) => setF({ ...f, kind: e.target.value })}><option value="">All</option><option value="SERVICE">Service</option><option value="GOODS">Goods</option></select></label>
        </div>
      </Card>
      <Async q={q}>{(r) => (
        <Card>
          <p role="status" data-testid="grir-total">Total GR/IR balance at {r.asOf}: <strong className="num">{money(r.total)}</strong>; {overdueShare(r)} % of it is older than 90 days.{bucketsAdd(r) ? '' : ' (THE BUCKETS DO NOT ADD UP)'}</p>
          {r.rows.length === 0 ? <Empty>Nothing received and not yet invoiced.</Empty> : (
            <table className="tbl compact" aria-label="GR/IR lines">
              <thead><tr><th>Vendor</th><th>PO</th><th>Line</th><th>Kind</th><th>Cost object</th><th className="r">Open qty</th><th className="r">Balance</th><th>Oldest receipt</th><th className="r">Age (days)</th>{BUCKET_LABELS.map((b) => <th key={b} className="r">{b}</th>)}</tr></thead>
              <tbody>{r.rows.map((x) => (
                <tr key={`${x.po}|${x.poLine}`}><td className="mono">{x.vendor}</td><td className="mono">{x.po}</td><td>{x.poLine}</td><td>{x.lineKind}</td><td>{x.costObject || '-'}</td><td className="r num">{qty(x.openMilli)}</td><td className="r num">{money(x.balance)}</td><td>{x.oldestReceipt}</td><td className="r num">{x.ageDays}</td>
                  <td className="r num">{money(x.b0)}</td><td className="r num">{money(x.b1)}</td><td className="r num">{money(x.b2)}</td><td className="r num">{money(x.b3)}</td></tr>
              ))}</tbody>
            </table>
          )}
          {r.vendors.length > 0 && (
            <table className="tbl compact" aria-label="GR/IR per vendor">
              <thead><tr><th>Vendor</th><th className="r">Balance</th>{BUCKET_LABELS.map((b) => <th key={b} className="r">{b}</th>)}</tr></thead>
              <tbody>{r.vendors.map((v) => <tr key={v.vendor}><td className="mono">{v.vendor}</td><td className="r num">{money(v.balance)}</td><td className="r num">{money(v.b0)}</td><td className="r num">{money(v.b1)}</td><td className="r num">{money(v.b2)}</td><td className="r num">{money(v.b3)}</td></tr>)}</tbody>
            </table>
          )}
          <p role="note">{r.note}</p>
        </Card>
      )}</Async>
    </>
  );
}
