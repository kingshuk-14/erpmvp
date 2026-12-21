import { useState } from 'react';
import { Link, Route, Routes, Navigate, useNavigate } from 'react-router-dom';
import { Async, Badge, Card, Empty, Errors, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { useAuth, RequireAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { mm } from '../../docs/docApi.js';
import { FieldInput } from '../../docs/Inputs.jsx';
import { showValue } from '../../docs/fields.js';
import { downloadPdf } from '../../docs/pdfDownload.js';
import { GrIrPage } from './GrIr.jsx';
import { a1Page } from '../a1/A1Reports.jsx';
import { w2ActionPage } from '../w2/actions.jsx';
import { w4ActionPage } from '../w4/actions.jsx';
import { InvoiceReviewPage } from './InvoiceReview.jsx';
import { CatalogueImport, ClassificationSearch, PunchOut, Shop, Forecast, StockAtVendor, SubconExtras, SupplierRisk, TradeExtras, VendorRanking } from './MmMaterialsPages.jsx';

const MmMsmeOverdue = a1Page('mm-msme-overdue'), MmScheduleOverdue = a1Page('mm-schedule-overdue'), MmBatchDetermine = a1Page('mm-batch-determine'), MmPlanReq = w2ActionPage('mm-plan-requisitions');
const MmErsProposal = a1Page('mm-ers-proposal'), MmErsDraft = w4ActionPage('mm-ers-draft'), MmRevalProposal = w4ActionPage('mm-reval-proposal'), MmSimulate = w4ActionPage('mm-simulate');
const MmOutlineConsumption = a1Page('mm-outline-consumption');
const MmOpenOrders = a1Page('mm-open-orders'), MmOverdue = a1Page('mm-overdue'), MmOrderHistory = a1Page('mm-order-history'), MmSpend = a1Page('mm-spend'), MmStockOnDate = a1Page('mm-stock-on-date'),
  MmDuplicateVendors = a1Page('mm-duplicate-vendors'), MmChangeHistory = a1Page('mm-change-history'), MmAsnReceipt = a1Page('mm-asn-receipt');

const NAV = [
  ['/mm/stock', 'Stock overview', 'mm.stock.read'],
  ['/mm/reorder', 'Reorder', 'mm.stock.read'],
  ['/mm/physcount', 'Physical inventory counts', 'mm.physcount.read'],
  ['/mm/msme-overdue', 'MSME overdue invoices', 'mm.msme.report'],
  ['/mm/batch_master', 'Batch master', 'mm.batch_master.read'],
  ['/mm/batch-determine', 'Batch determination', 'mm.batch.determine'],
  ['/mm/po_schedule', 'Order schedule lines', 'mm.po_schedule.read'],
  ['/mm/schedule-overdue', 'Overdue schedule lines', 'mm.poschedule.report'],
  ['/mm/plan-requisitions', 'Requisitions from planning', 'mm.plan.requisitions'],
  ['/mm/ers-proposal', 'Receipt settlement proposal', 'mm.ers.run'],
  ['/mm/ers-draft', 'Draft an ERS invoice', 'mm.ers.run'],
  ['/mm/reval-proposal', 'Revaluation proposal', 'mm.reval.propose'],
  ['/mm/simulate', 'Simulate a goods movement', 'mm.movement.simulate'],
  ['/mm/outline_agreement', 'Outline agreements', 'mm.outline_agreement.read'],
  ['/mm/outline-consumption', 'Outline agreement consumption', 'mm.outline.report'],
  ['/mm/cat_movement', 'Catalogue movements', 'mm.cat_movement.read'],
  ['/mm/revaluation', 'Revaluation and provisions', 'mm.revaluation.read'],
  ['/mm/receipt_cost', 'Landed cost on receipts', 'mm.receipt_cost.read'],
  ['/mm/open_grir_load', 'Opening GR/IR load', 'mm.open_grir_load.read'],
  ['/mm/tracking', 'Batches and serials', 'mm.stock.read'],
  ['/mm/ageing', 'Ageing and expiry', 'mm.stock.read'],
  ['/mm/grir', 'GR/IR balance (aged)', 'mm.grir.read'],
  ['/mm/resv', 'Reservations', 'mm.resv.read'],
  ['/mm/pr', 'Purchase requisitions', 'mm.pr.read'],
  ['/mm/schedule', 'Delivery schedules', 'mm.schedule.read'],
  ['/mm/contract-consumption', 'Contract consumption', 'mm.contractconsumption.read'],
  ['/mm/po', 'Purchase orders', 'mm.po.read'],
  ['/mm/pochange', 'Purchase order changes', 'mm.pochange.read'],
  ['/mm/gr', 'Goods receipts', 'mm.gr.read'],
  ['/mm/iv', 'Vendor invoices', 'mm.iv.read'],
  ['/mm/invoice-review', 'Invoice review (3-way match)', 'mm.match.read'],
  ['/mm/move', 'Material movements', 'mm.move.read'],
  ['/mm/sto', 'Stock transfer orders', 'mm.sto.read'],
  ['/mm/matdocs', 'Material documents', 'mm.matdoc.read'],
  ['/mm/matplant', 'Valuation setup', 'mm.matplant.read'],
  ['/mm/classification-search', 'Classification search', 'mm.matclassify.read'],
  ['/mm/matclassify', 'Classifications', 'mm.matclassify.read'],
  ['/mm/shop', 'E-catalogue shop', 'mm.catalog.read'],
  ['/mm/catalog', 'E-catalogues', 'mm.catalog.read'],
  ['/mm/catalogue-import', 'Import e-catalogue', 'mm.catalog.create'],
  ['/mm/punchout-start', 'Punch-out', 'mm.punchout.create'],
  ['/mm/punchout', 'Punch-out sessions', 'mm.punchout.read'],
  ['/mm/subcon', 'Subcontracting orders', 'mm.subcon.read'],
  ['/mm/stock-at-vendor', 'Stock at vendor', 'mm.subcon.read'],
  ['/mm/vendor-ranking', 'Vendor evaluation', 'mm.vendoreval.read'],
  ['/mm/supplier-risk', 'Supplier risk', 'mm.supplierrisk.read'],
  ['/mm/forecast', 'Demand forecast', 'mm.forecast.read'],
  ['/mm/impship', 'Import / export files', 'mm.impship.read'],
  ['/mm/landedcost', 'Landed cost', 'mm.landedcost.read'],
  ['/mm/poconf', 'Order confirmations', 'mm.poconf.read'],
  ['/mm/ses', 'Service entry sheets', 'mm.ses.read'],
  ['/mm/invplan', 'Invoicing plans', 'mm.invplan.read'],
  ['/mm/open-orders', 'Open order lines', 'mm.b2report.read'],
  ['/mm/overdue', 'Overdue deliveries', 'mm.b2report.read'],
  ['/mm/order-history', 'Order history', 'mm.b2report.read'],
  ['/mm/spend', 'Purchasing spend', 'mm.b2report.read'],
  ['/mm/stock-on-date', 'Stock on a key date', 'mm.keydatestock.read'],
  ['/mm/asn-receipt', 'Receipt from shipping notice', 'mm.b2report.read'],
  ['/mm/duplicate-vendors', 'Duplicate vendors', 'mm.vendorduplicates.read'],
  ['/mm/change-history', 'Change history', 'mm.changehistory.read'],
];
const R = '/mm';
const money = (v) => showValue({ type: 'MONEY' }, v);

function StockOverview() {
  const [material, setMaterial] = useState('');
  const [plant, setPlant] = useState('');
  const q = useQuery(() => mm.stock(material, plant), [material, plant]);
  return (
    <>
      <PageHeader title="Stock overview" subtitle="Quantity per storage location and the valuation of each material in its plant (moving average or standard price)." />
      <Card>
        <div className="actions">
          <label className="inline"><span className="muted">Material</span><input value={material} onChange={(e) => setMaterial(e.target.value)} aria-label="Material filter" /></label>
          <label className="inline"><span className="muted">Plant</span><input value={plant} onChange={(e) => setPlant(e.target.value)} aria-label="Plant filter" /></label>
        </div>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No stock yet. Post a goods receipt or initial stock.</Empty> : (
          <table className="tbl compact" aria-label="Stock">
            <thead><tr><th>Material</th><th>Plant</th><th>Storage location</th><th className="r">Quantity</th><th>Valuation class</th><th>Price control</th><th className="r">Unit price</th><th className="r">Plant quantity</th><th className="r">Reserved</th><th className="r">Available</th><th className="r">Plant value</th></tr></thead>
            <tbody>{rows.map((r) => (
              <tr key={`${r.material}|${r.plant}|${r.storageLocation}`}>
                <td className="mono">{r.material}</td><td>{r.plant}</td><td>{r.storageLocation}</td><td className="r num">{r.qtyMilli / 1000}</td>
                <td>{r.valuationClass}</td><td><Badge tone={r.priceControl === 'STANDARD' ? 'brown' : 'gray'}>{r.priceControl}</Badge>{r.tracking && r.tracking !== 'NONE' && <> <Badge tone="green">{r.tracking}</Badge></>}</td>
                <td className="r num">{money(r.unitPrice)}</td><td className="r num">{r.qtyPlantMilli / 1000}</td><td className="r num">{r.reservedPlantMilli / 1000}</td><td className="r num">{r.availablePlantMilli / 1000}</td><td className="r num">{money(r.valuePlant)}</td>
              </tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

function MatDocs() {
  const [material, setMaterial] = useState('');
  const q = useQuery(() => mm.matdocs(material, '', 100), [material]);
  return (
    <>
      <PageHeader title="Material documents" subtitle="Every stock movement, newest first. Receipts, issues, counts, transfers and their reversals." />
      <Card>
        <label className="inline"><span className="muted">Material</span><input value={material} onChange={(e) => setMaterial(e.target.value)} aria-label="Material filter" /></label>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No movements.</Empty> : (
          <table className="tbl compact" aria-label="Material documents">
            <thead><tr><th>Document</th><th>Movement</th><th>Source</th><th>Material</th><th>Plant / location</th><th className="r">Quantity</th><th className="r">Value</th><th>By</th></tr></thead>
            <tbody>{rows.map((d) => (
              <tr key={d.number}><td className="mono">{d.number}</td><td>{d.data.movementType}</td><td className="mono">{d.data.source}</td><td className="mono">{d.data.material}</td><td>{d.data.plant} / {d.data.storageLocation}</td>
                <td className="r num">{d.data.qtyMilli / 1000}</td><td className="r num">{money(d.data.value)}</td><td>{d.createdBy}</td></tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

function Reorder() {
  const { can } = useAuth();
  const nav = useNavigate();
  const [plant, setPlant] = useState('');
  const [run, st] = useAction();
  const q = useQuery(() => mm.reorder(plant), [plant, st.done]);
  return (
    <>
      <PageHeader title="Reorder proposals" subtitle="Materials whose position (stock + open orders + open requisitions - reservations) is at or below the reorder point set on the valuation setup." />
      <Feedback state={st} />
      <Card>
        <div className="actions">
          <label className="inline"><span className="muted">Plant</span><input value={plant} onChange={(e) => setPlant(e.target.value)} aria-label="Plant filter" /></label>
          {can('mm.pr.create') && <button className="btn primary" disabled={st.busy || !(q.data ?? []).length} onClick={async () => { const r = await run(() => mm.reorderRequisitions({ plant: plant || null }), 'Draft requisitions created.'); if (r?.length) nav(`${R}/pr/${r[0].number}`); }}>Create draft requisitions</button>}
        </div>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>Nothing is at or below its reorder point.</Empty> : (
          <table className="tbl compact" aria-label="Reorder proposals">
            <thead><tr><th>Material</th><th>Plant</th><th className="r">Stock</th><th className="r">Reserved</th><th className="r">Open orders</th><th className="r">Open requisitions</th><th className="r">Position</th><th className="r">Reorder point</th><th className="r">Suggested</th></tr></thead>
            <tbody>{rows.map((r) => (
              <tr key={`${r.material}|${r.plant}`}><td className="mono">{r.material}</td><td>{r.plant}</td><td className="r num">{r.stockMilli / 1000}</td><td className="r num">{r.reservedMilli / 1000}</td><td className="r num">{r.openOrderMilli / 1000}</td>
                <td className="r num">{r.openRequisitionMilli / 1000}</td><td className="r num neg">{r.positionMilli / 1000}</td><td className="r num">{r.reorderPointMilli / 1000}</td><td className="r num">{r.suggestedMilli / 1000}</td></tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

function Tracking() {
  const [material, setMaterial] = useState('');
  const [t, setT] = useState({ batch: '', serial: '' });
  const [shown, setShown] = useState(null);
  const [run, st] = useAction();
  const batches = useQuery(() => mm.batches(material, ''), [material]);
  const serials = useQuery(() => mm.serials(material, ''), [material]);
  return (
    <>
      <PageHeader title="Batches and serial numbers" subtitle="Batch stock with expiry, serial numbers with their status, and the trace of one batch or serial number from the vendor to where it went." />
      <Feedback state={st} />
      <Card title="Trace">
        <form className="form-grid" aria-label="Trace" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => mm.trace(material, t.batch, t.serial)); if (r) setShown(r); }}>
          <label>Material<input value={material} onChange={(e) => setMaterial(e.target.value)} aria-label="Material filter" /></label>
          <label>Batch<input value={t.batch} onChange={(e) => setT({ batch: e.target.value, serial: '' })} aria-label="Batch" /></label>
          <label>or serial number<input value={t.serial} onChange={(e) => setT({ batch: '', serial: e.target.value })} aria-label="Serial number" /></label>
          <div className="self-end"><button className="btn" disabled={st.busy || !material || (!t.batch && !t.serial)}>Trace</button></div>
        </form>
        {shown && (
          <div aria-label="Trace result">
            {shown.origin && <p>Received on <strong className="mono">{shown.origin.receipt}</strong> against order <span className="mono">{shown.origin.purchaseOrder}</span> from vendor <span className="mono">{shown.origin.vendor}</span>.</p>}
            <table className="tbl compact" aria-label="Trace movements">
              <thead><tr><th>Document</th><th>Date</th><th>Movement</th><th>Source</th><th>Location</th><th className="r">Quantity</th></tr></thead>
              <tbody>{(shown.movements ?? []).map((m) => <tr key={m.document}><td className="mono">{m.document}</td><td>{m.date}</td><td>{m.movementType}</td><td className="mono">{m.source}</td><td>{m.plant} / {m.storageLocation}</td><td className="r num">{m.qtyMilli / 1000}</td></tr>)}</tbody>
            </table>
          </div>
        )}
      </Card>
      <Card title="Batches in stock">
        <Async q={batches}>{(rows) => rows.length === 0 ? <Empty>No batch stock.</Empty> : (
          <table className="tbl compact" aria-label="Batches">
            <thead><tr><th>Material</th><th>Batch</th><th>Plant / location</th><th className="r">Quantity</th><th>Expiry</th></tr></thead>
            <tbody>{rows.map((b) => <tr key={`${b.material}|${b.storageLocation}|${b.batch}`}><td className="mono">{b.material}</td><td className="mono">{b.batch}</td><td>{b.plant} / {b.storageLocation}</td><td className="r num">{b.qtyMilli / 1000}</td><td>{b.expiryDate ?? '-'}</td></tr>)}</tbody>
          </table>
        )}</Async>
      </Card>
      <Card title="Serial numbers">
        <Async q={serials}>{(rows) => rows.length === 0 ? <Empty>No serial numbers.</Empty> : (
          <table className="tbl compact" aria-label="Serial numbers">
            <thead><tr><th>Material</th><th>Serial</th><th>Status</th><th>Plant / location</th><th>Last source</th></tr></thead>
            <tbody>{rows.map((s) => <tr key={`${s.material}|${s.serial}`}><td className="mono">{s.material}</td><td className="mono">{s.serial}</td><td><Badge tone={s.status === 'IN_STOCK' ? 'green' : 'gray'}>{s.status}</Badge></td><td>{s.plant} / {s.storageLocation}</td><td className="mono">{s.lastSource ?? s.source}</td></tr>)}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

function Ageing() {
  const [plant, setPlant] = useState('');
  const q = useQuery(() => mm.ageing(plant), [plant]);
  const ex = useQuery(() => mm.expiry(plant), [plant]);
  return (
    <>
      <PageHeader title="Ageing and expiry" subtitle="Stock value by days since the last movement, obsolescence-prone stock, and batches that have expired or expire soon. Thresholds are configuration items (mm.ageing.*, mm.obsolete.*, mm.batch.expiry_warning_days)." />
      <Card>
        <label className="inline"><span className="muted">Plant</span><input value={plant} onChange={(e) => setPlant(e.target.value)} aria-label="Plant filter" /></label>
        <Async q={q}>{(a) => (
          <>
            <table className="tbl compact" aria-label="Ageing buckets">
              <thead><tr><th>Days since last movement</th><th className="r">Stock value</th></tr></thead>
              <tbody>{a.buckets.map((b) => <tr key={b.bucket}><td>{b.bucket}</td><td className="r num">{money(b.value)}</td></tr>)}<tr><td><strong>Total</strong></td><td className="r num"><strong>{money(a.totalValue)}</strong></td></tr></tbody>
            </table>
            <p className="muted small">As of {a.asOf}. Stock without movement for {a.obsolescenceDays} days or more ({money(a.obsolescenceValue)}) is listed below.</p>
            {a.obsolete.length === 0 ? <Empty>No obsolescence-prone stock.</Empty> : (
              <table className="tbl compact" aria-label="Obsolescence-prone stock">
                <thead><tr><th>Material</th><th>Plant</th><th className="r">Quantity</th><th className="r">Value</th><th>Last movement</th><th className="r">Days</th></tr></thead>
                <tbody>{a.obsolete.map((r) => <tr key={`${r.material}|${r.plant}`}><td className="mono">{r.material}</td><td>{r.plant}</td><td className="r num">{r.qtyMilli / 1000}</td><td className="r num">{money(r.value)}</td><td>{r.lastMovement}</td><td className="r num">{r.daysSinceMovement}</td></tr>)}</tbody>
              </table>
            )}
          </>
        )}</Async>
      </Card>
      <Card title="Batch expiry">
        <Async q={ex}>{(rows) => rows.length === 0 ? <Empty>No batch is expired or about to expire.</Empty> : (
          <table className="tbl compact" aria-label="Expiring batches">
            <thead><tr><th>Material</th><th>Batch</th><th>Plant / location</th><th className="r">Quantity</th><th>Expiry</th><th className="r">Days left</th><th>Status</th></tr></thead>
            <tbody>{rows.map((b) => <tr key={`${b.material}|${b.storageLocation}|${b.batch}`}><td className="mono">{b.material}</td><td className="mono">{b.batch}</td><td>{b.plant} / {b.storageLocation}</td><td className="r num">{b.qtyMilli / 1000}</td><td>{b.expiryDate}</td><td className="r num">{b.daysLeft}</td><td><Badge tone={b.status === 'EXPIRED' ? 'red' : 'brown'}>{b.status}</Badge></td></tr>)}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

function MatchPanel({ doc }) {
  const q = useQuery(() => mm.match(doc.number), [doc.number, doc.status, doc.version]);
  const { can } = useAuth();
  if (!can('mm.match.read')) return null;
  return (
    <Card title="Three-way match" right={q.data && <Badge tone={q.data.clean ? 'green' : 'red'}>{q.data.clean ? 'Matches order and receipts' : 'Differences found'}</Badge>}>
      {q.error && !q.data ? <Errors title="No match possible" errors={q.error.errors ?? [String(q.error)]} /> : !q.data ? <Empty>Matching…</Empty> : (
        <>
          {(q.data.exceptions ?? []).length > 0 && <div className="alert error" role="alert"><strong>Exceptions</strong><ul>{q.data.exceptions.map((e) => <li key={e}>{e}</li>)}</ul></div>}
          <table className="tbl compact" aria-label="Match lines">
            <thead><tr><th>Line</th><th>Material</th><th className="r">Invoiced qty</th><th className="r">Open (received, not invoiced)</th><th className="r">Order price</th><th className="r">Invoice price</th><th className="r">Price difference</th><th className="r">Allowed</th></tr></thead>
            <tbody>{(q.data.lines ?? []).map((l) => (
              <tr key={l.lineNo}><td>{l.poLine}</td><td className="mono">{l.material}</td><td className="r num">{l.qtyMilli / 1000}</td><td className="r num">{l.openQtyMilli / 1000}</td>
                <td className="r num">{money(l.poPrice)}</td><td className="r num">{money(l.invPrice)}</td><td className={`r num${l.codes?.includes('PRICE_VARIANCE') ? ' neg' : ''}`}>{money(l.priceVariance)}</td><td className="r num">{money(l.allowedVariance)}</td></tr>
            ))}</tbody>
          </table>
          <p className="muted small">Clearing at order price {money(q.data.clearing)} · net {money(q.data.net)} · tax {money(q.data.tax)} · gross {money(q.data.gross)} · price variance to post {money(q.data.variance)}.
            Tolerances: {q.data.tolerances.priceBp / 100}% / {money(q.data.tolerances.valueMinor)} price, {q.data.tolerances.qtyBp / 100}% quantity (Admin Console, Configuration items).</p>
        </>
      )}
    </Card>
  );
}

function PoDocument({ doc }) {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [tick, setTick] = useState(0);
  const printable = can('mm.po.print') && ['RELEASED', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CLOSED'].includes(doc.status);
  const q = useQuery(() => (printable ? mm.poStatus(doc.number) : Promise.resolve(null)), [doc.number, doc.status, tick]);
  if (!printable) return null;
  return (
    <Card title="Purchase order document">
      <Feedback state={st} />
      <Async q={q}>{(s) => s && (s.enabled ? (
        <>
          {s.transmittedAt && <p role="status">Sent to {s.transmittedTo} at {s.transmittedAt}.</p>}
          <button type="button" className="btn" onClick={() => run(async () => { downloadPdf(await mm.poPdf(doc.number)); return true; }, 'Purchase order PDF downloaded.')}>Download purchase order PDF</button>
          {can('mm.po.send') && (
            <button type="button" className="btn" disabled={st.busy} onClick={async () => { const r = await run(async () => { const x = await mm.poSend(doc.number); if (!x.sent) throw Object.assign(new Error(x.detail), { errors: [x.detail] }); return x; }, 'Sent to the vendor.'); if (r) setTick((n) => n + 1); }}>Send to vendor by e-mail</button>
          )}
          {can('mm.po.send') && !s.channelAvailable && <p className="muted">No e-mail channel is connected yet: sending does nothing until it is.</p>}
        </>
      ) : <p className="muted">The purchase order PDF is switched off (setting mm.po_pdf_enabled).</p>)}</Async>
    </Card>
  );
}

function PoExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  const [sloc, setSloc] = useState('');
  const [inv, setInv] = useState({ invoiceNumber: '', tax: '' });
  if (!can('mm.po.convert')) return null;
  const receivable = ['RELEASED', 'PARTIALLY_RECEIVED'].includes(doc.status);
  const invoiceable = ['RELEASED', 'PARTIALLY_RECEIVED', 'RECEIVED'].includes(doc.status);
  if (!receivable && !invoiceable) return null;
  const taxMinor = inv.tax.trim() === '' ? undefined : Math.round(Number(inv.tax) * 100);
  return (
    <Card title="Follow-on documents">
      <Feedback state={st} />
      {receivable && (
        <form className="form-grid" aria-label="Create goods receipt" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => mm.receiptFromOrder({ po: doc.number, storageLocation: sloc }), 'Goods receipt created.'); if (r) nav(`${R}/gr/${r.number}`); }}>
          <label>Storage location<input value={sloc} onChange={(e) => setSloc(e.target.value)} placeholder="e.g. 0001" /></label>
          <div className="self-end"><button className="btn" disabled={st.busy || !sloc}>Create goods receipt for the open quantity</button></div>
        </form>
      )}
      {invoiceable && (
        <form className="form-grid" aria-label="Create invoice" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => mm.invoiceFromOrder({ po: doc.number, invoiceNumber: inv.invoiceNumber, taxAmount: taxMinor }), 'Invoice created.'); if (r) nav(`${R}/iv/${r.number}`); }}>
          <label>Vendor's invoice number<input value={inv.invoiceNumber} onChange={(e) => setInv({ ...inv, invoiceNumber: e.target.value })} /></label>
          <label>Tax as printed (optional)<input className="amt" value={inv.tax} onChange={(e) => setInv({ ...inv, tax: e.target.value })} placeholder="0.00" /></label>
          <div className="self-end"><button className="btn" disabled={st.busy || !inv.invoiceNumber}>Create invoice for received, uninvoiced quantity</button></div>
        </form>
      )}
    </Card>
  );
}

function PrExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  const [vendor, setVendor] = useState('');
  if (doc.status !== 'APPROVED' || !can('mm.po.convert')) return null;
  const vf = { name: 'vendor', label: 'Vendor', type: 'PARTNER', required: true, options: [] };
  return (
    <Card title="Create purchase order">
      <Feedback state={st} />
      <form className="form-grid" aria-label="Create purchase order" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => mm.fromRequisition({ requisition: doc.number, vendor, prices: {} }), 'Purchase order created.'); if (r) nav(`${R}/po/${r.number}`); }}>
        <label>Vendor *<FieldInput field={vf} value={vendor} onChange={setVendor} moduleId="mm" /></label>
        <div className="self-end"><button className="btn primary" disabled={st.busy || !vendor}>Create order at the estimated prices</button></div>
      </form>
    </Card>
  );
}

function PoFromContract() {
  const nav = useNavigate();
  const [run, st] = useAction();
  const [f, setF] = useState({ contract: '', plant: '', material: '', qty: '' });
  return (
    <>
      <PageHeader title="Purchase order from a contract" subtitle="The prices come from the active sourcing contract; nothing is keyed twice." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Order from contract" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => mm.fromContract({ contract: f.contract, plant: f.plant, lines: [{ material: f.material, qty: Number(f.qty) }] }), 'Purchase order created.'); if (r) nav(`${R}/po/${r.number}`); }}>
          <label>Contract number<input value={f.contract} onChange={(e) => setF({ ...f, contract: e.target.value })} placeholder="CT-0000001" /></label>
          <label>Plant<input value={f.plant} onChange={(e) => setF({ ...f, plant: e.target.value })} /></label>
          <label>Material<input value={f.material} onChange={(e) => setF({ ...f, material: e.target.value })} /></label>
          <label>Quantity<input className="amt" value={f.qty} onChange={(e) => setF({ ...f, qty: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !f.contract || !f.plant || !f.material || !f.qty}>Create order</button></div>
        </form>
      </Card>
    </>
  );
}

function ScheduleExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  if (doc.status !== 'DRAFT' || !can('mm.schedule.release')) return null;
  return (
    <Card title="Release to a purchase order">
      <Feedback state={st} />
      <p className="muted small">Creates one draft purchase order with a line per scheduled delivery, priced from the contract today, and marks this schedule released.</p>
      <button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => mm.releaseSchedule(doc.number), 'Purchase order created.'); if (r) nav(`${R}/po/${r.number}`); }}>Release to purchase order</button>
    </Card>
  );
}

function ContractConsumption() {
  const [number, setNumber] = useState('');
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  const qty = (m) => (m == null ? 'unlimited' : m / 1000);
  return (
    <>
      <PageHeader title="Contract consumption" subtitle="What a sourcing contract has been called off for: ordered, received, invoiced, scheduled and what is left of each maximum quantity, with the open delivery dates." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Contract consumption lookup" onSubmit={async (e) => { e.preventDefault(); setRes(await run(() => mm.contractConsumption(number), 'Loaded.')); }}>
          <label>Contract number<input value={number} onChange={(e) => setNumber(e.target.value)} placeholder="CT-0000001" /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !number}>Show</button></div>
        </form>
      </Card>
      {res && (
        <>
          <Card title={`Contract ${res.contract} (${res.status}), vendor ${res.vendor}, ${res.validFrom} to ${res.validTo}`}>
            <table className="tbl compact" aria-label="Contract lines"><thead><tr><th>Material</th><th className="r">Maximum</th><th className="r">Ordered</th><th className="r">Received</th><th className="r">Invoiced</th><th className="r">Scheduled</th><th className="r">Remaining</th></tr></thead>
              <tbody>{res.lines.map((l) => <tr key={l.material}><td className="mono">{l.material}</td><td className="r num">{qty(l.maxQtyMilli)}</td><td className="r num">{l.orderedMilli / 1000}</td><td className="r num">{l.receivedMilli / 1000}</td><td className="r num">{l.invoicedMilli / 1000}</td><td className="r num">{l.scheduledMilli / 1000}</td><td className="r num">{qty(l.remainingMilli)}</td></tr>)}</tbody></table>
          </Card>
          <Card title="Open deliveries">
            {res.openDeliveries.length === 0 ? <Empty>No open delivery dates.</Empty> : (
              <table className="tbl compact" aria-label="Open deliveries"><thead><tr><th>Order</th><th>Line</th><th>Material</th><th className="r">Open</th><th>Due</th><th>Status</th></tr></thead>
                <tbody>{res.openDeliveries.map((d) => <tr key={`${d.po}-${d.line}`}><td><Link className="mono" to={`${R}/po/${d.po}`}>{d.po}</Link></td><td>{d.line}</td><td className="mono">{d.material}</td><td className="r num">{d.openMilli / 1000}</td><td>{d.deliveryDate}</td><td>{d.overdue ? <Badge tone="red">Overdue</Badge> : <Badge tone="green">On time</Badge>}</td></tr>)}</tbody></table>
            )}
          </Card>
        </>
      )}
    </>
  );
}

function GrExtras({ doc }) {
  const lines = (doc.data.lines ?? []).filter((l) => l.qmLot);
  if (lines.length === 0) return null;
  return (
    <Card title="Incoming inspection">
      <p role="status">Stock of these lines was booked into quality inspection and is not available until the usage decision on its inspection lot.</p>
      <table className="tbl compact" aria-label="Incoming inspection"><thead><tr><th>Material</th><th>Inspection lot</th><th>Stock now in</th><th>Result</th></tr></thead>
        <tbody>{lines.map((l) => <tr key={l.lineNo ?? l.qmLot}><td className="mono">{l.material}</td><td><Link to={`/qm/insplot/${l.qmLot}`}>{l.qmLot}</Link></td><td>{l.stockSloc}</td><td>{l.qualityDone ? (l.qualityDecision === 'BLOCK' ? 'Blocked (rejected)' : 'Released') : 'In quality inspection'}</td></tr>)}</tbody></table>
    </Card>
  );
}

const extras = (doc, type) => {
  if (type.kind === 'GR') return <GrExtras doc={doc} />;
  if (type.kind === 'IV') return <MatchPanel doc={doc} />;
  if (type.kind === 'PO') return <><PoDocument doc={doc} /><PoExtras doc={doc} /></>;
  if (type.kind === 'PR') return <PrExtras doc={doc} />;
  if (type.kind === 'SCHEDULE') return <ScheduleExtras doc={doc} />;
  if (type.kind === 'SUBCON') return <SubconExtras doc={doc} />;
  if (type.kind === 'IMPSHIP') return <TradeExtras doc={doc} />;
  return null;
};

export default function MmApp() {
  return (
    <RequireAuth permission="mm.module.access">
      <Routes>
        <Route element={<ModuleShell title="Materials (MM)" tag="Purchasing, receiving, invoice verification, stock" nav={NAV} />}>
          <Route index element={<Navigate to="stock" replace />} />
          <Route path="stock" element={<StockOverview />} />
          <Route path="msme-overdue" element={<MmMsmeOverdue />} />
          <Route path="schedule-overdue" element={<MmScheduleOverdue />} />
          <Route path="batch-determine" element={<MmBatchDetermine />} />
          <Route path="plan-requisitions" element={<MmPlanReq />} />
          <Route path="ers-proposal" element={<MmErsProposal />} />
          <Route path="ers-draft" element={<MmErsDraft />} />
          <Route path="reval-proposal" element={<MmRevalProposal />} />
          <Route path="simulate" element={<MmSimulate />} />
          <Route path="outline-consumption" element={<MmOutlineConsumption />} />
          <Route path="matdocs" element={<MatDocs />} />
          <Route path="reorder" element={<Reorder />} />
          <Route path="tracking" element={<Tracking />} />
          <Route path="ageing" element={<Ageing />} />
          <Route path="grir" element={<GrIrPage />} />
          <Route path="invoice-review" element={<InvoiceReviewPage />} />
          <Route path="po-from-contract" element={<PoFromContract />} />
          <Route path="contract-consumption" element={<ContractConsumption />} />
          <Route path="classification-search" element={<ClassificationSearch />} />
          <Route path="stock-at-vendor" element={<StockAtVendor />} />
          <Route path="vendor-ranking" element={<VendorRanking />} />
          <Route path="supplier-risk" element={<SupplierRisk />} />
          <Route path="forecast" element={<Forecast />} />
          <Route path="open-orders" element={<MmOpenOrders />} />
          <Route path="overdue" element={<MmOverdue />} />
          <Route path="order-history" element={<MmOrderHistory />} />
          <Route path="spend" element={<MmSpend />} />
          <Route path="stock-on-date" element={<MmStockOnDate />} />
          <Route path="asn-receipt" element={<MmAsnReceipt />} />
          <Route path="duplicate-vendors" element={<MmDuplicateVendors />} />
          <Route path="change-history" element={<MmChangeHistory />} />
          <Route path="shop" element={<Shop />} />
          <Route path="catalogue-import" element={<CatalogueImport />} />
          <Route path="punchout-start" element={<PunchOut />} />
          <Route path=":kind" element={<DocList module="mm" route={R} actions={(t) => t.kind === 'PO' && <Link className="btn" to={`${R}/po-from-contract`}>From contract</Link>} />} />
          <Route path=":kind/new" element={<DocForm module="mm" route={R} defaults={() => ({ companyCode: '1000', currency: 'INR', docDate: new Date().toISOString().slice(0, 10) })} />} />
          <Route path=":kind/:number" element={<DocDetail module="mm" route={R} extras={extras} hideActions={['PR.convert', 'SUBCON.release', 'SCHEDULE.mark_released']} />} />
          <Route path=":kind/:number/edit" element={<DocForm module="mm" route={R} />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
