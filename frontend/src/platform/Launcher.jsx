import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { platform } from './platformApi.js';
import { useQuery } from '../api.js';
import { Card, PageHeader } from '../components/ui.jsx';
import Icon from '../components/Icon.jsx';
import { StatusChip } from '../components/Kpi.jsx';
import { Badge } from '../components/ui.jsx';
import { Sparkline } from '../charts/Sparkline.jsx';
import { EmptyState, ErrorState, SkeletonBlock } from '../components/States.jsx';
import { useAuth } from './Auth.jsx';
import { useRecent } from './prefs.js';
import TopBar from './TopBar.jsx';
import { DASHBOARDS, canSeeDashboard } from '../dashboards/registry.js';
import { dash } from '../dashboards/data.js';
import { LAUNCH_KPIS, groupModules } from './launchKpis.js';
import { moduleIcon } from '../shell/navIcons.js';

function TileKpi({ id }) {
  const { can } = useAuth();
  const def = LAUNCH_KPIS[id];
  const [k, setK] = useState(undefined);   // undefined loading, null none
  useEffect(() => {
    let live = true;
    if (!def || !can(def.perm)) { setK(null); return undefined; }
    def.load().then((v) => live && setK(v)).catch(() => live && setK(null));
    return () => { live = false; };
  }, [id]);   // eslint-disable-line react-hooks/exhaustive-deps
  if (!def || k === null) return null;
  if (k === undefined) return <div className="tile-kpi" aria-hidden="true"><span className="skeleton" style={{ width: 80, height: 22 }} /></div>;
  return (
    <div className="tile-kpi">
      <div><div className="tile-kpi-value num" style={k.tone ? { color: `var(--${k.tone})` } : undefined}>{k.value}</div><div className="tile-kpi-label">{k.label}</div></div>
      {k.spark && <Sparkline data={k.spark} label={k.label} className="kpi-spark" />}
    </div>
  );
}

function ModuleTile({ m, parked }) {
  const planned = /^PLANNED/i.test(m.description ?? '');
  return (
    <Link to={m.route} className="tile">
      <div className="tile-head"><span className="tile-icon"><Icon name={moduleIcon(m.id)} size={22} /></span><h2>{m.name}</h2>{parked && <Badge tone="orange">Not in pilot</Badge>}</div>
      <p>{(m.description ?? '').replace(/^PLANNED, not built yet\.\s*/i, '')}</p>
      {planned ? <div className="tile-kpi"><StatusChip tone="neutral">Planned, not built yet</StatusChip></div> : <TileKpi id={m.id} />}
    </Link>
  );
}

function ApprovalsCard() {
  const { can } = useAuth();
  const q = useQuery(() => (can('workflow.inbox.read') ? dash.inbox() : Promise.resolve(null)), []);
  if (!can('workflow.inbox.read')) return null;
  return (
    <Card title="Pending approvals" right={<Link to="/approvals" className="widget-link">Open inbox <Icon name="arrow-right" size={14} /></Link>}>
      {q.error ? <ErrorState errors={q.error.errors ?? [String(q.error)]} title="Could not load approvals" />
        : !q.data ? <SkeletonBlock lines={3} />
        : q.data.length === 0 ? <EmptyState icon="check-circle" title="All clear">Nothing is waiting for your approval.</EmptyState>
        : <ul className="recent-list">{q.data.slice(0, 5).map((r) => <li key={r.number}><Link to="/approvals"><Icon name="check-circle" size={16} /><span>{r.data?.title ?? r.number}</span><StatusChip tone="warning">Level {r.data?.currentLevel}</StatusChip></Link></li>)}</ul>}
    </Card>
  );
}

function RecentCard() {
  const recent = useRecent();
  return (
    <Card title="Recent items">
      {recent.length === 0 ? <EmptyState icon="clock" title="Nothing yet">Screens you open show up here.</EmptyState>
        : <ul className="recent-list">{recent.slice(0, 6).map((r) => <li key={r.path}><Link to={r.path}><Icon name="clock" size={16} /><span>{r.title}</span></Link>{r.sub && <span className="muted small recent-sub">{r.sub}</span>}</li>)}</ul>}
    </Card>
  );
}

/** Launchpad (home): role-aware dashboards and module tiles with KPI micro-tiles, pending approvals and recent items. Only what the user may open is listed (the server filters modules). */
export default function Launcher() {
  const { me, can } = useAuth();
  const q = useQuery(platform.modules, []);
  const cfg = useQuery(platform.parkedModules, []).data;
  const parkedIds = cfg?.modules ?? [];
  const dashboards = DASHBOARDS.filter((d) => canSeeDashboard(d, can));
  return (
    <div className="solo">
      <TopBar title="Launchpad" />
      <main className="content" id="main" tabIndex={-1}>
        <div className="launchpad">
          <PageHeader title={`Welcome, ${me.displayName}`} subtitle="Modules you are permitted to open" />
          {dashboards.length > 0 && (
            <section aria-label="Dashboards">
              <h2 className="lp-section-title"><Icon name="bars" size={18} />Dashboards</h2>
              <div className="lp-grid">
                {dashboards.map((d) => (
                  <Link key={d.id} to={d.path} className="tile" aria-label={d.title}>
                    <div className="tile-head"><span className="tile-icon"><Icon name={d.icon} size={22} /></span><h2>{d.title}</h2></div>
                    <p>{d.description}</p>
                  </Link>
                ))}
              </div>
            </section>
          )}
          <div className="lp-two">
            <div className="lp-modules">
              {q.error ? <ErrorState errors={q.error.errors ?? [String(q.error)]} title="Could not load modules" />
                : !q.data ? <SkeletonBlock lines={4} h={24} />
                : (
                  <>
                    {groupModules(q.data).map((g) => (
                      <section key={g.name} aria-label={g.name} className="lp-group">
                        <h2 className="lp-section-title">{g.name}</h2>
                        <div className="tiles">{g.items.map((m) => <ModuleTile key={m.id} m={m} parked={parkedIds.includes(m.id)} />)}</div>
                      </section>
                    ))}
                    {me.adminConsole && (
                      <section aria-label="Administration" className="lp-group">
                        <h2 className="lp-section-title">Administration</h2>
                        <div className="tiles"><Link to="/admin" className="tile admin"><div className="tile-head"><span className="tile-icon"><Icon name="settings" size={22} /></span><h2>Admin Console</h2></div><p>Organisation, users and roles, number ranges, master data</p></Link></div>
                      </section>
                    )}
                    {q.data.length === 0 && !me.adminConsole && <Card><p>No modules are assigned to your roles yet. Ask an administrator.</p></Card>}
                  </>
                )}
            </div>
            <div className="lp-side"><ApprovalsCard /><RecentCard /></div>
          </div>
        </div>
      </main>
    </div>
  );
}
