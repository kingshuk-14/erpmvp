import { useState } from 'react';
import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { http, qs, useQuery } from '../../api.js';
import { downloadText } from '../../docs/download.js';
import { downloadPdf } from '../../docs/pdfDownload.js';
import { B1_SPECS } from '../b1/specs.js';
import { B2_SPECS } from '../b2/specs.js';
import { W1_SPECS } from '../w1/specs.js';
import { W2_FINCO_SPECS } from '../w2/fincoSpecs.js';
import { W3_FI_SPECS } from '../w3/fiSpecs.js';
import { W1C_SPECS } from '../w1/commercialSpecs.js';
import { W2C_SPECS } from '../w2/commercialSpecs.js';
import { W3P_SPECS } from '../w3/copsSpecs.js';
import { W3C_SPECS } from '../w3/commercialSpecs.js';
import { W4C_SPECS } from '../w4/commercialSpecs.js';
import { W4P_SPECS, W4Q_SPECS } from '../w4/ppqmSpecs.js';
import { W4_SPECS } from '../w4/specs.js';
import { HCM_B1_SPECS } from '../hcm/hcmB1Specs.js';

// Wave A1 read-only reports (FI asset schedule and forecast, due schedule, accruals; CO reconciliation, line items, period report; PS utilisation).
// Wave A2 adds the ledger-dimension reports (trial balance and profit and loss by profit centre, segment, project, WBS element, cost centre or practice) with a CSV export.
// One page component renders any of them from a spec: the filter fields, the endpoint and how to show the answer. It uses only the existing Card,
// PageHeader, Async and Empty components and the shared table and form classes, so it needs no styles of its own.

const monthStart = () => `${new Date().toISOString().slice(0, 8)}01`;
const today = () => new Date().toISOString().slice(0, 10);
const year = () => new Date().getFullYear();
const DIMENSIONS = ['profitCentre', 'segment', 'project', 'wbs', 'costCentre', 'practice'];

/** The query the filter sends: blanks are left out. */
export const cleanQuery = (applied) => Object.fromEntries(Object.entries(applied).filter(([, v]) => v !== ''));

/** The request path and query: a ':project' segment takes the project number from the filter; blanks are left out of the query. */
export const resolve = (base, applied) => {
  const seg = base.match(/:(\w+)/);   // ':project', ':po', ':asn', ':number' take their value from the filter form
  if (seg) { const { [seg[1]]: v, ...rest } = applied; return `${base.replace(seg[0], encodeURIComponent(v ?? ''))}${qs(cleanQuery(rest))}`; }
  return `${base}${qs(cleanQuery(applied))}`;
};

export const A1_SPECS = {
  'asset-schedule': { title: 'Asset depreciation schedule', subtitle: 'Opening, additions, depreciation, disposals and closing value per asset for a period.', path: '/api/finance/a1/assets/schedule',
    fields: [['company', 'Company code', '1000'], ['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'asset-forecast': { title: 'Depreciation forecast', subtitle: 'Planned depreciation per month, computed from the asset master. Nothing is posted.', path: '/api/finance/a1/assets/forecast',
    fields: [['company', 'Company code', '1000'], ['start', 'Start month (YYYY-MM)', () => today().slice(0, 7)], ['months', 'Months', '12']] },
  'due-schedule': { title: 'Due schedule by payment term', subtitle: 'Open items with the due date and cash-discount dates their payment term gives.', path: '/api/finance/a1/terms/due-schedule',
    fields: [['company', 'Company code', '1000'], ['type', 'AP or AR', 'AP'], ['partner', 'Partner (optional)', ''], ['asOf', 'As of (YYYY-MM-DD)', today]] },
  'accrual-report': { title: 'Accruals and deferrals report', subtitle: 'Accrual postings of the engine by period and cost object.', path: '/api/finance/a1/accruals/report',
    fields: [['company', 'Company code', '1000'], ['from', 'From period (optional)', ''], ['to', 'To period (optional)', ''], ['object', 'Cost object (optional)', '']] },
  'reconciliation': { title: 'FI-CO reconciliation', subtitle: 'Expense postings of the general ledger against the actuals of Controlling, with the differences.', path: '/api/co/a1/reconciliation',
    fields: [['company', 'Company code', '1000'], ['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'line-items': { title: 'Cost-centre line items', subtitle: 'Actual line items with the originating document; the saved variant fills the filters.', path: '/api/co/a1/line-items',
    fields: [['company', 'Company code', '1000'], ['costCentre', 'Cost centre (optional)', ''], ['from', 'From (optional)', ''], ['to', 'To (optional)', ''], ['elementFrom', 'Cost element from', ''], ['elementTo', 'Cost element to', ''], ['variant', 'Variant (optional)', '']] },
  'period-report': { title: 'Cost-centre period report', subtitle: 'Actual by period against the plan of the chosen version, with the variance.', path: '/api/co/a1/period-report',
    fields: [['company', 'Company code', '1000'], ['year', 'Year', year], ['costCentre', 'Cost centre (optional)', ''], ['elementFrom', 'Cost element from', ''], ['elementTo', 'Cost element to', ''], ['variant', 'Variant (optional)', ''], ['plan', 'Plan (optional)', '']] },
  'utilisation': { title: 'Resource utilisation', subtitle: 'Booked hours against capacity, split by utilisation category.', path: '/api/ps/a1/utilisation',
    fields: [['company', 'Company code (optional)', ''], ['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'ap-ageing': { title: 'Vendor ageing with MSME due dates', subtitle: 'Open vendor items with the payment-term due date, the MSME date (item date plus fi.ap.msme.max_days, only while the control is on and the days are set), the date used, and the days overdue. Nothing is posted.',
    path: '/api/finance/a2/ap/ageing', fields: [['company', 'Company code', '1000'], ['asOf', 'As of (YYYY-MM-DD)', today], ['vendor', 'Vendor (optional)', ''], ['msmeOnly', 'MSME vendors only', 'false', ['false', 'true']]] },
  'ap-advances': { title: 'Open vendor advances and payments on account', subtitle: 'Debit items on vendors that are not yet applied to an invoice: advances, payments on account and credit memos.',
    path: '/api/finance/a2/ap/advances', fields: [['company', 'Company code', '1000'], ['asOf', 'As of (YYYY-MM-DD)', today], ['vendor', 'Vendor (optional)', '']] },
  'ap-claims': { title: 'Expense claim status', subtitle: 'Claims by status with the booking and reimbursement documents.',
    path: '/api/finance/a2/ap/expense-claims', fields: [['company', 'Company code', '1000'], ['from', 'From (optional)', ''], ['to', 'To (optional)', ''], ['employee', 'Employee number (optional)', ''], ['status', 'Status (optional)', '']] },
  'billing-preview': { title: 'Billing run preview', subtitle: 'What a billing run would bill for the period: approved billable hours at the rate card, milestones achieved and periods due, and why other hours are skipped. Nothing is created.', path: '/api/ps/a2/billing/preview',
    fields: [['company', 'Company code', '1000'], ['from', 'Bill work from (YYYY-MM-DD)', monthStart], ['to', 'Bill work to (YYYY-MM-DD)', today], ['project', 'Project (optional)', '']] },
  'billing-reconciliation': { title: 'Billing reconciliation', subtitle: 'Approved hours against hours billed and unbilled per project, with the reason an hour is not yet billable.', path: '/api/ps/a2/billing/reconciliation',
    fields: [['company', 'Company code', '1000'], ['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'results-analysis': { title: 'Results analysis (revenue recognition)', subtitle: 'Revenue recognised to date against revenue billed, per revenue contract: the contract asset, contract liability, deferred revenue and WIP a run would post. Read only; posting needs the signed method (A-1301).', path: '/api/ps/a2/revenue/results-analysis',
    fields: [['company', 'Company code', '1000'], ['to', 'Period end (YYYY-MM-DD)', today]] },
  'revenue-roll-forward': { title: 'Contract asset and liability roll-forward', subtitle: 'Opening difference plus revenue recognised minus revenue billed equals the closing difference, with a control against the posted run.', path: '/api/ps/a2/revenue/roll-forward',
    fields: [['company', 'Company code', '1000'], ['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'dim-pl': { title: 'Profit and loss by dimension', subtitle: 'Income, expense and profit per profit centre, segment, project, WBS element, cost centre or practice, from the dimensions on each journal line. Lines without the dimension are shown as (none). Needs fi.ledger.dimensions.enabled to show anything else.',
    path: '/api/finance/a2/dimensions/profit-and-loss', export: '/api/finance/a2/dimensions/profit-and-loss/export',
    fields: [['company', 'Company code', '1000'], ['by', 'Group by', 'profitCentre', DIMENSIONS], ['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'dim-tb': { title: 'Trial balance by dimension', subtitle: 'Net balance per account for each value of a dimension; give a value to see one profit centre, segment, project or cost centre. Year-end closing entries are left out.',
    path: '/api/finance/a2/dimensions/trial-balance', export: '/api/finance/a2/dimensions/trial-balance/export',
    fields: [['company', 'Company code', '1000'], ['by', 'Group by', 'profitCentre', DIMENSIONS], ['value', 'Value (optional; (none) = lines without it)', ''], ['from', 'From (optional)', ''], ['asOf', 'As of (optional)', today]] },
  'gst-itc': { title: 'Input tax credit workings', subtitle: 'Credit claimed, reversed and net per status (eligible, ineligible, blocked) and tax component, with the document lines behind it. Workings from the tax register of documents posted with the GST determination (A-1303); not a return.',
    path: '/api/finance/a2/gst/itc', export: '/api/finance/a2/gst/itc/export',
    fields: [['company', 'Company code', '1000'], ['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'gst-liability': { title: 'Tax liability register', subtitle: 'Output tax, tax payable on reverse charge, eligible input tax credit and net payable per period and tax component, from the tax register (A-1303). Cancellations and credit documents reduce the period they happen in.',
    path: '/api/finance/a2/gst/liability', export: '/api/finance/a2/gst/liability/export',
    fields: [['company', 'Company code', '1000'], ['from', 'From (YYYY-MM-DD)', monthStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'gst-status': { title: 'GST determination status', subtitle: 'Whether the GST determination is on and signed off, how much configuration is loaded, and what would make a document refuse. Nothing ships: load states, registrations, HSN/SAC, tax rules and rule tables in the Admin Console or by CSV import.',
    path: '/api/finance/a2/gst/status', fields: [['company', 'Company code', '1000']] },
};

Object.assign(A1_SPECS, B1_SPECS);   // wave B1 specs live in modules/b1/specs.js
Object.assign(A1_SPECS, HCM_B1_SPECS);   // HCM gap wave B1/B2 reports live in modules/hcm/hcmB1Specs.js
Object.assign(A1_SPECS, B2_SPECS);   // wave B2 specs (FI, CO, PS, CRM, MM, SRC) live in modules/b2/specs.js
Object.assign(A1_SPECS, W1_SPECS);   // gap wave 1 specs (FI, CO, PS) live in modules/w1/specs.js
Object.assign(A1_SPECS, W3_FI_SPECS);   // gap wave 3 Finance specs live in modules/w3/fiSpecs.js
Object.assign(A1_SPECS, W2_FINCO_SPECS);   // gap wave 2 specs (FI, CO, PS) live in modules/w2/fincoSpecs.js
A1_SPECS.reconciliation.export = '/api/co/w1/reconciliation/export';   // CO-003: the reconciliation as a CSV file
Object.assign(A1_SPECS, W1C_SPECS);   // gap wave 1 specs (CRM, SD, MM, SRC) live in modules/w1/commercialSpecs.js
Object.assign(A1_SPECS, W2C_SPECS);   // gap wave 2 specs (CRM, SD, MM, SRC) live in modules/w2/commercialSpecs.js
Object.assign(A1_SPECS, W3P_SPECS);   // gap wave 3 Controlling and Project specs live in modules/w3/copsSpecs.js
Object.assign(A1_SPECS, W4P_SPECS, W4Q_SPECS);   // gap wave 4 Production Planning and Quality specs live in modules/w4/ppqmSpecs.js
Object.assign(A1_SPECS, W3C_SPECS);   // gap wave 3 commercial specs live in modules/w3/commercialSpecs.js
Object.assign(A1_SPECS, W4C_SPECS);   // gap wave 4 commercial specs live in modules/w4/commercialSpecs.js
Object.assign(A1_SPECS, W4_SPECS);   // gap wave 4 Plant Maintenance, Product Lifecycle and Warehouse specs live in modules/w4/specs.js
A1_SPECS['co-cost-report'].pdfPath = '/api/co/b2/reports/cost-report.pdf';   // CO-079

const label = (k) => k.replace(/([A-Z])/g, ' $1').replace(/[_.]/g, ' ').replace(/^./, (c) => c.toUpperCase());
const isRows = (v) => Array.isArray(v) && v.length > 0 && v.every((x) => x && typeof x === 'object' && !Array.isArray(x));
const cell = (v) => (v === null || v === undefined ? '' : typeof v === 'object' ? JSON.stringify(v) : String(v));
const numeric = (v) => typeof v === 'number';

function RowsTable({ title, rows }) {
  const cols = [...new Set(rows.flatMap((r) => Object.keys(r)))].filter((c) => rows.some((r) => r[c] === null || typeof r[c] !== 'object'));
  return (
    <Card title={`${title} (${rows.length})`}>
      <table className="tbl compact" aria-label={title}>
        <thead><tr>{cols.map((c) => <th key={c} className={rows.every((r) => numeric(r[c]) || r[c] == null) ? 'r' : undefined}>{label(c)}</th>)}</tr></thead>
        <tbody>{rows.map((r, i) => <tr key={i}>{cols.map((c) => <td key={c} className={numeric(r[c]) ? 'r num' : undefined}>{cell(r[c])}</td>)}</tr>)}</tbody>
      </table>
    </Card>
  );
}

export function Result({ data }) {
  if (isRows(data)) return <RowsTable title="Result" rows={data} />;
  if (Array.isArray(data) || data == null) return <Card><Empty>Nothing in this selection.</Empty></Card>;
  const scalars = Object.entries(data).filter(([, v]) => v === null || typeof v !== 'object');
  const tables = Object.entries(data).filter(([, v]) => isRows(v));
  const maps = Object.entries(data).filter(([, v]) => v && typeof v === 'object' && !Array.isArray(v) && Object.values(v).every((x) => x === null || typeof x !== 'object'));
  return (
    <>
      {scalars.length > 0 && <Card title="Summary"><dl className="kv" aria-label="Summary">{scalars.map(([k, v]) => <div key={k}><dt>{label(k)}</dt><dd className="num">{cell(v)}</dd></div>)}</dl></Card>}
      {maps.map(([k, v]) => <Card key={k} title={label(k)}><dl className="kv" aria-label={label(k)}>{Object.entries(v).map(([a, b]) => <div key={a}><dt>{a}</dt><dd className="num">{cell(b)}</dd></div>)}</dl></Card>)}
      {tables.map(([k, v]) => <RowsTable key={k} title={label(k)} rows={v} />)}
      {scalars.length === 0 && tables.length === 0 && maps.length === 0 && <Card><Empty>Nothing in this selection.</Empty></Card>}
    </>
  );
}

export function A1Report({ spec }) {
  const initial = () => Object.fromEntries(spec.fields.map(([k, , d]) => [k, typeof d === 'function' ? String(d()) : d]));
  const [f, setF] = useState(initial);
  const [applied, setApplied] = useState(f);
  const target = (base) => resolve(base, applied);
  const q = useQuery(() => (spec.pdf || spec.csvOnly ? Promise.resolve({}) : http('GET', target(spec.path))), [spec.path, JSON.stringify(applied)]);
  const [pdfError, setPdfError] = useState('');
  const print = async () => { setPdfError(''); try { downloadPdf(await http('GET', target(spec.path))); } catch (e) { setPdfError(e.message || 'The PDF could not be made.'); } };
  const printAlso = async () => { setPdfError(''); try { downloadPdf(await http('GET', target(spec.pdfPath))); } catch (e) { setPdfError(e.message || 'The PDF could not be made.'); } };
  const exp = async () => { const x = await http('GET', target(spec.export)); downloadText(x.filename, x.content, x.mediaType); };
  return (
    <>
      <PageHeader title={spec.title} subtitle={spec.subtitle} />
      <Card>
        <form className="form-grid" aria-label="Filter" onSubmit={(e) => { e.preventDefault(); setApplied(f); }}>
          {spec.fields.map(([k, l, , options]) => (
            <label key={k}>{l}
              {options ? <select value={f[k]} onChange={(e) => setF({ ...f, [k]: e.target.value })}>{options.map((o) => <option key={o} value={o}>{o}</option>)}</select>
                : <input value={f[k]} onChange={(e) => setF({ ...f, [k]: e.target.value })} />}
            </label>
          ))}
          {!spec.pdf && !spec.csvOnly && <button type="submit" className="btn primary">Show</button>}
          {spec.export && <button type="button" className="btn" onClick={exp}>Download CSV</button>}
          {spec.pdfPath && <button type="button" className="btn" onClick={printAlso}>Download PDF</button>}
          {spec.pdf && <button type="button" className="btn primary" onClick={print}>Download PDF</button>}
        </form>
      </Card>
      {pdfError && <Card><p role="alert" className="error">{pdfError}</p></Card>}
      {spec.pdf || spec.csvOnly ? null : <Async q={q}>{(r) => <Result data={r} />}</Async>}
    </>
  );
}

export const a1Page = (key) => () => <A1Report key={key} spec={A1_SPECS[key]} />;
