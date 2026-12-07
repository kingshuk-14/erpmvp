import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Async, Badge, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { mmMaterials } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';

const money = (v) => showValue({ type: 'MONEY' }, v);
const OPS = ['EQ', 'NE', 'GT', 'GE', 'LT', 'LE', 'CONTAINS', 'IN'];

/** MM-001: find materials by class (with subclasses) and one characteristic. */
export function ClassificationSearch() {
  const [f, setF] = useState({ class: '', characteristic: '', op: 'EQ', value: '' });
  const [applied, setApplied] = useState({});
  const q = useQuery(() => mmMaterials.classSearch(applied), [JSON.stringify(applied)]);
  return (
    <>
      <PageHeader title="Material classification search" subtitle="Find materials by class (subclasses included) and a characteristic, in any classification scheme set up in the Admin Console (Material classes, Characteristics)." />
      <Card>
        <form className="form-grid" aria-label="Characteristic search" onSubmit={(e) => { e.preventDefault(); setApplied(Object.fromEntries(Object.entries(f).filter(([, v]) => v !== ''))); }}>
          <label>Class<input value={f.class} onChange={(e) => setF({ ...f, class: e.target.value })} placeholder="e.g. ITEM_MRO" /></label>
          <label>Characteristic<input value={f.characteristic} onChange={(e) => setF({ ...f, characteristic: e.target.value })} placeholder="e.g. DEMO_LENGTH_MM" /></label>
          <label>Operator<select value={f.op} onChange={(e) => setF({ ...f, op: e.target.value })}>{OPS.map((o) => <option key={o}>{o}</option>)}</select></label>
          <label>Value<input value={f.value} onChange={(e) => setF({ ...f, value: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary">Search</button></div>
        </form>
        {q.error && !q.data && <div className="alert error" role="alert">{(q.error.errors ?? [String(q.error)]).join(' ')}</div>}
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No classified material matches.</Empty> : (
          <table className="tbl compact" aria-label="Classified materials">
            <thead><tr><th>Material</th><th>Class</th><th>Scheme</th><th>Kind</th><th>Characteristics</th><th>Classification</th></tr></thead>
            <tbody>{rows.map((r) => (
              <tr key={r.classification}><td className="mono">{r.material}</td><td>{r.class} <span className="muted">{r.className}</span></td><td>{r.scheme}</td><td>{r.kindOfItem && <Badge tone="gray">{r.kindOfItem}</Badge>}</td>
                <td>{Object.entries(r.values ?? {}).map(([k, v]) => `${k} = ${v}`).join(', ')}</td><td><Link to={`/mm/matclassify/${r.classification}`}>{r.classification}</Link></td></tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

/** MM-010: import an e-catalogue, search it, collect a cart and turn it into a purchase requisition; start a punch-out session. */
export function Shop() {
  const { can } = useAuth();
  const nav = useNavigate();
  const [text, setText] = useState('');
  const [cart, setCart] = useState({});
  const [dest, setDest] = useState({ companyCode: '1000', plant: '' });
  const [run, st] = useAction();
  const items = useQuery(() => mmMaterials.catalogueSearch(text, ''), [text]);
  const key = (i) => `${i.catalogue}|${i.sku}`;
  const lines = Object.values(cart);
  return (
    <>
      <PageHeader title="E-catalogue" subtitle="Order indirect (MRO) items from the active vendor catalogues. The cart becomes a draft purchase requisition and follows the normal approval." />
      <Feedback state={st} />
      <Card title="Search">
        <label className="inline"><span className="muted">Item</span><input value={text} onChange={(e) => setText(e.target.value)} aria-label="Catalogue search" placeholder="article number or words" /></label>
        <Async q={items}>{(rows) => rows.length === 0 ? <Empty>No active catalogue item matches.</Empty> : (
          <table className="tbl compact" aria-label="Catalogue items">
            <thead><tr><th>Article</th><th>Description</th><th>Vendor</th><th className="r">Price</th><th>Unit</th><th>Catalogue</th><th /></tr></thead>
            <tbody>{rows.map((i) => (
              <tr key={key(i)}><td className="mono">{i.sku}</td><td>{i.description}</td><td className="mono">{i.vendor}</td><td className="r num">{money(i.unitPrice)} {i.currency}</td><td>{i.uom}</td><td className="mono">{i.catalogue}</td>
                <td>{i.orderable ? <button className="btn" aria-label={`Add ${i.sku}`} onClick={() => setCart({ ...cart, [key(i)]: { ...i, qty: (cart[key(i)]?.qty ?? 0) + 1 } })}>Add to cart</button> : <Badge tone="gray">not mapped to a material</Badge>}</td></tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
      <Card title={`Cart (${lines.length})`}>
        {lines.length === 0 ? <Empty>The cart is empty.</Empty> : (
          <table className="tbl compact" aria-label="Cart">
            <thead><tr><th>Article</th><th>Description</th><th className="r">Quantity</th><th className="r">Value</th><th /></tr></thead>
            <tbody>{lines.map((l) => (
              <tr key={key(l)}><td className="mono">{l.sku}</td><td>{l.description}</td>
                <td className="r"><input className="amt" aria-label={`Quantity ${l.sku}`} value={l.qty} onChange={(e) => setCart({ ...cart, [key(l)]: { ...l, qty: e.target.value } })} /></td>
                <td className="r num">{money(Math.round(Number(l.qty || 0) * l.unitPrice))}</td><td><button className="btn" onClick={() => { const c = { ...cart }; delete c[key(l)]; setCart(c); }}>Remove</button></td></tr>
            ))}</tbody>
          </table>
        )}
        {can('mm.pr.create') && lines.length > 0 && (
          <form className="form-grid" aria-label="Create requisition from cart" onSubmit={async (e) => {
            e.preventDefault();
            const r = await run(() => mmMaterials.cart({ ...dest, items: lines.map((l) => ({ catalogue: l.catalogue, sku: l.sku, qty: Number(l.qty) })) }), 'Requisition created.');
            if (r) nav(`/mm/pr/${r.number}`);
          }}>
            <label>Company code<input value={dest.companyCode} onChange={(e) => setDest({ ...dest, companyCode: e.target.value })} /></label>
            <label>Plant<input value={dest.plant} onChange={(e) => setDest({ ...dest, plant: e.target.value })} /></label>
            <div className="self-end"><button className="btn primary" disabled={st.busy || !dest.plant}>Create purchase requisition</button></div>
          </form>
        )}
      </Card>
    </>
  );
}

export function CatalogueImport() {
  const [f, setF] = useState({ vendor: '', name: '', currency: 'INR', validFrom: '', validTo: '', csv: 'sku,description,uom,unitPrice,material,leadTimeDays\n' });
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  const submit = (dryRun) => async (e) => {
    e.preventDefault();
    const r = await run(() => mmMaterials.importCatalogue({ ...f, validFrom: f.validFrom || null, validTo: f.validTo || null, dryRun }), dryRun ? 'Checked, nothing saved.' : 'Catalogue imported as a draft.');
    if (r) setRes(r);
  };
  return (
    <>
      <PageHeader title="Import an e-catalogue" subtitle="Paste the vendor's CSV (prices in major units). The whole file is refused if one row is wrong; use Check first. Activate the draft catalogue to make it searchable." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Catalogue import" onSubmit={submit(false)}>
          <label>Vendor *<input value={f.vendor} onChange={(e) => setF({ ...f, vendor: e.target.value })} /></label>
          <label>Name *<input value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} /></label>
          <label>Currency *<input value={f.currency} onChange={(e) => setF({ ...f, currency: e.target.value })} /></label>
          <label>Valid from<input type="date" value={f.validFrom} onChange={(e) => setF({ ...f, validFrom: e.target.value })} /></label>
          <label>Valid to<input type="date" value={f.validTo} onChange={(e) => setF({ ...f, validTo: e.target.value })} /></label>
          <label className="wide">File content<textarea rows={8} value={f.csv} onChange={(e) => setF({ ...f, csv: e.target.value })} aria-label="Catalogue CSV" /></label>
          <div className="self-end"><button type="button" className="btn" onClick={submit(true)} disabled={st.busy}>Check (dry run)</button> <button className="btn primary" disabled={st.busy || !f.vendor || !f.name}>Import</button></div>
        </form>
        {res && (
          <div aria-label="Import result" role="status">
            <p>{res.accepted} of {res.rows} rows accepted{res.catalogue ? <>, saved as <Link to={`/mm/catalog/${res.catalogue}`}>{res.catalogue}</Link></> : ''}{res.unmapped ? `; ${res.unmapped} not mapped to a material` : ''}.</p>
            {(res.errors ?? []).length > 0 && <div className="alert error"><ul>{res.errors.map((x) => <li key={x}>{x}</li>)}</ul></div>}
          </div>
        )}
      </Card>
    </>
  );
}

export function PunchOut() {
  const nav = useNavigate();
  const [f, setF] = useState({ setup: '', companyCode: '1000', plant: '' });
  const [session, setSession] = useState(null);
  const [payload, setPayload] = useState('');
  const [run, st] = useAction();
  return (
    <>
      <PageHeader title="Punch-out" subtitle="Open a supplier's shop through the configured punch-out provider and bring the cart back as a purchase requisition. The built-in stub contacts nobody; a real provider needs approval A-120." />
      <Feedback state={st} />
      <Card title="1. Start a session">
        <form className="form-grid" aria-label="Start punch-out" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => mmMaterials.punchOutStart(f), 'Session started.'); if (r) setSession(r); }}>
          <label>Punch-out setup (code) *<input value={f.setup} onChange={(e) => setF({ ...f, setup: e.target.value })} /></label>
          <label>Company code<input value={f.companyCode} onChange={(e) => setF({ ...f, companyCode: e.target.value })} /></label>
          <label>Plant *<input value={f.plant} onChange={(e) => setF({ ...f, plant: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !f.setup || !f.plant}>Start</button></div>
        </form>
        {session && <p role="status">Session <strong className="mono">{session.session}</strong> ({session.provider}) opened; the shop is at <span className="mono">{session.url}</span>.</p>}
      </Card>
      {session && (
        <Card title="2. Cart returned by the supplier">
          <form className="form-grid" aria-label="Punch-out return" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => mmMaterials.punchOutReturn(session.session, payload), 'Requisition created from the cart.'); if (r) nav(`/mm/pr/${r.number}`); }}>
            <label className="wide">Returned cart (stub format: sku;quantity;unit price in minor units;currency, one item per line)<textarea rows={4} value={payload} onChange={(e) => setPayload(e.target.value)} aria-label="Returned cart" /></label>
            <div className="self-end"><button className="btn primary" disabled={st.busy || !payload.trim()}>Create requisition</button></div>
          </form>
        </Card>
      )}
    </>
  );
}

import { mmSub } from '../../docs/docApi.js';

/** MM-007: actions and reconciliation on a subcontracting order. */
export function SubconExtras({ doc }) {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [bump, setBump] = useState(0);
  const [f, setF] = useState({ sloc: '0001', recvQty: '', issue: {} });
  const n = doc.number;
  const rec = useQuery(() => (doc.status === 'DRAFT' || doc.status === 'CANCELLED' ? Promise.resolve([]) : mmSub.reconciliation(n)), [n, doc.status, bump, st.done]);
  // send() already invalidates every mounted query (the document and the reconciliation refetch); a hard page reload here raced with the user and with the e2e suite, so only the entered values are cleared.
  const after = async (fn, msg) => { const r = await run(fn, msg); if (r) { setBump(bump + 1); setF((x) => ({ ...x, recvQty: '', issue: {} })); } };
  const comps = doc.data.lines ?? [];
  return (
    <>
      <Feedback state={st} />
      {doc.status === 'DRAFT' && can('mm.subcon.release') && <Card title="Release"><button className="btn primary" disabled={st.busy} onClick={() => after(() => mmSub.release(n), 'Released; the service purchase order was created.')}>Release and create the service purchase order</button></Card>}
      {['RELEASED', 'PARTIALLY_RECEIVED', 'RECEIVED'].includes(doc.status) && (
        <>
          {doc.data.po && <p>Service purchase order <Link to={`/mm/po/${doc.data.po}`}>{doc.data.po}</Link> (invoice the service charge there).</p>}
          <Card title="Components at the job-worker and reconciliation">
            <Async q={rec}>{(rows) => (
              <table className="tbl compact" aria-label="Reconciliation">
                <thead><tr><th>Component</th><th className="r">Issued</th><th className="r">Consumed</th><th className="r">Standard</th><th className="r">Variance</th><th className="r">Returned</th><th className="r">Written off</th><th className="r">At vendor</th><th className="r">Value at vendor</th></tr></thead>
                <tbody>{rows.map((r) => <tr key={r.material}><td className="mono">{r.material}</td><td className="r num">{r.issuedMilli / 1000}</td><td className="r num">{r.consumedMilli / 1000}</td><td className="r num">{r.standardMilli / 1000}</td><td className="r num">{r.varianceMilli / 1000}</td><td className="r num">{r.returnedMilli / 1000}</td><td className="r num">{r.writtenOffMilli / 1000}</td><td className="r num">{r.atVendorMilli / 1000}</td><td className="r num">{money(r.valueAtVendor)}</td></tr>)}</tbody>
              </table>
            )}</Async>
          </Card>
          {doc.status !== 'RECEIVED' && can('mm.subcon.issue') && (
            <Card title="Issue components">
              <form className="form-grid" aria-label="Issue components" onSubmit={(e) => { e.preventDefault(); const lines = comps.filter((c) => Number(f.issue[c.material]) > 0).map((c) => ({ material: c.material, qty: Number(f.issue[c.material]), storageLocation: f.sloc })); after(() => mmSub.issue(n, lines), 'Components issued.'); }}>
                <label>Storage location<input value={f.sloc} onChange={(e) => setF({ ...f, sloc: e.target.value })} /></label>
                {comps.map((c) => <label key={c.material}>Issue {c.material}<input className="amt" aria-label={`Issue ${c.material}`} value={f.issue[c.material] ?? ''} onChange={(e) => setF({ ...f, issue: { ...f.issue, [c.material]: e.target.value } })} /></label>)}
                <div className="self-end"><button className="btn primary" disabled={st.busy}>Issue to the job-worker</button></div>
              </form>
            </Card>
          )}
          {doc.status !== 'RECEIVED' && can('mm.subcon.receive') && (
            <Card title="Receive the sub-assembly">
              <form className="form-grid" aria-label="Receive sub-assembly" onSubmit={(e) => { e.preventDefault(); after(() => mmSub.receive(n, { qty: Number(f.recvQty), storageLocation: f.sloc }), 'Received; components consumed.'); }}>
                <label>Quantity received<input className="amt" aria-label="Quantity received" value={f.recvQty} onChange={(e) => setF({ ...f, recvQty: e.target.value })} /></label>
                <div className="self-end"><button className="btn primary" disabled={st.busy || !f.recvQty}>Receive and consume components</button></div>
              </form>
            </Card>
          )}
          {can('mm.subcon.close') && <Card title="Close"><button className="btn" disabled={st.busy} onClick={() => after(() => mmSub.close(n, true), 'Closed; anything left at the job-worker was written off.')}>Close and write off what is left at the job-worker</button></Card>}
        </>
      )}
    </>
  );
}

export function VendorRanking() {
  const q = useQuery(() => mmSub.ranking(), []);
  return (
    <>
      <PageHeader title="Vendor evaluation" subtitle="Scorecard tier and risk tier from Sourcing (SRC); the shortfalls are measured against the thresholds in Configuration items (mm.vendor.*)." />
      <Card>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No scorecards yet. Run the scorecards in Sourcing.</Empty> : (
          <table className="tbl compact" aria-label="Vendor ranking">
            <thead><tr><th>Vendor</th><th>Tier</th><th className="r">Score</th><th>Risk</th><th>Shortfalls</th></tr></thead>
            <tbody>{rows.map((r) => <tr key={r.vendor}><td className="mono">{r.vendor}</td><td><Badge tone={r.scorecardTier === 'A' ? 'green' : r.scorecardTier === 'C' ? 'red' : 'gray'}>{r.scorecardTier ?? '-'}</Badge></td><td className="r num">{r.overall ?? '-'}</td><td>{r.riskTier ?? '-'}</td><td>{(r.shortfalls ?? []).join(' ') || 'meets the thresholds'}</td></tr>)}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

export function StockAtVendor() {
  const q = useQuery(() => mmSub.atVendor(''), []);
  return (
    <>
      <PageHeader title="Stock at vendor" subtitle="Components issued to job-workers and not yet consumed, returned or written off." />
      <Card>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>Nothing is at a job-worker.</Empty> : (
          <table className="tbl compact" aria-label="Stock at vendor">
            <thead><tr><th>Subcontracting order</th><th>Vendor</th><th>Component</th><th className="r">Quantity</th><th className="r">Value</th></tr></thead>
            <tbody>{rows.map((r) => <tr key={`${r.subcontract}|${r.material}`}><td><Link to={`/mm/subcon/${r.subcontract}`}>{r.subcontract}</Link></td><td className="mono">{r.vendor}</td><td className="mono">{r.material}</td><td className="r num">{r.atVendorMilli / 1000}</td><td className="r num">{money(r.value)}</td></tr>)}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

export function SupplierRisk() {
  const q = useQuery(() => mmSub.supplierRisk(), []);
  return (
    <>
      <PageHeader title="Supplier risk" subtitle="Rule-based score from the sourcing scorecard, the sourcing risk snapshot and an external signal (stub provider: signals typed in under External risk signals). Higher is riskier." />
      <Card>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No suppliers to score.</Empty> : (
          <table className="tbl compact" aria-label="Supplier risk">
            <thead><tr><th>Vendor</th><th>Tier</th><th className="r">Score</th><th className="r">Performance</th><th className="r">Sourcing</th><th className="r">External</th><th className="r">Open order value</th><th>Drivers</th></tr></thead>
            <tbody>{rows.map((r) => <tr key={r.vendor}><td className="mono">{r.vendor}</td><td><Badge tone={r.tier === 'HIGH' ? 'red' : r.tier === 'MEDIUM' ? 'amber' : r.tier === 'LOW' ? 'green' : 'gray'}>{r.tier}</Badge></td><td className="r num">{r.score ?? '-'}</td><td className="r num">{r.performanceRisk ?? '-'}</td><td className="r num">{r.sourcingRisk ?? '-'}</td><td className="r num">{r.externalRisk ?? '-'}</td><td className="r num">{showValue({ type: 'MONEY' }, r.openOrderValue)}</td><td>{(r.drivers ?? []).join('; ')}</td></tr>)}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

export function Forecast() {
  const [f, setF] = useState({ material: '', plant: '', method: 'MOVING_AVERAGE', horizon: '6' });
  const [run, setRun] = useState(null);
  const q = useQuery(() => (run ? mmSub.forecast(run) : Promise.resolve(null)), [run]);
  return (
    <>
      <PageHeader title="Demand forecast" subtitle="From the monthly goods issues of the material. Advice for planners: nothing is ordered or posted from it. ML uses the configured provider (the built-in one is a stub trend line)." />
      <Card>
        <form className="row" onSubmit={(e) => { e.preventDefault(); setRun({ ...f }); }}>
          <input aria-label="Material" placeholder="Material" value={f.material} onChange={(e) => setF({ ...f, material: e.target.value })} />
          <input aria-label="Plant" placeholder="Plant" value={f.plant} onChange={(e) => setF({ ...f, plant: e.target.value })} />
          <select aria-label="Method" value={f.method} onChange={(e) => setF({ ...f, method: e.target.value })}>{['MOVING_AVERAGE', 'EXPONENTIAL', 'SEASONAL', 'ML'].map((m) => <option key={m}>{m}</option>)}</select>
          <input aria-label="Horizon" type="number" min="1" max="36" value={f.horizon} onChange={(e) => setF({ ...f, horizon: e.target.value })} />
          <button className="btn primary" type="submit">Forecast</button>
        </form>
      </Card>
      {run && <Card><Async q={q}>{(r) => r && (
        <>
          <p>Method {r.method}{r.model ? ` (${r.model})` : ''}. Backtest: mean absolute error {r.backtestMaeMilli < 0 ? '-' : r.backtestMaeMilli / 1000}, error {r.backtestMapeBp < 0 ? '-' : (r.backtestMapeBp / 100).toFixed(1) + ' %'} over {r.backtestPoints} months. {r.note}</p>
          <table className="tbl compact" aria-label="Forecast">
            <thead><tr><th>Month</th><th className="r">Forecast quantity</th></tr></thead>
            <tbody>{r.forecast.map((x) => <tr key={x.month}><td className="mono">{x.month}</td><td className="r num">{x.qtyMilli / 1000}</td></tr>)}</tbody>
          </table>
        </>
      )}</Async></Card>}
    </>
  );
}

export function TradeExtras({ doc }) {
  const checks = useQuery(() => mmSub.checks(doc.number), [doc.number, doc.status]);
  const landed = useQuery(() => mmSub.landedCost(doc.number), [doc.number]);
  return (
    <>
      <Card title="Compliance checks (configured; none ship with the product)">
        <Async q={checks}>{(rows) => rows.length === 0 ? <Empty>No checks are configured for this direction.</Empty> : (
          <table className="tbl compact" aria-label="Compliance checks">
            <thead><tr><th>Check</th><th>Severity</th><th>Result</th><th>Detail</th></tr></thead>
            <tbody>{rows.map((r) => <tr key={r.check}><td>{r.name}</td><td>{r.severity}</td><td><Badge tone={r.result === 'PASS' ? 'green' : r.severity === 'BLOCK' ? 'red' : 'amber'}>{r.result}</Badge></td><td>{r.detail}</td></tr>)}</tbody>
          </table>
        )}</Async>
      </Card>
      <Card title="Landed cost (allocations posted so far; inventory valuation is not changed)">
        <Async q={landed}>{(r) => (
          <table className="tbl compact" aria-label="Landed cost">
            <thead><tr><th>Line</th><th>Material</th><th className="r">Goods value</th><th className="r">Costs</th><th className="r">Landed value</th><th className="r">Landed unit cost</th></tr></thead>
            <tbody>{r.lines.map((l) => <tr key={l.line}><td>{l.line}</td><td className="mono">{l.material}</td><td className="r num">{showValue({ type: 'MONEY' }, l.goodsValue)}</td><td className="r num">{showValue({ type: 'MONEY' }, l.costTotal)}</td><td className="r num">{showValue({ type: 'MONEY' }, l.landedValue)}</td><td className="r num">{showValue({ type: 'MONEY' }, l.landedUnitCost)}</td></tr>)}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}
