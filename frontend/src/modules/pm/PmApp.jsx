import { useState } from 'react';
import { Navigate, Route, Routes, useNavigate } from 'react-router-dom';
import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { RequireAuth, useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { pm, reference } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';

import { W4_NAV, W4_KIND_NAV, W4_ACTION_NAV } from '../w4/specs.js';
import { w4Routes } from '../w4/pages.jsx';
const W4_ROUTES = w4Routes('pm');

const NAV = [
  ['/pm/costs', 'Maintenance cost report', 'pm.costs.read'],
  ['/pm/due', 'Generate due maintenance', 'pm.flow.create'],
  ['/pm/schedule', 'Maintenance schedule', 'pm.schedule.read'],
  ['/pm/locations', 'Functional locations (tree)', 'pm.schedule.read'],
  ['/pm/fromtemplate', 'Equipment from template', 'pm.equipment.from_template'],
  ['/pm/funcloc', 'Functional locations', 'pm.funcloc.read'],
  ['/pm/maintstrategy', 'Maintenance strategies', 'pm.maintstrategy.read'],
  ['/pm/sensoragg', 'Sensor daily aggregates', 'pm.sensoragg.read'],
  ['/pm/calibration', 'Calibration schedule', 'pm.calibration.read'],
  ['/pm/compliance', 'Statutory inspections', 'pm.compliance.read'],
  ['/pm/statinspection', 'Inspection records', 'pm.statinspection.read'],
  ['/pm/reliability', 'Reliability (MTBF / MTTR)', 'pm.reliability.read'],
  ['/pm/predictive', 'Predictive maintenance', 'pm.predictive.read'],
  ['/pm/spares', 'Spare-parts requirement', 'pm.spares.read'],
  ['/pm/twin', 'Digital-twin scoping', 'pm.spares.read'],
  ['/pm/sensorprofile', 'Sensor profiles', 'pm.sensorprofile.read'],
  ['/pm/sensorreading', 'Sensor readings', 'pm.sensorreading.read'],
  ['/pm/equipment', 'Equipment', 'pm.equipment.read'],
  ['/pm/maintplan', 'Maintenance plans', 'pm.maintplan.read'],
  ['/pm/notification', 'Notifications', 'pm.notification.read'],
  ['/pm/maintorder', 'Maintenance orders', 'pm.maintorder.read'],
  ...W4_NAV.pm.map(([p, l, perm]) => [p, l, perm]),
  ...(W4_ACTION_NAV.pm ?? []).map(([p, l, perm]) => [p, l, perm]),
  ...W4_KIND_NAV.pm,
];
const R = '/pm';
const money = (v) => showValue({ type: 'MONEY' }, v);
const today = () => new Date().toISOString().slice(0, 10);

function Costs() {
  const [company, setCompany] = useState('1000');
  const q = useQuery(() => pm.costs(company), [company]);
  return (
    <>
      <PageHeader title="Maintenance cost report" subtitle="Settled and open maintenance cost per equipment: spare parts (posted to the ledger) and labour at the cost-centre rate (Controlling only)." />
      <Card><div className="form-grid" role="group" aria-label="Filter"><label>Company code<input value={company} onChange={(e) => setCompany(e.target.value)} /></label></div></Card>
      <Card>
        <Async q={q}>{(r) => r.rows.length === 0 ? <Empty>No maintenance cost yet.</Empty> : (
          <>
            <p role="status">Total maintenance cost <strong className="num">{money(r.total)}</strong>.</p>
            <table className="tbl compact" aria-label="Cost per equipment"><thead><tr><th>Equipment</th><th className="r">Spare parts</th><th className="r">Labour</th><th className="r">Total</th><th className="r">Orders</th><th className="r">Breakdowns</th></tr></thead>
              <tbody>{r.rows.map((x) => <tr key={x.equipment}><td className="mono">{x.equipment}</td><td className="r num">{money(x.parts)}</td><td className="r num">{money(x.labour)}</td><td className="r num">{money(x.total)}</td><td className="r">{x.orders}</td><td className="r">{x.breakdowns}</td></tr>)}</tbody></table>
          </>
        )}</Async>
      </Card>
    </>
  );
}

function Due() {
  const nav = useNavigate();
  const [run, st] = useAction();
  const [asOf, setAsOf] = useState(today());
  const [horizon, setHorizon] = useState('');
  const [made, setMade] = useState(null);
  return (
    <>
      <PageHeader title="Generate due maintenance" subtitle="Creates a maintenance order for every active plan that is due on the date, by calendar or by meter reading. Plans that already have an open order are skipped." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Generate due" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => pm.generateDue(asOf, horizon), 'Done.'); if (r) setMade(r); }}>
          <label>As of<input value={asOf} onChange={(e) => setAsOf(e.target.value)} placeholder="YYYY-MM-DD" /></label>
          <label>Horizon in days (blank = configured)<input value={horizon} onChange={(e) => setHorizon(e.target.value)} aria-label="Horizon days" inputMode="numeric" /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy}>Generate orders</button></div>
        </form>
        {made && (made.length === 0 ? <p role="status">No plan is due.</p> : <p role="status">Created {made.length} order(s): {made.map((n) => <a key={n} className="mono" href={`${R}/maintorder/${n}`} onClick={(e) => { e.preventDefault(); nav(`${R}/maintorder/${n}`); }}>{n} </a>)}</p>)}
      </Card>
    </>
  );
}

function Schedule() {
  const [asOf, setAsOf] = useState(today());
  const [horizon, setHorizon] = useState('60');
  const q = useQuery(() => pm.schedulePreview(asOf, horizon), [asOf, horizon]);
  return (
    <>
      <PageHeader title="Maintenance schedule" subtitle="The coming calls of every active plan inside the horizon. A meter plan is dated from the equipment's own usage rate (marked as a forecast); a plan with a strategy shows the package due at each call. Weekend dates move to Monday when configured." />
      <Card><div className="form-grid" role="group" aria-label="Schedule scope">
        <label>From<input value={asOf} onChange={(e) => setAsOf(e.target.value)} aria-label="Schedule from" /></label>
        <label>Horizon in days<input value={horizon} onChange={(e) => setHorizon(e.target.value)} aria-label="Schedule horizon" inputMode="numeric" /></label>
      </div></Card>
      <Card>
        <Async q={q}>{(r) => r.calls.length === 0 ? <Empty>No call falls due in this period.</Empty> : (
          <table className="tbl compact" aria-label="Coming calls"><thead><tr><th>Due</th><th>Plan</th><th>Equipment</th><th>Task</th><th>Call</th><th>Package</th><th>Basis</th></tr></thead>
            <tbody>{r.calls.map((c) => <tr key={`${c.plan}-${c.call}`}><td className="num">{c.due}</td><td className="mono">{c.plan}</td><td>{c.equipment} {c.equipmentName}</td><td>{c.task}</td><td className="r">{c.call}</td><td>{c.package || '-'}</td><td>{c.forecast ? 'Usage forecast' : 'Calendar / meter'}</td></tr>)}</tbody></table>
        )}</Async>
      </Card>
    </>
  );
}

function LocNode({ n, depth }) {
  return (
    <li>
      <span className="mono">{n.number}</span> {n.name} <span className="muted">({n.category}{n.status !== 'ACTIVE' ? `, ${n.status}` : ''})</span>
      {n.equipment.length > 0 && <ul aria-label={`Equipment at ${n.number}`}>{n.equipment.map((e) => <li key={e.number}><a className="mono" href={`${R}/equipment/${e.number}`}>{e.number}</a> {e.name}</li>)}</ul>}
      {n.children.length > 0 && <ul>{n.children.map((c) => <LocNode key={c.number} n={c} depth={depth + 1} />)}</ul>}
    </li>
  );
}

function Locations() {
  const [plant, setPlant] = useState('');
  const q = useQuery(() => pm.locationTree(plant), [plant]);
  return (
    <>
      <PageHeader title="Functional locations" subtitle="Where equipment is installed: sites, buildings, production lines, fleet groups. Equipment keeps its own equipment hierarchy besides." />
      <Card><div className="form-grid" role="group" aria-label="Plant filter"><label>Plant (blank = all)<input value={plant} onChange={(e) => setPlant(e.target.value)} aria-label="Location plant" /></label></div></Card>
      <Card>
        <Async q={q}>{(r) => (
          <>
            {r.locations.length === 0 ? <Empty>No functional locations yet.</Empty> : <ul aria-label="Location tree">{r.locations.map((n) => <LocNode key={n.number} n={n} depth={0} />)}</ul>}
            {r.equipmentWithoutLocation.length > 0 && <p role="status">{r.equipmentWithoutLocation.length} equipment without a location.</p>}
          </>
        )}</Async>
      </Card>
    </>
  );
}

function FromTemplate() {
  const nav = useNavigate();
  const [run, st] = useAction();
  const q = useQuery(() => reference.list('pm', 'EQUIP_TEMPLATE'), []);
  const [f, setF] = useState({ template: '', name: '', companyCode: '1000', plant: '1010', costCentre: '', commissioned: today() });
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const [made, setMade] = useState(null);
  return (
    <>
      <PageHeader title="Equipment from template" subtitle="Creates equipment with the attributes of a facility, fleet or plant template, and its first maintenance plan when the template names a task. Templates are reference data (Administration, Reference data)." />
      <Feedback state={st} />
      <Card>
        <Async q={q}>{(rows) => (
          <form className="form-grid" aria-label="Equipment from template" onSubmit={async (e) => { e.preventDefault(); const { template, ...header } = f; const r = await run(() => pm.fromTemplate(template, header), 'Equipment created.'); if (r) setMade(r); }}>
            <label>Template<select value={f.template} onChange={set('template')} aria-label="Template"><option value="">Choose</option>{(rows || []).map((t) => <option key={t.code || t.number} value={t.code || t.number}>{t.code || t.number} {t.fields?.name || t.data?.name || ''}</option>)}</select></label>
            <label>Name<input value={f.name} onChange={set('name')} aria-label="Equipment name" /></label>
            <label>Company code<input value={f.companyCode} onChange={set('companyCode')} /></label>
            <label>Plant<input value={f.plant} onChange={set('plant')} /></label>
            <label>Cost centre<input value={f.costCentre} onChange={set('costCentre')} aria-label="Equipment cost centre" /></label>
            <label>Commissioned on<input value={f.commissioned} onChange={set('commissioned')} /></label>
            <div className="self-end"><button className="btn primary" disabled={st.busy || !f.template}>Create equipment</button></div>
          </form>
        )}</Async>
        {made && <p role="status">Created equipment <a className="mono" href={`${R}/equipment/${made.equipment}`} onClick={(e) => { e.preventDefault(); nav(`${R}/equipment/${made.equipment}`); }}>{made.equipment}</a>{made.plan ? ` and plan ${made.plan}` : ''}.</p>}
      </Card>
    </>
  );
}

function NotificationExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  if (doc.status !== 'OPEN' || !can('pm.flow.create')) return null;
  return (
    <Card title="Maintenance order">
      <Feedback state={st} />
      <button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => pm.orderFromNotification(doc.number), 'Order created.'); if (r) nav(`${R}/maintorder/${r.number}`); }}>Create maintenance order</button>
    </Card>
  );
}


const num = (v) => (v == null ? '-' : v);

function Calibration() {
  const { can } = useAuth();
  const q = useQuery(() => pm.calibrationSchedule(), []);
  const [run, st] = useAction();
  const [made, setMade] = useState(null);
  return (
    <>
      <PageHeader title="Calibration schedule" subtitle="Instruments and gauges in the asset register: when each is due, and what the last calibration found. The same register drives the quality module's use of instruments." />
      <Feedback state={st} />
      {can('pm.flow.create') && <Card><button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => pm.generateCalibration(today()), 'Done.'); if (r) setMade(r); }}>Generate calibration orders</button>
        {made && <p role="status">{made.length === 0 ? 'Nothing needs a calibration order.' : `Created ${made.length} calibration order(s): ${made.join(', ')}`}</p>}</Card>}
      <Card>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No equipment is flagged for calibration.</Empty> : (
          <table className="tbl compact" aria-label="Calibration schedule"><thead><tr><th>Equipment</th><th>Name</th><th>State</th><th>Last calibrated</th><th>Next due</th><th>Last result</th></tr></thead>
            <tbody>{rows.map((i) => <tr key={i.equipment}><td className="mono">{i.equipment}</td><td>{i.name}</td><td>{i.state}</td><td>{num(i.lastCalibratedOn)}</td><td>{num(i.nextDue)}</td><td>{num(i.lastResult)}</td></tr>)}</tbody></table>
        )}</Async>
      </Card>
    </>
  );
}

function Compliance() {
  const [jurisdiction, setJurisdiction] = useState('');
  const [state, setState] = useState('');
  const q = useQuery(() => pm.compliance({ jurisdiction, state }), [jurisdiction, state]);
  return (
    <>
      <PageHeader title="Statutory and safety inspections" subtitle="Which inspections each piece of equipment needs in its jurisdiction, and where each stands. The requirements are configuration (Reference data, Inspection requirements); none are built in." />
      <Card><div className="form-grid" role="group" aria-label="Filter">
        <label>Jurisdiction<input value={jurisdiction} onChange={(e) => setJurisdiction(e.target.value)} /></label>
        <label>State<select value={state} onChange={(e) => setState(e.target.value)}><option value="">All</option>{['NEVER_INSPECTED', 'COMPLIANT', 'DUE_SOON', 'OVERDUE', 'FAILED'].map((x) => <option key={x}>{x}</option>)}</select></label>
      </div></Card>
      <Card>
        <Async q={q}>{(r) => r.rows.length === 0 ? <Empty>No equipment is subject to a configured requirement.</Empty> : (
          <>
            <p role="status">{r.mandatoryNonCompliant} mandatory requirement(s) not met as of {r.asOf}.</p>
            <table className="tbl compact" aria-label="Compliance"><thead><tr><th>Equipment</th><th>Jurisdiction</th><th>Requirement</th><th>Mandatory</th><th>Last</th><th>Outcome</th><th>Next due</th><th>State</th></tr></thead>
              <tbody>{r.rows.map((x) => <tr key={`${x.equipment}-${x.requirement}`}><td className="mono">{x.equipment}</td><td>{num(x.jurisdiction)}</td><td>{x.requirementName}</td><td>{x.mandatory ? 'Yes' : 'No'}</td><td>{num(x.lastInspection)}</td><td>{num(x.outcome)}</td><td>{num(x.nextDue)}</td><td>{x.state}</td></tr>)}</tbody></table>
          </>
        )}</Async>
      </Card>
    </>
  );
}

function Reliability() {
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [category, setCategory] = useState('');
  const q = useQuery(() => pm.reliability({ from, to, category }), [from, to, category]);
  return (
    <>
      <PageHeader title="Reliability" subtitle="Mean time between failures, mean time to repair and availability, from breakdown notifications and their repair orders." />
      <Card><div className="form-grid" role="group" aria-label="Filter">
        <label>From<input value={from} onChange={(e) => setFrom(e.target.value)} placeholder="YYYY-MM-DD" /></label>
        <label>To<input value={to} onChange={(e) => setTo(e.target.value)} placeholder="YYYY-MM-DD" /></label>
        <label>Category<input value={category} onChange={(e) => setCategory(e.target.value)} /></label>
      </div></Card>
      <Async q={q}>{(r) => (
        <>
          <Card title="Fleet">
            <p role="status">{r.fleet.failures} failure(s), MTBF {num(r.fleet.mtbfHours)} h, MTTR {num(r.fleet.mttrHours)} h, availability {num(r.fleet.availabilityPercent)} % ({r.from} to {r.to}, repair time by {r.basis.toLowerCase()} basis).</p>
          </Card>
          <Card title="Per equipment">
            {r.rows.length === 0 ? <Empty>No equipment in range.</Empty> : (
              <table className="tbl compact" aria-label="Reliability"><thead><tr><th>Equipment</th><th>Category</th><th className="r">Failures</th><th className="r">MTBF h</th><th className="r">MTTR h</th><th className="r">Availability %</th><th>Predictive candidate</th></tr></thead>
                <tbody>{r.rows.map((x) => <tr key={x.equipment}><td className="mono">{x.equipment}</td><td>{x.category}</td><td className="r">{x.failures}</td><td className="r num">{num(x.mtbfHours)}</td><td className="r num">{num(x.mttrHours)}</td><td className="r num">{num(x.availabilityPercent)}</td><td>{x.predictiveCandidate ? 'Yes' : ''}</td></tr>)}</tbody></table>
            )}
          </Card>
        </>
      )}</Async>
    </>
  );
}

function Predictive() {
  const { can } = useAuth();
  const [n, setN] = useState(0);
  const [run, st] = useAction();
  const [rolled, setRolled] = useState(null);
  const q = useQuery(() => pm.predictive(''), [n]);
  return (
    <>
      <PageHeader title="Predictive maintenance" subtitle="Latest sensor reading, trend, days to the alarm level and the failure model's score for every sensor profile. Alerts become maintenance notifications. Readings arrive through the ingestion endpoint (gateways and historians call it); profiles are configuration." />
      <Feedback state={st} />
      {can('pm.sensor.rollup') && <Card title="Retention"><p className="muted small">Readings older than the configured number of days (pm.sensor.rollup_after_days) are summarised into one aggregate per equipment, measure and day (count, lowest, highest, average). Raw readings are kept.</p>
        <button className="btn" disabled={st.busy} onClick={async () => { const r = await run(() => pm.sensorRollup(), 'Roll-up done.'); if (r) { setRolled(r); setN((x) => x + 1); } }}>Roll up old readings</button>
        {rolled && <p role="status">Wrote {rolled.aggregatesWritten} daily aggregate(s) covering {rolled.readingsCovered} reading(s) before {rolled.cutoff}.</p>}</Card>}
      <Async q={q}>{(r) => (
        <Card>
          <p role="status">{r.rows.length} sensor profile(s); model provider {r.provider}. {Object.entries(r.counts).map(([k, v]) => `${k} ${v}`).join(', ')}</p>
          {r.rows.length === 0 ? <Empty>No sensor profiles yet.</Empty> : (
            <table className="tbl compact" aria-label="Predictive status"><thead><tr><th>Equipment</th><th>Measure</th><th className="r">Latest</th><th className="r">Warn</th><th className="r">Alarm</th><th>State</th><th className="r">Trend / day</th><th className="r">Days to alarm</th><th className="r">Model %</th><th className="r">Readings</th></tr></thead>
              <tbody>{r.rows.map((x) => <tr key={x.profile}><td className="mono">{x.equipment}</td><td>{x.measure}</td><td className="r num">{num(x.latest)}</td><td className="r num">{x.warn}</td><td className="r num">{x.alarm}</td><td>{x.state}</td><td className="r num">{num(x.slopePerDay)}</td><td className="r num">{num(x.daysToAlarm)}</td><td className="r num">{(x.probabilityBp / 100).toFixed(1)}</td><td className="r">{x.readings}</td></tr>)}</tbody></table>
          )}
        </Card>
      )}</Async>
    </>
  );
}

function Spares() {
  const [plant, setPlant] = useState('1010');
  const [company, setCompany] = useState('1000');
  const [n, setN] = useState(0);
  const [run, st] = useAction();
  const nav = useNavigate();
  const q = useQuery(() => pm.sparesForecast(plant), [plant, n]);
  return (
    <>
      <PageHeader title="Spare-parts requirement" subtitle="Spares still to be issued on open maintenance orders plus the spares of plans falling due within the horizon, against what Materials Management can promise. The shortfall becomes one draft purchase requisition." />
      <Card><div className="form-grid" role="group" aria-label="Spares scope">
        <label>Plant<input value={plant} onChange={(e) => setPlant(e.target.value)} aria-label="Spares plant" /></label>
        <label>Company code<input value={company} onChange={(e) => setCompany(e.target.value)} aria-label="Spares company code" /></label>
      </div></Card>
      <Async q={q}>{(r) => (
        <Card>
          <p role="status">Horizon {r.horizonDays} days (until {r.until}); {r.toRequest} material(s) to request.</p>
          {r.rows.length === 0 ? <Empty>No spare-parts requirement in this plant.</Empty> : (
            <table className="tbl compact" aria-label="Spares requirement"><thead><tr><th>Material</th><th className="r">Required</th><th className="r">Available</th><th className="r">Shortfall</th><th className="r">Already requested</th><th className="r">To request</th></tr></thead>
              <tbody>{r.rows.map((x) => <tr key={x.material}><td className="mono">{x.material}</td><td className="r num">{x.requiredMilli / 1000}</td><td className="r num">{x.availableMilli / 1000}</td><td className="r num">{x.shortfallMilli / 1000}</td><td className="r num">{x.alreadyRequestedMilli / 1000}</td><td className="r num">{x.toRequestMilli / 1000}</td></tr>)}</tbody></table>
          )}
          <button className="btn" disabled={st.busy || r.toRequest === 0} onClick={async () => { const d = await run(() => pm.sparesRequisition({ plant, companyCode: company }), 'Requisition created.'); if (d) { setN((x) => x + 1); } }}>Create purchase requisition</button>
          <Feedback state={st} />
        </Card>
      )}</Async>
    </>
  );
}

function TwinScope() {
  const q = useQuery(() => pm.twinScope(), []);
  return (
    <>
      <PageHeader title="Digital-twin scoping" subtitle="Which equipment has a digital-twin identifier, sensor profiles and fresh readings, and what to do next to make it ready for predictive monitoring. The twin provider is configuration; the built-in one uses the readings held here." />
      <Async q={q}>{(r) => (
        <Card>
          <p role="status">{r.equipment} equipment, {r.twinLinked} linked to a twin, {r.readyForPredictive} ready for predictive monitoring (provider {r.provider}).</p>
          {r.rows.length === 0 ? <Empty>No equipment.</Empty> : (
            <table className="tbl compact" aria-label="Twin scope"><thead><tr><th>Equipment</th><th>Twin</th><th className="r">Profiles</th><th className="r">Readings</th><th>Freshness</th><th className="r">Failures</th><th>Next step</th></tr></thead>
              <tbody>{r.rows.map((x) => <tr key={x.equipment}><td className="mono">{x.equipment}</td><td>{x.twinId ?? '-'}</td><td className="r">{x.sensorProfiles}</td><td className="r">{x.readings}</td><td>{x.freshness}</td><td className="r">{x.failures}{x.predictiveCandidate ? ' (candidate)' : ''}</td><td>{x.nextStep}</td></tr>)}</tbody></table>
          )}
        </Card>
      )}</Async>
    </>
  );
}

function EquipmentExtras({ doc }) {
  const q = useQuery(() => pm.calibrationSchedule(), []);
  if (doc.data.calibrationRequired !== true && doc.data.calibrationRequired !== 'YES') return null;
  return <Card title="Calibration"><Async q={q}>{(rows) => { const i = rows.find((x) => x.equipment === doc.number); return i ? <p role="status">Calibration state {i.state}; next due {num(i.nextDue)}; last result {num(i.lastResult)}.</p> : <p>Not in the calibration register.</p>; }}</Async></Card>;
}

const extras = (doc, type) => (type.kind === 'NOTIFICATION' ? <NotificationExtras doc={doc} /> : type.kind === 'EQUIPMENT' ? <EquipmentExtras doc={doc} /> : null);

export default function PmApp() {
  return (
    <RequireAuth permission="pm.module.access">
      <Routes>
        <Route element={<ModuleShell title="Plant Maintenance (PM)" tag="Equipment, plans, notifications, maintenance orders" module="pm" nav={NAV} />}>
          <Route index element={<Navigate to="costs" replace />} />
          <Route path="costs" element={<Costs />} />
          <Route path="due" element={<Due />} />
          <Route path="schedule" element={<Schedule />} />
          <Route path="locations" element={<Locations />} />
          <Route path="fromtemplate" element={<FromTemplate />} />
          <Route path="calibration" element={<Calibration />} />
          <Route path="compliance" element={<Compliance />} />
          <Route path="reliability" element={<Reliability />} />
          <Route path="predictive" element={<Predictive />} />
          <Route path="spares" element={<Spares />} />
          <Route path="twin" element={<TwinScope />} />
          {W4_ROUTES.map(([p, Page]) => <Route key={p} path={p} element={<Page />} />)}
          <Route path=":kind" element={<DocList module="pm" route={R} />} />
          <Route path=":kind/new" element={<DocForm module="pm" route={R} defaults={() => ({ companyCode: '1000', plant: '1010', storageLocation: '0001', plannedDate: today() })} />} />
          <Route path=":kind/:number" element={<DocDetail module="pm" route={R} extras={extras} />} />
          <Route path=":kind/:number/edit" element={<DocForm module="pm" route={R} />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
