import { useState } from 'react';
import { Async, Card, PageHeader } from '../../components/ui.jsx';
import { http, qs, send, useQuery } from '../../api.js';
import { Feedback, useAction } from '../../admin/common.jsx';
import { downloadPdf } from '../../docs/pdfDownload.js';
import { DataTable } from '../ps/PsA1.jsx';

const today = () => new Date().toISOString().slice(0, 10);

/** Wave B2 billing due list and collective billing run (SD-055), with the pro forma of one delivery (SD-056). */
export function BillingRun() {
  const [company, setCompany] = useState('1000');
  const [customer, setCustomer] = useState('');
  const [asOf, setAsOf] = useState(today());
  const [delivery, setDelivery] = useState('');
  const [tick, setTick] = useState(0);
  const [result, setResult] = useState(null);
  const [run, st] = useAction();
  const q = useQuery(() => http('GET', `/api/sd/b2/billing/due${qs({ company, customer: customer || undefined, asOf: asOf || undefined })}`), [company, customer, asOf, tick]);
  const go = (preview) => run(async () => { const r = await send('POST', '/api/sd/b2/billing/run', { company, asOf: asOf || null, customer: customer || null, preview }); setResult(r); setTick((t) => t + 1); }, preview ? 'Preview done; nothing was created.' : 'Billing run done.');
  return (
    <>
      <PageHeader title="Billing due list and collective billing" subtitle="Deliveries with goods issued and quantity not yet billed. The run creates one invoice per due delivery (a draft unless sd.billing.run_post is on); blocked orders are skipped." />
      <Card>
        <div className="filters">
          <label>Company code <input value={company} onChange={(e) => setCompany(e.target.value)} /></label>{' '}
          <label>Customer (optional) <input value={customer} onChange={(e) => setCustomer(e.target.value)} /></label>{' '}
          <label>Goods issued up to <input value={asOf} onChange={(e) => setAsOf(e.target.value)} /></label>
        </div>
        <p><button type="button" className="btn" disabled={st.busy} onClick={() => go(true)}>Preview the run</button>{' '}
          <button type="button" className="btn primary" disabled={st.busy} onClick={() => go(false)}>Run billing</button></p>
        <Feedback state={st} />
      </Card>
      {result && <Card title={`Run result: ${result.created} created, ${result.posted} posted, ${result.failed} failed, ${result.skipped} skipped`}><DataTable rows={result.results} label="Run results" /></Card>}
      <Async q={q}>{(r) => <>
        <Card title="Due by customer"><DataTable rows={r.byCustomer} label="Due by customer" /></Card>
        <Card title="Deliveries to bill"><DataTable rows={r.rows} label="Due deliveries" /><p>{r.note}</p></Card>
      </>}</Async>
      <Card title="Pro forma invoice">
        <label>Delivery number <input aria-label="Delivery number" value={delivery} onChange={(e) => setDelivery(e.target.value)} /></label>{' '}
        <button type="button" className="btn" disabled={st.busy || !delivery} onClick={() => run(async () => downloadPdf(await http('GET', `/api/sd/b2/billing/proforma.pdf${qs({ delivery })}`)), 'PDF downloaded.')}>Download pro forma PDF</button>
      </Card>
    </>
  );
}

/** Wave B2 price mass change (SD-038): preview first, then apply; the old conditions end the day before. */
export function PriceMassChange() {
  const [f, setF] = useState({ conditionType: 'PRICE', materialPrefix: '', customer: '', percentBp: '500', addMinor: '', effectiveFrom: today() });
  const [result, setResult] = useState(null);
  const [run, st] = useAction();
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const go = (preview) => run(async () => {
    const body = { conditionType: f.conditionType, materialPrefix: f.materialPrefix || null, customer: f.customer || null, percentBp: f.percentBp === '' ? null : Number(f.percentBp), addMinor: f.addMinor === '' ? null : Number(f.addMinor), effectiveFrom: f.effectiveFrom, preview };
    setResult(await send('POST', '/api/sd/b2/conditions/mass-change', body));
  }, preview ? 'Preview done; nothing was changed.' : 'Prices changed.');
  return (
    <>
      <PageHeader title="Price mass change" subtitle="Raise or lower many conditions from a date. Each old condition ends the day before and a new one starts, so nothing is overwritten. Use either a percentage in basis points (500 = +5 %) or an amount per unit in minor units." />
      <Card>
        <div className="filters">
          <label>Condition type <select value={f.conditionType} onChange={set('conditionType')}>{['PRICE', 'DISCOUNT_PCT', 'DISCOUNT_AMT', 'SURCHARGE_PCT', 'SURCHARGE_AMT', 'MIN_PRICE'].map((t) => <option key={t}>{t}</option>)}</select></label>{' '}
          <label>Material starts with <input value={f.materialPrefix} onChange={set('materialPrefix')} /></label>{' '}
          <label>Customer <input value={f.customer} onChange={set('customer')} /></label>{' '}
          <label>Change in basis points <input value={f.percentBp} onChange={set('percentBp')} /></label>{' '}
          <label>or amount per unit (minor units) <input value={f.addMinor} onChange={set('addMinor')} /></label>{' '}
          <label>From date <input value={f.effectiveFrom} onChange={set('effectiveFrom')} /></label>
        </div>
        <p><button type="button" className="btn" disabled={st.busy} onClick={() => go(true)}>Preview</button>{' '}
          <button type="button" className="btn primary" disabled={st.busy} onClick={() => go(false)}>Apply</button></p>
        <Feedback state={st} />
      </Card>
      {result && <Card title={`${result.preview ? 'Preview' : 'Result'}: ${result.changed} to change, ${result.skipped} skipped`}><DataTable rows={result.rows} label="Mass change rows" /><p>{result.note}</p></Card>}
    </>
  );
}
