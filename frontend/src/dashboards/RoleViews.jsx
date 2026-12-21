import { useState } from 'react';
import { Link, Navigate, useParams } from 'react-router-dom';
import { Button } from '../components/Button.jsx';
import { Card, PageHeader } from '../components/ui.jsx';
import { ErrorState, NotConfigured, SkeletonBlock } from '../components/States.jsx';
import { StatusChip } from '../components/Kpi.jsx';
import DataTable from '../components/DataTable.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { invalidate, useQuery } from '../api.js';
import { dash, resetDashboardCache } from './data.js';
import { DashboardPage } from './framework.jsx';
import { W } from './widgets.jsx';
import { ROLE_VIEWS, layoutSource, roleBySlug, widgetsFor, wbsTree, drillPath } from './roles.js';

const errs = (e) => e?.errors ?? [String(e?.message ?? e)];

/** One of the four fixed role views. The layout comes from the server (built-in default or the published one); users cannot edit it here. */
export function RoleDashboard() {
  const { slug } = useParams();
  const role = roleBySlug(slug);
  const { can } = useAuth();
  const q = useQuery(() => dash.layouts(), []);
  if (!role) return <Navigate to="/dashboards" replace />;
  if (q.error) return <ErrorState errors={errs(q.error)} title="Could not load the dashboard layout" />;
  if (q.loading) return <SkeletonBlock lines={4} h={22} />;
  const widgets = widgetsFor(q.data, role.code, W);
  const info = q.data.roles.find((r) => r.role === role.code);
  return (
    <>
      <DashboardPage key={role.code} title={`${role.title} dashboard`} subtitle={`${info?.description ?? ''} Layout: ${layoutSource(q.data, role.code) === 'PUBLISHED' ? `published by ${info.publishedBy}` : 'built-in default'}.`} widgets={widgets}
        actions={<Link className="btn btn-sm" to={drillPath()}>Drill down</Link>} />
      {can('co.dashboard.publish') && <PublishPanel layouts={q.data} role={role} />}
    </>
  );
}

/** Only for holders of co.dashboard.publish (the API checks it again). A layout is chosen from the three templates; there is no free editing. */
function PublishPanel({ layouts, role }) {
  const [tpl, setTpl] = useState(layouts.templates[0]?.id ?? '');
  const [msg, setMsg] = useState(null); const [busy, setBusy] = useState(false);
  const run = async (fn, ok) => { setBusy(true); setMsg(null); try { await fn(); resetDashboardCache(); invalidate(); setMsg({ ok }); } catch (e) { setMsg({ err: errs(e).join(' ') }); } finally { setBusy(false); } };
  return (
    <Card title="Publish layout">
      <p className="small muted">Publishing replaces the {role.title} layout for everyone with this role view. Choose one of the templates.</p>
      <div className="row">
        <label className="inline"><span className="muted">Template</span>
          <select aria-label="Template" value={tpl} onChange={(e) => setTpl(e.target.value)}>{layouts.templates.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}</select></label>
        <Button disabled={busy} onClick={() => run(() => dash.publishLayout(role.code, { template: tpl }), 'Layout published.')}>Publish layout</Button>
        <Button disabled={busy || layoutSource(layouts, role.code) !== 'PUBLISHED'} onClick={() => run(() => dash.withdrawLayout(role.code), 'Back to the built-in layout.')}>Withdraw published layout</Button>
      </div>
      {msg?.ok && <p role="status" className="small">{msg.ok}</p>}
      {msg?.err && <p role="alert" className="small">{msg.err}</p>}
    </Card>
  );
}

/** Drill-down: portfolio -> project -> WBS -> activity. The same for every role; each step needs its own permission and the API enforces it. */
export function DrillPortfolio() {
  const { can } = useAuth();
  const q = useQuery(() => dash.portfolio(), []);
  if (q.error) return <ErrorState errors={errs(q.error)} title="Could not load the portfolio" />;
  if (q.loading) return <SkeletonBlock lines={4} h={22} />;
  const rows = q.data?.projects ?? q.data?.rows ?? (Array.isArray(q.data) ? q.data : []);
  return (
    <>
      <PageHeader title="Portfolio drill-down" subtitle="Portfolio, project, WBS element, activity. Pick a project." />
      {!can('ps.portfolio.read') && <NotConfigured title="Portfolio not available">Your roles do not include the portfolio permission.</NotConfigured>}
      <DataTable label="Projects" rows={rows} rowKey={(r) => r.project ?? r.number} paginated={rows.length > 10} pageSize={10} chooser={false} empty="No projects." to={(r) => drillPath(r.project ?? r.number)}
        columns={[{ key: 'project', header: 'Project', mono: true, accessor: (r) => r.project ?? r.number }, { key: 'name', header: 'Name' }, { key: 'health', header: 'Health', render: (r) => <StatusChip tone={r.health === 'GREEN' ? 'success' : r.health === 'AMBER' ? 'warning' : r.health === 'RED' ? 'error' : 'neutral'}>{r.health ?? 'n/a'}</StatusChip> }]} />
    </>
  );
}

export function DrillProject() {
  const { project } = useParams();
  const { can } = useAuth();
  const b = useQuery(() => dash.budget(project), [project]);
  const r = useQuery(() => (can('ps.reconciliation.read') ? dash.reconProject(project) : Promise.resolve(null)), [project]);
  if (b.error) return <ErrorState errors={errs(b.error)} title="Could not load the project" />;
  if (b.loading) return <SkeletonBlock lines={4} h={22} />;
  const rows = wbsTree(b.data.rows);
  return (
    <>
      <PageHeader title={`Project ${project}`} subtitle="WBS elements with budget and actual cost. Pick an element to see its activities and bookings." actions={<Link className="btn btn-sm" to={drillPath()}>Portfolio</Link>} />
      <DataTable label="WBS elements" rows={rows} rowKey={(x) => x.wbs} paginated={false} chooser={false} to={(x) => drillPath(project, x.wbs)}
        columns={[{ key: 'wbs', header: 'WBS', mono: true, render: (x) => <span style={{ paddingLeft: `${x.depth * 16}px` }}>{x.wbs}</span> }, { key: 'name', header: 'Name' },
          { key: 'budget', header: 'Budget', align: 'right' }, { key: 'actual', header: 'Actual', align: 'right' }, { key: 'remaining', header: 'Remaining', align: 'right' }]} />
      {r.data && (
        <Card title="Project System against the ledger">
          <p className="small muted">{r.data.banner}</p>
          <p data-testid="recon-summary">Project System {r.data.psTotal}, ledger {r.data.ledgerTotal}, variance {r.data.variance}. {r.data.reconciled ? 'Agrees.' : 'Needs review.'}</p>
          <p className="small muted">Not posted in Finance: {(r.data.unpostedInFi ?? []).length}. Not booked in Controlling: {(r.data.unpostedInCo ?? []).length}. Differences to Controlling: {(r.data.controllingDifferences ?? []).length}.</p>
        </Card>)}
    </>
  );
}

export function DrillWbs() {
  const { project, wbs } = useParams();
  const q = useQuery(() => dash.wbsActivities(project, wbs), [project, wbs]);
  if (q.error) return <ErrorState errors={errs(q.error)} title="Could not load the activities" />;
  if (q.loading) return <SkeletonBlock lines={4} h={22} />;
  const d = q.data;
  return (
    <>
      <PageHeader title={`WBS ${wbs} ${d.name ?? ''}`} subtitle={`Project ${project}. Activities of the element and its children, and the cost bookings on them.`} actions={<Link className="btn btn-sm" to={drillPath(project)}>Project</Link>} />
      <Card title="Activities">
        <DataTable label="Activities" rows={d.activities} rowKey={(a) => `${a.network}-${a.id}`} paginated={false} chooser={false} empty="No network activity is assigned to this element."
          columns={[{ key: 'id', header: 'Activity', mono: true }, { key: 'name', header: 'Name' }, { key: 'wbs', header: 'WBS', mono: true }, { key: 'duration', header: 'Duration (days)', align: 'right' }, { key: 'network', header: 'Network', mono: true }]} />
      </Card>
      <Card title="Cost bookings">
        <DataTable label="Bookings" rows={d.bookings} rowKey={(b) => b.booking} paginated={false} chooser={false} empty="No cost booked."
          columns={[{ key: 'booking', header: 'Booking', mono: true }, { key: 'date', header: 'Date' }, { key: 'wbs', header: 'WBS', mono: true }, { key: 'costElement', header: 'Cost element' }, { key: 'amount', header: 'Amount', align: 'right' }]} />
        <p className="small muted">Booked in total {d.bookedTotal} {d.currency}.</p>
      </Card>
    </>
  );
}
export { ROLE_VIEWS };
