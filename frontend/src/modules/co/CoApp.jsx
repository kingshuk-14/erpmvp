import { useState } from 'react';
import { Navigate, Route, Routes } from 'react-router-dom';
import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { RequireAuth } from '../../platform/Auth.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { co } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import { a1Page } from '../a1/A1Reports.jsx';
import { w3pActionPage } from '../w3/copsActions.jsx';
import { AbcCostObjects, AbcExtras, ActualCosts, CostRunExtras, Forecast, HierarchyExtras, OrderExtras, PlanExtras, PlanTools, Profitability, VarianceDashboard } from './CoAnalytics.jsx';

const CoActAnalysis = a1Page('co-activity-analysis'), CoActProposals = a1Page('co-activity-proposals'), CoCostReport = a1Page('co-cost-report'), CoBudgetHolder = a1Page('co-budget-holder');
const CoOrderReport = a1Page('co-order-report'), CoPaRecon = a1Page('co-pa-reconciliation'), CoActualsExport = a1Page('co-actuals-export');
const CoAvail = a1Page('co-availability'), CoAvailOrders = a1Page('co-availability-orders'), CoEstimatePrint = a1Page('co-estimate-print'), CoMultiYear = a1Page('co-multi-year'), CoPaTargets = a1Page('co-pa-targets');
const CoAreas = a1Page('co-areas'), CoPlanPeriods = a1Page('co-plan-periods'), CoGroupRollup = a1Page('co-group-rollup'), CoStandardCheck = a1Page('co-standard-check'), CoPlanAllocation = a1Page('co-plan-allocation');
const CoOverheadPreview = a1Page('co-overhead-preview'), CoEstimateComponents = a1Page('co-estimate-components'), CoPayrollPreview = a1Page('co-payroll-preview'), CoWipPreview = a1Page('co-wip-preview'), CoPriceChangePreview = a1Page('co-price-change-preview'), CoIcProposal = a1Page('co-ic-proposal'), CoPaReport = a1Page('co-pa-report');
const CoPaTransfer = w3pActionPage('co-pa-transfer'), CoHierarchyCopy = w3pActionPage('co-hierarchy-copy'), CoHierarchyMass = w3pActionPage('co-hierarchy-mass-change');
const Reconciliation = a1Page('reconciliation'), LineItems = a1Page('line-items'), PeriodReport = a1Page('period-report');
const NAV = [
  ['/co/actuals', 'Cost-centre actuals report', 'co.actuals.read'],
  ['/co/reconciliation', 'FI-CO reconciliation', 'co.reconciliation.read'],
  ['/co/line-items', 'Cost-centre line items', 'co.lineitems.read'],
  ['/co/period-report', 'Period report with plan', 'co.periodreport.read'],
  ['/co/variances', 'Production variances', 'co.variance.read'],
  ['/co/actual-costs', 'Actual cost per product', 'co.variance.read'],
  ['/co/abc-objects', 'Activity-based cost objects', 'co.actuals.read'],
  ['/co/profitability', 'Profitability analysis', 'co.profitability.read'],
  ['/co/dashboard', 'Variance dashboard', 'co.dashboard.read'],
  ['/co/forecast', 'Rolling forecast', 'co.forecast.read'],
  ['/co/plan-tools', 'Plan import and top-down', 'co.coplan.create'],
  ['/co/coplan', 'Budgets and forecasts', 'co.coplan.read'],
  ['/co/intorder', 'Internal orders', 'co.intorder.read'],
  ['/co/coactual', 'Actual postings', 'co.coactual.read'],
  ['/co/alloccycle', 'Allocation cycles', 'co.alloccycle.read'],
  ['/co/allocrun', 'Allocation runs', 'co.allocrun.read'],
  ['/co/abcrun', 'Activity-based costing runs', 'co.abcrun.read'],
  ['/co/cohier', 'Hierarchies', 'co.cohier.read'],
  ['/co/costrun', 'Costing runs', 'co.costrun.read'],
  ['/co/costestimate', 'Cost estimates', 'co.costestimate.read'],
  ['/co/ordersettlement', 'Order settlements', 'co.ordersettlement.read'],
  ['/co/activity-analysis', 'Activity price analysis', 'co.activityprice.analyse'],
  ['/co/activity-proposals', 'Proposed activity prices', 'co.activityprice.propose'],
  ['/co/order-report', 'Internal order report', 'co.orderreport.read'],
  ['/co/pa-reconciliation', 'Profitability against ledger', 'co.pareconciliation.read'],
  ['/co/actuals-export', 'Actuals export (CSV)', 'co.actuals.export'],
  ['/co/availability', 'Cost-centre availability', 'co.availability.read'],
  ['/co/availability-orders', 'Internal order availability', 'co.availability.read'],
  ['/co/multi-year', 'Plans of several years', 'co.multiyear.read'],
  ['/co/pa-targets', 'Profitability against targets', 'co.patarget.read'],
  ['/co/areas', 'Controlling areas', 'co.areas.read'],
  ['/co/plan-periods', 'Plan by quarter or week', 'co.planperiods.read'],
  ['/co/group-rollup', 'Plan and actual by group', 'co.grouprollup.read'],
  ['/co/standard-check', 'Outside the standard hierarchy', 'co.grouprollup.read'],
  ['/co/plan-allocation', 'Planned allocation', 'co.planallocation.run'],
  ['/co/estimate-print', 'Print a cost estimate', 'co.costestimate.print'],
  ['/co/actusage', 'Activity consumption', 'co.actusage.read'],
  ['/co/cost-report', 'Cost report by element group', 'co.groupreport.read'],
  ['/co/budget-holder', 'My cost centres', 'co.budgetholder.read'],
  ['/co/pa-report', 'Profitability by operating concern', 'co.copa.read'],
  ['/co/pa-transfer', 'Transfer facts to an operating concern', 'co.copa.transfer'],
  ['/co/copa_line', 'Profitability lines', 'co.copa_line.read'],
  ['/co/overhead-preview', 'Overhead to charge', 'co.overhead.read'],
  ['/co/co_overhead_run', 'Overhead runs', 'co.co_overhead_run.read'],
  ['/co/estimate-components', 'Cost components of an estimate', 'co.costcomponents.read'],
  ['/co/payroll-preview', 'Payroll cost to transfer', 'co.payrollcost.read'],
  ['/co/co_payroll_cost', 'Payroll cost transfers', 'co.co_payroll_cost.read'],
  ['/co/wip-preview', 'Work in progress of orders', 'co.wip.read'],
  ['/co/co_wip_run', 'WIP runs', 'co.co_wip_run.read'],
  ['/co/price-change-preview', 'Standard price change on stock', 'co.pricechange.read'],
  ['/co/co_price_change', 'Price change documents', 'co.co_price_change.read'],
  ['/co/ic-proposal', 'Intercompany recharge proposal', 'co.icrecharge.read'],
  ['/co/co_ic_recharge', 'Intercompany recharges', 'co.co_ic_recharge.read'],
  ['/co/hierarchy-copy', 'Copy a hierarchy', 'co.hierarchy.copy'],
  ['/co/hierarchy-mass-change', 'Change many hierarchy nodes', 'co.hierarchy.masschange'],
];
const R = '/co';
const money = (v) => showValue({ type: 'MONEY' }, v);
const today = () => new Date().toISOString().slice(0, 10);

function Filter({ f, setF, extra }) {
  return (
    <Card>
      <div className="form-grid" role="group" aria-label="Filter">
        <label>Company code<input value={f.company} onChange={(e) => setF({ ...f, company: e.target.value })} /></label>
        <label>From<input value={f.from} onChange={(e) => setF({ ...f, from: e.target.value })} placeholder="YYYY-MM-DD" /></label>
        <label>To<input value={f.to} onChange={(e) => setF({ ...f, to: e.target.value })} placeholder="YYYY-MM-DD" /></label>
        {extra}
      </div>
    </Card>
  );
}

function Actuals() {
  const [f, setF] = useState({ company: '1000', from: '', to: '', costCentre: '' });
  const q = useQuery(() => co.actuals(f.company, f.from, f.to, f.costCentre), [f.company, f.from, f.to, f.costCentre]);
  return (
    <>
      <PageHeader title="Cost-centre actuals" subtitle="Management-accounting actuals by cost centre, cost element and profit centre. Credits (allocations out, activity absorbed by production orders) are negative." />
      <Filter f={f} setF={setF} extra={<label>Cost centre<input value={f.costCentre} onChange={(e) => setF({ ...f, costCentre: e.target.value })} /></label>} />
      <Async q={q}>{(r) => (
        <>
          <Card title={`Total ${money(r.total)}`}>
            {r.byCostCentre.length === 0 ? <Empty>No actuals in this selection.</Empty> : (
              <table className="tbl compact" aria-label="By cost centre"><thead><tr><th>Cost centre</th><th className="r">Amount</th></tr></thead><tbody>{r.byCostCentre.map((x) => <tr key={x.costCentre}><td className="mono">{x.costCentre}</td><td className="r num">{money(x.amount)}</td></tr>)}</tbody></table>
            )}
          </Card>
          <Card title="By cost element"><table className="tbl compact" aria-label="By cost element"><thead><tr><th>Cost centre</th><th>Cost element</th><th className="r">Amount</th></tr></thead><tbody>{r.rows.map((x) => <tr key={x.costCentre + x.costElement}><td className="mono">{x.costCentre}</td><td>{x.costElement}</td><td className="r num">{money(x.amount)}</td></tr>)}</tbody></table></Card>
          <Card title="By profit centre"><table className="tbl compact" aria-label="By profit centre"><thead><tr><th>Profit centre</th><th className="r">Amount</th></tr></thead><tbody>{r.byProfitCentre.map((x) => <tr key={x.profitCentre}><td className="mono">{x.profitCentre}</td><td className="r num">{money(x.amount)}</td></tr>)}</tbody></table></Card>
        </>
      )}</Async>
    </>
  );
}

function Variances() {
  const [f, setF] = useState({ company: '1000', from: '', to: '', material: '' });
  const q = useQuery(() => co.variances(f.company, f.from, f.to, f.material), [f.company, f.from, f.to, f.material]);
  return (
    <>
      <PageHeader title="Production variances" subtitle="Settled production orders: actual against standard cost, split into material and activity. Positive = more expensive than the standard." />
      <Filter f={f} setF={setF} extra={<label>Product<input value={f.material} onChange={(e) => setF({ ...f, material: e.target.value })} /></label>} />
      <Card>
        <Async q={q}>{(r) => r.rows.length === 0 ? <Empty>No settled production orders in this selection.</Empty> : (
          <>
            <p role="status">Material variance <strong className="num">{money(r.materialVariance)}</strong>, activity variance <strong className="num">{money(r.activityVariance)}</strong>, total <strong className="num">{money(r.totalVariance)}</strong>.</p>
            {r.categories && Object.keys(r.categories).length > 0 && (
              <table className="tbl compact" aria-label="Variance categories" data-testid="variance-categories"><thead><tr><th>Category</th><th className="r">Amount</th></tr></thead>
                <tbody>{[['materialPrice', 'Material price'], ['materialQuantity', 'Material quantity (consumption)'], ['materialUnattributed', 'Material issued without a component'], ['materialResidual', 'Material rounding / residual'], ['activityRate', 'Activity rate (price)'], ['activityEfficiency', 'Activity efficiency (time)'], ['activityLotSize', 'Activity lot size (set-up)'], ['activityResidual', 'Activity residual (e.g. sub-assembly activity in the standard)']]
                  .map(([k, l]) => <tr key={k}><td>{l}</td><td className="r num" data-cat={k}>{money(r.categories[k] ?? 0)}</td></tr>)}</tbody></table>
            )}
            <table className="tbl compact" aria-label="Variances"><thead><tr><th>Order</th><th>Product</th><th>Date</th><th className="r">Material std</th><th className="r">Material actual</th><th className="r">Material var.</th><th className="r">Activity std</th><th className="r">Activity actual</th><th className="r">Activity var.</th></tr></thead>
              <tbody>{r.rows.map((x) => <tr key={x.settlement}><td className="mono">{x.order}</td><td className="mono">{x.material}</td><td className="mono">{x.date}</td><td className="r num">{money(x.standardMaterial)}</td><td className="r num">{money(x.actualMaterial)}</td><td className="r num">{money(x.materialVariance)}</td><td className="r num">{money(x.standardActivity)}</td><td className="r num">{money(x.actualActivity)}</td><td className="r num">{money(x.activityVariance)}</td></tr>)}</tbody></table>
          </>
        )}</Async>
      </Card>
    </>
  );
}

function EstimateExtras({ doc }) {
  const lines = doc.data.lines ?? [];
  if (lines.length === 0) return null;
  return (
    <Card title="Cost breakdown per unit">
      <p role="status">Material <strong className="num">{money(doc.data.materialUnit ?? 0)}</strong>, activity <strong className="num">{money(doc.data.activityUnit ?? 0)}</strong>, total <strong className="num">{money(doc.amount ?? 0)}</strong>. Overhead is carried in the activity price of the cost centre; there is no separate overhead surcharge.</p>
      <table className="tbl compact" aria-label="Cost breakdown"><thead><tr><th>Kind</th><th>Item</th><th className="r">Material</th><th className="r">Activity</th></tr></thead>
        <tbody>{lines.map((l, i) => <tr key={i}><td>{l.kind}</td><td>{l.item}</td><td className="r num">{money(l.materialCost)}</td><td className="r num">{money(l.activityCost)}</td></tr>)}</tbody></table>
    </Card>
  );
}

const extras = (doc, type) => (type.kind === 'COSTESTIMATE' ? <EstimateExtras doc={doc} /> : type.kind === 'INTORDER' ? <OrderExtras doc={doc} /> : type.kind === 'COHIER' ? <HierarchyExtras doc={doc} /> : type.kind === 'ABCRUN' ? <AbcExtras doc={doc} /> : type.kind === 'COSTRUN' ? <CostRunExtras doc={doc} /> : type.kind === 'COPLAN' ? <PlanExtras doc={doc} /> : null);

export default function CoApp() {
  return (
    <RequireAuth permission="co.module.access">
      <Routes>
        <Route element={<ModuleShell title="Controlling (CO)" tag="Actuals, allocations, standard cost, variances" nav={NAV} />}>
          <Route index element={<Navigate to="actuals" replace />} />
          <Route path="actuals" element={<Actuals />} />
          <Route path="reconciliation" element={<Reconciliation />} />
          <Route path="line-items" element={<LineItems />} />
          <Route path="period-report" element={<PeriodReport />} />
          <Route path="activity-analysis" element={<CoActAnalysis />} />
          <Route path="activity-proposals" element={<CoActProposals />} />
          <Route path="cost-report" element={<CoCostReport />} />
          <Route path="budget-holder" element={<CoBudgetHolder />} />
          <Route path="order-report" element={<CoOrderReport />} />
          <Route path="pa-reconciliation" element={<CoPaRecon />} />
          <Route path="availability" element={<CoAvail />} />
          <Route path="availability-orders" element={<CoAvailOrders />} />
          <Route path="multi-year" element={<CoMultiYear />} />
          <Route path="pa-targets" element={<CoPaTargets />} />
          <Route path="areas" element={<CoAreas />} />
          <Route path="plan-periods" element={<CoPlanPeriods />} />
          <Route path="group-rollup" element={<CoGroupRollup />} />
          <Route path="standard-check" element={<CoStandardCheck />} />
          <Route path="plan-allocation" element={<CoPlanAllocation />} />
          <Route path="estimate-print" element={<CoEstimatePrint />} />
          <Route path="actuals-export" element={<CoActualsExport />} />
          <Route path="pa-report" element={<CoPaReport />} />
          <Route path="pa-transfer" element={<CoPaTransfer />} />
          <Route path="overhead-preview" element={<CoOverheadPreview />} />
          <Route path="estimate-components" element={<CoEstimateComponents />} />
          <Route path="payroll-preview" element={<CoPayrollPreview />} />
          <Route path="wip-preview" element={<CoWipPreview />} />
          <Route path="price-change-preview" element={<CoPriceChangePreview />} />
          <Route path="ic-proposal" element={<CoIcProposal />} />
          <Route path="hierarchy-copy" element={<CoHierarchyCopy />} />
          <Route path="hierarchy-mass-change" element={<CoHierarchyMass />} />
          <Route path="variances" element={<Variances />} />
          <Route path="actual-costs" element={<ActualCosts />} />
          <Route path="abc-objects" element={<AbcCostObjects />} />
          <Route path="profitability" element={<Profitability />} />
          <Route path="dashboard" element={<VarianceDashboard />} />
          <Route path="forecast" element={<Forecast />} />
          <Route path="plan-tools" element={<PlanTools />} />
          <Route path=":kind" element={<DocList module="co" route={R} />} />
          <Route path=":kind/new" element={<DocForm module="co" route={R} defaults={() => ({ companyCode: '1000', currency: 'INR', postingDate: today(), costingDate: today(), plant: '1010', validFrom: today(), year: String(new Date().getFullYear() + 1) })} />} />
          <Route path=":kind/:number" element={<DocDetail module="co" route={R} extras={extras} />} />
          <Route path=":kind/:number/edit" element={<DocForm module="co" route={R} />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
