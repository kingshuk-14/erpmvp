import { useState } from 'react';
import { Navigate, Route, Routes } from 'react-router-dom';
import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { RequireAuth } from '../../platform/Auth.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { co } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import { AbcCostObjects, AbcExtras, ActualCosts, CostRunExtras, Forecast, HierarchyExtras, OrderExtras, PlanExtras, PlanTools, Profitability, VarianceDashboard } from './CoAnalytics.jsx';

const NAV = [
  ['/co/actuals', 'Cost-centre actuals report', 'co.actuals.read'],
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
