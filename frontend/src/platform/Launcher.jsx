import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { platform } from './platformApi.js';
import { useQuery } from '../api.js';
import { Card, PageHeader } from '../components/ui.jsx';
import { MicroKpi, ModuleTile as Tile, TileGrid } from '../components/Tile.jsx';
import Icon from '../components/Icon.jsx';
import { StatusChip } from '../components/Kpi.jsx';
import { Badge } from '../components/ui.jsx';
import { EmptyState, ErrorState, SkeletonBlock } from '../components/States.jsx';
import { useAuth } from './Auth.jsx';
import { useRecent } from './prefs.js';
import TopBar from './TopBar.jsx';
import { DASHBOARDS, canSeeDashboard } from '../dashboards/registry.js';
import { dash } from '../dashboards/data.js';
import { LAUNCH_KPIS, groupModules } from './launchKpis.js';
import { moduleIcon } from '../shell/navIcons.js';

function ModuleKpi({ id }) {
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
  if (k === undefined) return <span className="skeleton" aria-hidden="true" style={{ inlineSize: 80, blockSize: 22 }} />;
  return <MicroKpi value={k.value} label={k.label} tone={k.tone} spark={k.spark} />;
}

function ModuleTile({ m, parked }) {
  const planned = /^PLANNED/i.test(m.description ?? '');
  return (
    <Tile to={m.route} icon={moduleIcon(m.id)} title={m.name} badge={parked && <Badge tone="orange">Not in pilot</Badge>}
      description={(m.description ?? '').replace(/^PLANNED, not built yet\.\s*/i, '')}
      footer={planned ? <StatusChip tone="neutral">Planned, not built yet</StatusChip> : <ModuleKpi id={m.id} />} />
  );
}

function ApprovalsCard() {
  const { can } = useAuth();
  const q = useQuery(() => (can('workflow.inbox.read') ? dash.inbox() : Promise.resolve(null)), []);
  if (!can('workflow.inbox.read')) return null;
  return (
    <Card title="Pending approvals" right={<Link to="/approvals">Open inbox <Icon name="arrow-right" size={14} /></Link>}>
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
              <TileGrid kind="module">
                {dashboards.map((d) => <Tile key={d.id} to={d.path} icon={d.icon} title={d.title} description={d.description} footer={false} ariaLabel={d.title} />)}
              </TileGrid>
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
                        <TileGrid kind="module">{g.items.map((m) => <ModuleTile key={m.id} m={m} parked={parkedIds.includes(m.id)} />)}</TileGrid>
                      </section>
                    ))}
                    {me.adminConsole && (
                      <section aria-label="Administration" className="lp-group">
                        <h2 className="lp-section-title">Administration</h2>
                        <TileGrid kind="module"><Tile to="/admin" icon="settings" neutral title="Admin Console" description="Organisation, users and roles, number ranges, master data" footer={false} /></TileGrid>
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
