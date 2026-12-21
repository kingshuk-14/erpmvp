import { useState } from 'react';
import { Link, Navigate, Route, Routes, useNavigate } from 'react-router-dom';
import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { RequireAuth, useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { a1Page } from '../a1/A1Reports.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { ps } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import { NetworkImport, Resources, networkExtras } from './Network.jsx';
import { WipReport } from './Wip.jsx';
import { MarginReport, ProjectA1Extras } from './PsA1.jsx';
import { LABOUR_STATUS, hasUnrated, hoursText, statusCounts } from './labour.js';
import { w3pActionPage } from '../w3/copsActions.jsx';

const Utilisation = a1Page('utilisation');
const PsBacklog = a1Page('ps-backlog'), PsResourceFinder = a1Page('ps-resource-finder'), PsBudgetYear = a1Page('ps-budget-year'), PsMspExport = a1Page('ps-msp-export');
const PsAssignments = a1Page('ps-assignments'), PsOverAllocated = a1Page('ps-over-allocated'), PsContractLink = a1Page('ps-contract-link'), PsWbsDocuments = a1Page('ps-wbs-documents'), PsNetworkCost = a1Page('ps-network-cost'), PsInterest = a1Page('ps-interest'), PsOrderBacklog = a1Page('ps-order-backlog'), PsRebillable = a1Page('ps-rebillable'), PsMaterialReqs = a1Page('ps-material-reqs');
const PsSettlementReport = a1Page('ps-settlement-report'), PsOverheadPreview = a1Page('ps-overhead-preview'), PsCrossRecharge = a1Page('ps-cross-recharge'), PsFxResult = a1Page('ps-fx-result'), PsCrossRechargeDraft = w3pActionPage('ps-cross-recharge-draft');
const PsStatus = a1Page('ps-status'), PsProgramme = a1Page('ps-programme'), PsVersionCompare = a1Page('ps-version-compare');
const PsForecast = a1Page('ps-forecast'), PsDates = a1Page('ps-dates'), PsProgress = a1Page('ps-progress'), PsClosing = a1Page('ps-closing'), PsDue = a1Page('ps-due');
const BillingPreview = a1Page('billing-preview'), BillingReconciliation = a1Page('billing-reconciliation'), ResultsAnalysis = a1Page('results-analysis'), RevenueRollForward = a1Page('revenue-roll-forward');
const NAV = [
  ['/ps/portfolio', 'Portfolio', 'ps.portfolio.read'],
  ['/ps/settlement-report', 'Settlement of a project', 'ps.settlementreport.read'],
  ['/ps/pssettlement', 'Project settlements', 'ps.pssettlement.read'],
  ['/ps/overhead-preview', 'Project overhead to charge', 'ps.overhead.read'],
  ['/ps/ps_overhead', 'Project overhead runs', 'ps.ps_overhead.read'],
  ['/ps/cross-recharge', 'Labour of other companies', 'ps.crossrecharge.read'],
  ['/ps/cross-recharge-draft', 'Draft recharges from labour', 'ps.crossrecharge.draft'],
  ['/ps/fx-result', 'Project result in a second currency', 'ps.fxmargin.read'],
  ['/ps/utilisation', 'Resource utilisation', 'ps.utilisation.read'],
  ['/ps/cost-centres', 'Budget by cost centre', 'ps.budget.read'],
  ['/ps/pstemplate', 'Project templates', 'ps.pstemplate.read'],
  ['/ps/project', 'Projects', 'ps.project.read'],
  ['/ps/pscost', 'Cost bookings', 'ps.pscost.read'],
  ['/ps/psprogress', 'Progress reports', 'ps.psprogress.read'],
  ['/ps/psnetwork', 'Activity networks', 'ps.psnetwork.read'],
  ['/ps/network-import', 'Import schedule', 'ps.network.exchange'],
  ['/ps/resources', 'Resource loading', 'ps.network.analyse'],
  ['/ps/wip', 'Unbilled revenue (WIP)', 'ps.wip.read'],
  ['/ps/billplan', 'Billing plans', 'ps.billplan.read'],
  ['/ps/svcplan', 'Service billing plans', 'ps.svcplan.read'],
  ['/ps/billing-preview', 'Billing run preview', 'ps.billrun.read'],
  ['/ps/billrun', 'Billing runs', 'ps.billrun.read'],
  ['/ps/billing-reconciliation', 'Billing reconciliation', 'ps.billrun.read'],
  ['/ps/revcontract', 'Revenue contracts', 'ps.revcontract.read'],
  ['/ps/results-analysis', 'Results analysis', 'ps.rarun.read'],
  ['/ps/rarun', 'Results analysis runs', 'ps.rarun.read'],
  ['/ps/revenue-roll-forward', 'Contract asset/liability roll-forward', 'ps.rarun.read'],
  ['/ps/changeorder', 'Change orders', 'ps.changeorder.read'],
  ['/ps/gatereview', 'Stage-gate reviews', 'ps.gatereview.read'],
  ['/ps/psmember', 'Project team', 'ps.psmember.read'],
  ['/ps/psplan', 'Project plans', 'ps.psplan.read'],
  ['/ps/psbudget', 'Budget documents', 'ps.psbudget.read'],
  ['/ps/psrecon', 'Reconciliation runs', 'ps.psrecon.read'],
  ['/ps/margin', 'Project margin', 'ps.margin.read'],
  ['/ps/forecast', 'Forecast to complete', 'ps.forecast.read'],
  ['/ps/psforecast', 'Forecast documents', 'ps.psforecast.read'],
  ['/ps/dates', 'Dates and slip', 'ps.dates.read'],
  ['/ps/progress-measurement', 'Progress by method', 'ps.progressmeasure.read'],
  ['/ps/psactalloc', 'Activity and overhead allocation', 'ps.psactalloc.read'],
  ['/ps/pspartner', 'Project partners', 'ps.pspartner.read'],
  ['/ps/closing', 'Closing cockpit', 'ps.closing.read'],
  ['/ps/psperiodrun', 'Period runs', 'ps.psperiodrun.read'],
  ['/ps/due-list', 'Due list', 'ps.duelist.read'],
  ['/ps/status-report', 'Status report', 'ps.statusreport.read'],
  ['/ps/backlog', 'Contract backlog', 'ps.backlog.read'],
  ['/ps/assignments', 'Assignments and rates', 'ps.assignmentreport.read'],
  ['/ps/over-allocated', 'Over-allocated employees', 'ps.assignmentreport.read'],
  ['/ps/contract-link', 'Contract against billing plan', 'ps.contractlink.read'],
  ['/ps/wbs-documents', 'Project documents', 'ps.wbsdocuments.read'],
  ['/ps/network-cost', 'Network cost by type', 'ps.networkcost.read'],
  ['/ps/interest', 'Interest on funded cost', 'ps.projectinterest.read'],
  ['/ps/material-reqs', 'Material requirements', 'ps.materialreqs.read'],
  ['/ps/rebillable', 'Re-billable expenses', 'ps.rebillable.read'],
  ['/ps/order-backlog', 'Sales orders by project', 'ps.orderbacklog.read'],
  ['/ps/resource-finder', 'Resource finder', 'ps.resourcefinder.read'],
  ['/ps/pscontract', 'Customer contracts', 'ps.pscontract.read'],
  ['/ps/budget-year', 'Budget by fiscal year', 'ps.budgetyear.read'],
  ['/ps/export-msp', 'Export schedule (MSP XML)', 'ps.projectexport.read'],
  ['/ps/programme', 'Programme roll-up', 'ps.programme.read'],
  ['/ps/version-compare', 'Version comparison', 'ps.psversion.compare'],
];
const R = '/ps';
const money = (v) => showValue({ type: 'MONEY' }, v);
const today = () => new Date().toISOString().slice(0, 10);

function ReconcileExtras({ doc }) {
  const { can } = useAuth();
  const q = useQuery(() => (can('ps.budget.read') ? ps.reconciliation(doc.number) : Promise.resolve(null)), [doc.number, doc.version]);
  return (
    <Async q={q}>{(r) => !r ? null : (
      <Card title="Reconciliation with Controlling">
        <p role="status">{r.reconciled ? `All ${r.bookingsChecked} booking(s) are in Controlling at their own amount (${money(r.psTotal)}).` : `${r.differences.length} booking(s) differ: project ${money(r.psTotal)}, Controlling ${money(r.controllingTotal)} on cost centre ${r.costCentre}.`} The ledger (FI) is not part of this check: project bookings are management-accounting entries.</p>
        {!r.reconciled && <table className="tbl compact" aria-label="Reconciliation differences"><thead><tr><th>Booking</th><th>Status</th><th className="r">Project</th><th className="r">Controlling</th><th className="r">Difference</th></tr></thead>
          <tbody>{r.differences.map((x) => <tr key={x.booking}><td className="mono">{x.booking}</td><td>{x.status}</td><td className="r num">{money(x.psAmount)}</td><td className="r num">{money(x.controllingAmount)}</td><td className="r num">{money(x.difference)}</td></tr>)}</tbody></table>}
      </Card>
    )}</Async>
  );
}

function CostCentreView() {
  const [company, setCompany] = useState('1000');
  const q = useQuery(() => ps.costCentres(company), [company]);
  return (
    <>
      <PageHeader title="Budget by cost centre" subtitle="Budget and actual of the projects that collect their cost on each cost centre, with the share of every project." />
      <Card><div className="form-grid" role="group" aria-label="Filter"><label>Company code<input value={company} onChange={(e) => setCompany(e.target.value)} aria-label="Cost-centre view company" /></label></div></Card>
      <Card>
        <Async q={q}>{(r) => r.rows.length === 0 ? <Empty>No projects yet.</Empty> : (
          <>
            <p role="status">Total budget <strong className="num">{money(r.totalBudget)}</strong>, actual <strong className="num">{money(r.totalActual)}</strong>.</p>
            <table className="tbl compact" aria-label="Cost centres"><thead><tr><th>Cost centre</th><th className="r">Budget</th><th className="r">Actual</th><th className="r">Remaining</th><th className="r">Used %</th><th>Projects</th></tr></thead>
              <tbody>{r.rows.map((x) => <tr key={x.costCentre}><td className="mono">{x.costCentre}</td><td className="r num">{money(x.budget)}</td><td className="r num">{money(x.actual)}</td><td className="r num">{money(x.remaining)}</td><td className="r">{x.percent}</td><td>{x.projects.map((p) => p.project).join(', ')}</td></tr>)}</tbody></table>
          </>
        )}</Async>
      </Card>
    </>
  );
}

function BudgetExtras({ doc }) {
  const { can } = useAuth();
  const q = useQuery(() => ps.budget(doc.number), [doc.number, doc.version]);
  if (!can('ps.budget.read')) return null;
  return (
    <Card title="Budget against actual">
      <Async q={q}>{(r) => (
        <>
          <p role="status">Budget <strong className="num">{money(r.totalBudget)}</strong>, actual <strong className="num">{money(r.totalActual)}</strong>, remaining <strong className="num">{money(r.remaining)}</strong>. Parent elements roll up their children; blocked or rejected bookings are not counted.</p>
          <table className="tbl compact" aria-label="Budget against actual"><thead><tr><th>WBS</th><th>Name</th><th className="r">Budget</th><th className="r">Actual</th><th className="r">Remaining</th><th className="r">Used %</th></tr></thead>
            <tbody>{r.rows.map((x) => <tr key={x.wbs}><td className="mono">{x.wbs}</td><td>{x.name}</td><td className="r num">{money(x.budget)}</td><td className="r num">{money(x.actual)}</td><td className="r num">{money(x.remaining)}</td><td className="r">{x.percent}</td></tr>)}</tbody></table>
        </>
      )}</Async>
    </Card>
  );
}

const pct = (v) => (v == null ? '-' : v);

function EvmExtras({ doc }) {
  const { can } = useAuth();
  const [asOf, setAsOf] = useState('');
  const q = useQuery(() => ps.evm(doc.number, asOf), [doc.number, doc.version, asOf]);
  if (!can('ps.evm.read')) return null;
  return (
    <Card title="Earned value">
      <label>As of <input aria-label="Earned value as of" value={asOf} onChange={(e) => setAsOf(e.target.value)} placeholder="YYYY-MM-DD (blank = today)" /></label>
      <Async q={q}>{(r) => (
        <>
          <p role="status">As of {r.asOf}: CPI {pct(r.total.cpi)}, SPI {pct(r.total.spi)}, estimate at completion {r.total.eac == null ? 'not available' : money(r.total.eac)} against budget {money(r.total.bac)} ({r.eacMethod} method).</p>
          <table className="tbl compact" aria-label="Earned value"><thead><tr><th>WBS</th><th>Name</th><th className="r">BAC</th><th className="r">BCWS</th><th className="r">BCWP</th><th className="r">ACWP</th><th className="r">CV</th><th className="r">SV</th><th className="r">CPI</th><th className="r">SPI</th><th className="r">EAC</th><th className="r">ETC</th></tr></thead>
            <tbody>{[...r.rows, r.total].map((x) => <tr key={x.wbs}><td className="mono">{x.wbs}</td><td>{x.name}</td><td className="r num">{money(x.bac)}</td><td className="r num">{money(x.bcws)}</td><td className="r num">{money(x.bcwp)}</td><td className="r num">{money(x.acwp)}</td><td className="r num">{money(x.cv)}</td><td className="r num">{money(x.sv)}</td><td className="r num">{pct(x.cpi)}</td><td className="r num">{pct(x.spi)}</td><td className="r num">{x.eac == null ? '-' : money(x.eac)}</td><td className="r num">{x.etc == null ? '-' : money(x.etc)}</td></tr>)}</tbody></table>
          <p role="note">{r.assumption}</p>
        </>
      )}</Async>
    </Card>
  );
}

function LabourExtras({ doc }) {
  const { can } = useAuth();
  const [f, setF] = useState({ from: '', to: '' });
  const [run, st] = useAction();
  const [rev, setRev] = useState(0);
  const q = useQuery(() => (can('ps.labourcost.read') ? ps.labourCost(doc.number, f) : Promise.resolve(null)), [doc.number, doc.version, f.from, f.to, rev]);
  if (!can('ps.labourcost.read')) return null;
  return (
    <Card title="Labour cost (approved timesheet hours at grade cost rates)">
      <div className="form-grid" role="group" aria-label="Labour cost period">
        <label>From<input aria-label="Labour from" value={f.from} onChange={(e) => setF({ ...f, from: e.target.value })} placeholder="YYYY-MM-DD" /></label>
        <label>To<input aria-label="Labour to" value={f.to} onChange={(e) => setF({ ...f, to: e.target.value })} placeholder="YYYY-MM-DD" /></label>
      </div>
      <Async q={q}>{(r) => !r ? null : (
        <>
          <p role="status" data-testid="labour-summary">{hoursText(r.totalHoursMilli)} hour(s) charged to this project: ready to book {money(r.bookableCost)}, already booked {money(r.bookedCost)}, valued at bill rate {money(r.bookableBillValue)}. {statusCounts(r.lines).map(([s, n]) => `${n} ${s}`).join(', ')}</p>
          {(r.warnings ?? []).map((w, i) => <p key={i} role="alert" data-testid="labour-unallocated"><strong>Warning:</strong> {w}</p>)}
          {hasUnrated(r) && <p role="alert" data-testid="labour-unrated">{hoursText(r.unratedHoursMilli)} hour(s) could not be costed (no grade or no cost rate on the work date). They are not in any figure above and are never costed at zero: fix the grade or add the rate under Admin Console, Controlling, Cost rates.</p>}
          {r.lines.length === 0 ? <p>No approved timesheet hours name this project (the activity is the project number, optionally followed by /WBS element).</p> : (
            <table className="tbl compact" aria-label="Labour lines"><thead><tr><th>Timesheet</th><th>Employee</th><th>Grade</th><th>Date</th><th>WBS</th><th className="r">Hours</th><th>Rate</th><th className="r">Cost</th><th>Status</th></tr></thead>
              <tbody>{r.lines.map((x) => <tr key={x.key}><td className="mono">{x.timesheet}</td><td className="mono">{x.employee}</td><td>{x.grade || '-'}</td><td>{x.date}</td><td className="mono">{x.wbs || '-'}</td><td className="r num">{hoursText(x.hoursMilli)}</td><td className="mono">{x.rate || '-'}</td><td className="r num">{money(x.cost)}</td><td title={LABOUR_STATUS[x.status]}>{x.status}</td></tr>)}</tbody></table>
          )}
          <p role="note">{r.note}</p>
          {can('ps.labourcost.book') && (
            <>
              <button className="btn" disabled={st.busy || !r.enabled || r.bookableCost === 0} title={r.enabled ? '' : 'Switched off: configuration ps.labour_cost.enabled'} onClick={async () => {
                const b = await run(() => ps.bookLabourCost(doc.number, { from: f.from || null, to: f.to || null }), 'Labour cost booked to Controlling.');
                if (b) setRev((v) => v + 1);
              }}>Book ready lines to Controlling</button>
              {!r.enabled && <p role="note">Booking is switched off (configuration ps.labour_cost.enabled). The figures above are a preview only.</p>}
              <Feedback state={st} />
            </>
          )}
        </>
      )}</Async>
    </Card>
  );
}

function GateExtras({ doc }) {
  const { can } = useAuth();
  const q = useQuery(() => ps.gates(doc.number), [doc.number, doc.version]);
  if (!can('ps.gatereview.read')) return null;
  return (
    <Card title="Stage gates">
      <Async q={q}>{(r) => r.gates.length === 0 ? <p>No stage gates are configured (Reference data, Stage gates).</p> : (
        <table className="tbl compact" aria-label="Stage gates"><thead><tr><th>Gate</th><th>Name</th><th>State</th><th>Blocks</th><th>Review</th></tr></thead>
          <tbody>{r.gates.map((g) => <tr key={g.gate}><td className="mono">{g.gate}</td><td>{g.name}</td><td>{g.state}</td><td>{[g.blocksCost && 'cost', g.blocksBilling && 'billing'].filter(Boolean).join(', ') || '-'}</td><td>{g.review ? <Link to={`/ps/gatereview/${g.review}`}>{g.review}</Link> : (g.canStart ? 'ready to start' : '-')}</td></tr>)}</tbody></table>
      )}</Async>
    </Card>
  );
}

function PlanExtras({ doc }) {
  const inv = doc.data.invoices ?? [];
  if (doc.status === 'DRAFT') return null;
  return (
    <Card title="Invoices of this plan">
      <p role="status">Advance invoiced {money(doc.data.advanceInvoiced ?? 0)} of {money(doc.data.advanceAmount ?? 0)}, recovered {money(doc.data.advanceRecovered ?? 0)}; retention held {money(doc.data.retentionHeld ?? 0)}, released {money(doc.data.retentionReleased ?? 0)}.</p>
      {inv.length === 0 ? <p>Nothing invoiced yet.</p> : (
        <table className="tbl compact" aria-label="Plan invoices"><thead><tr><th>Invoice</th><th>Kind</th><th className="r">Net</th><th className="r">Tax</th><th>Status</th></tr></thead>
          <tbody>{inv.map((i) => <tr key={i.number}><td className="mono"><a href={`#/sd/projbill/${i.number}`}>{i.number}</a></td><td>{i.kind}</td><td className="r num">{money(i.net)}</td><td className="r num">{money(i.tax)}</td><td>{i.status}</td></tr>)}</tbody></table>
      )}
    </Card>
  );
}

function TemplateExtras({ doc }) {
  const nav = useNavigate();
  const [run, st] = useAction();
  const [f, setF] = useState({ name: '', companyCode: '1000', currency: 'INR', costCentre: '', startDate: today(), totalBudget: '' });
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  if (doc.status !== 'ACTIVE') return null;
  return (
    <Card title="Create a project from this template">
      <div className="form-grid" role="group" aria-label="New project">
        <label>Project name<input aria-label="New project name" value={f.name} onChange={set('name')} /></label>
        <label>Company code<input aria-label="New project company code" value={f.companyCode} onChange={set('companyCode')} /></label>
        <label>Currency<input aria-label="New project currency" value={f.currency} onChange={set('currency')} /></label>
        <label>Cost centre<input aria-label="New project cost centre" value={f.costCentre} onChange={set('costCentre')} /></label>
        <label>Start date<input aria-label="New project start date" value={f.startDate} onChange={set('startDate')} /></label>
        <label>Total budget (minor units)<input aria-label="New project budget" value={f.totalBudget} onChange={set('totalBudget')} /></label>
      </div>
      <button className="btn" disabled={st.busy} onClick={async () => {
        const r = await run(() => ps.instantiateTemplate(doc.number, { ...f, totalBudget: f.totalBudget === '' ? null : Number(f.totalBudget), createNetwork: true }), 'Project created.');
        if (r) nav(`/ps/project/${r.project}`);
      }}>Create project</button>
      <Feedback state={st} />
    </Card>
  );
}

const HEALTH = { RED: 'Red', AMBER: 'Amber', GREEN: 'Green', NO_DATA: 'No data' };

function Portfolio() {
  const [f, setF] = useState({ site: '', manager: '', status: '', groupBy: '', asOf: '' });
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const q = useQuery(() => ps.portfolio(f), [f.site, f.manager, f.status, f.groupBy, f.asOf]);
  return (
    <>
      <PageHeader title="Project portfolio" subtitle="Every project you may see with earned value, billing and gate position. Health is red or amber when CPI or SPI falls below the configured thresholds. Open a project for its WBS elements, cost bookings and gates." />
      <Card><div className="form-grid" role="group" aria-label="Filter">
        <label>Site<input value={f.site} onChange={set('site')} /></label>
        <label>Manager<input value={f.manager} onChange={set('manager')} /></label>
        <label>Status<select value={f.status} onChange={set('status')}><option value="">All</option>{['PLANNED', 'ACTIVE', 'CLOSED'].map((x) => <option key={x}>{x}</option>)}</select></label>
        <label>Group by<select value={f.groupBy} onChange={set('groupBy')}><option value="">None</option>{['site', 'manager', 'status', 'company'].map((x) => <option key={x}>{x}</option>)}</select></label>
        <label>As of<input value={f.asOf} onChange={set('asOf')} placeholder="YYYY-MM-DD" /></label>
      </div></Card>
      <Async q={q}>{(r) => (
        <>
          {r.totalsByCurrency.map((t) => <p key={t.currency} role="status">{t.currency}: {t.projects} project(s), budget {money(t.bac)}, earned {money(t.bcwp)}, actual {money(t.acwp)}, CPI {pct(t.cpi)}, SPI {pct(t.spi)}, estimate at completion {money(t.eac)}{t.projectsWithoutEstimate ? ` (${t.projectsWithoutEstimate} without an estimate)` : ''}; {t.red} red, {t.amber} amber; invoiced {money(t.invoiced)} of contract {money(t.contractValue)}.</p>)}
          {r.groups && <Card title={`By ${r.groupBy}`}><table className="tbl compact" aria-label="Groups"><thead><tr><th>{r.groupBy}</th><th className="r">Projects</th><th className="r">Budget</th><th className="r">Actual</th><th className="r">CPI</th><th className="r">SPI</th></tr></thead>
            <tbody>{r.groups.flatMap((g) => g.totalsByCurrency.map((t) => <tr key={g.group + t.currency}><td>{g.group}</td><td className="r">{t.projects}</td><td className="r num">{money(t.bac)}</td><td className="r num">{money(t.acwp)}</td><td className="r num">{pct(t.cpi)}</td><td className="r num">{pct(t.spi)}</td></tr>))}</tbody></table></Card>}
          <Card title="Projects">
            {r.rows.length === 0 ? <p>No projects.</p> : (
              <table className="tbl compact" aria-label="Portfolio"><thead><tr><th>Project</th><th>Name</th><th>Status</th><th>Site</th><th>Manager</th><th>Health</th><th className="r">Budget</th><th className="r">Earned</th><th className="r">Actual</th><th className="r">CPI</th><th className="r">SPI</th><th className="r">EAC</th><th className="r">Invoiced</th><th>Gates</th></tr></thead>
                <tbody>{r.rows.map((x) => <tr key={x.project}><td><Link className="mono" to={`/ps/project/${x.project}`}>{x.project}</Link></td><td>{x.name}</td><td>{x.status}</td><td>{x.site ?? '-'}</td><td>{x.manager ?? '-'}</td><td>{HEALTH[x.health]}</td><td className="r num">{money(x.bac)}</td><td className="r num">{money(x.bcwp)}</td><td className="r num">{money(x.acwp)}</td><td className="r num">{pct(x.cpi)}</td><td className="r num">{pct(x.spi)}</td><td className="r num">{x.eac == null ? '-' : money(x.eac)}</td><td className="r num">{money(x.invoiced)}</td><td>{x.gatesPassed}/{x.gatesTotal}</td></tr>)}</tbody></table>
            )}
          </Card>
        </>
      )}</Async>
    </>
  );
}

const extras = (doc, type) => {
  if (type.kind === 'PROJECT') return <><BudgetExtras doc={doc} /><LabourExtras doc={doc} /><ReconcileExtras doc={doc} /><EvmExtras doc={doc} /><GateExtras doc={doc} /><ProjectA1Extras doc={doc} /></>;
  if (type.kind === 'PSNETWORK') return networkExtras(doc);
  if (type.kind === 'PSTEMPLATE') return <TemplateExtras doc={doc} />;
  if (type.kind === 'BILLPLAN') return <PlanExtras doc={doc} />;
  return null;
};

export default function PsApp() {
  return (
    <RequireAuth permission="ps.module.access">
      <Routes>
        <Route element={<ModuleShell title="Project System (PS)" tag="Projects, WBS budgets, cost bookings" nav={NAV} />}>
          <Route index element={<Navigate to="project" replace />} />
          <Route path="portfolio" element={<Portfolio />} />
          <Route path="settlement-report" element={<PsSettlementReport />} />
          <Route path="overhead-preview" element={<PsOverheadPreview />} />
          <Route path="cross-recharge" element={<PsCrossRecharge />} />
          <Route path="cross-recharge-draft" element={<PsCrossRechargeDraft />} />
          <Route path="fx-result" element={<PsFxResult />} />
          <Route path="cost-centres" element={<CostCentreView />} />
          <Route path="network-import" element={<NetworkImport />} />
          <Route path="resources" element={<Resources />} />
          <Route path="wip" element={<WipReport />} />
          <Route path="utilisation" element={<Utilisation />} />
          <Route path="billing-preview" element={<BillingPreview />} />
          <Route path="billing-reconciliation" element={<BillingReconciliation />} />
          <Route path="results-analysis" element={<ResultsAnalysis />} />
          <Route path="revenue-roll-forward" element={<RevenueRollForward />} />
          <Route path="margin" element={<MarginReport />} />
          <Route path="forecast" element={<PsForecast />} />
          <Route path="dates" element={<PsDates />} />
          <Route path="progress-measurement" element={<PsProgress />} />
          <Route path="closing" element={<PsClosing />} />
          <Route path="due-list" element={<PsDue />} />
          <Route path="status-report" element={<PsStatus />} />
          <Route path="backlog" element={<PsBacklog />} />
          <Route path="assignments" element={<PsAssignments />} />
          <Route path="over-allocated" element={<PsOverAllocated />} />
          <Route path="contract-link" element={<PsContractLink />} />
          <Route path="wbs-documents" element={<PsWbsDocuments />} />
          <Route path="network-cost" element={<PsNetworkCost />} />
          <Route path="interest" element={<PsInterest />} />
          <Route path="order-backlog" element={<PsOrderBacklog />} />
          <Route path="rebillable" element={<PsRebillable />} />
          <Route path="material-reqs" element={<PsMaterialReqs />} />
          <Route path="resource-finder" element={<PsResourceFinder />} />
          <Route path="budget-year" element={<PsBudgetYear />} />
          <Route path="export-msp" element={<PsMspExport />} />
          <Route path="programme" element={<PsProgramme />} />
          <Route path="version-compare" element={<PsVersionCompare />} />
          <Route path=":kind" element={<DocList module="ps" route={R} />} />
          <Route path=":kind/new" element={<DocForm module="ps" route={R} defaults={() => ({ companyCode: '1000', currency: 'INR', postingDate: today(), startDate: today() })} />} />
          <Route path=":kind/:number" element={<DocDetail module="ps" route={R} extras={extras} />} />
          <Route path=":kind/:number/edit" element={<DocForm module="ps" route={R} />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
