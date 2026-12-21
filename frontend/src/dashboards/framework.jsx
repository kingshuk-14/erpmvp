import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { Card, PageHeader, TileGrid } from '../components/ui.jsx';
import { KpiTile } from '../components/Kpi.jsx';
import { ErrorState, NotConfigured, SkeletonBlock, EmptyState } from '../components/States.jsx';
import { FilterBar } from '../components/Nav.jsx';
import { Button } from '../components/Button.jsx';
import Icon from '../components/Icon.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { useQuery, invalidate } from '../api.js';
import { dash, resetDashboardCache } from './data.js';
import { settings } from '../docs/docApi.js';
import { applyLayout, arrange, move, pickLayout, toLayout, toggle } from './layoutLogic.js';
import { fiscalMonths, fiscalYearFor } from './transforms.js';
import { todayISO } from '../modules/finance/dates.js';
import { fyStart, fyEnd } from '../modules/finance/dates.js';

/**
 * DASHBOARD FRAMEWORK (reused by WP-14 role dashboards).
 *   <DashboardPage title subtitle widgets={[...]} />
 * A widget is a plain object:
 *   { id, kind: 'kpi' | 'card', title, span (1..4 of a 4-column grid, card only), perm (permission needed; the widget is hidden without it),
 *     load(ctx) -> Promise<data>, tile(data, ctx) -> KpiTile props           (kind 'kpi')
 *     render(data, ctx) -> node, isEmpty(data) -> bool, emptyText, notConfigured(data, ctx) -> string | null, to (drill-down link), toLabel }
 * Every widget loads on its own and shows its own loading, error (with Retry), empty and amber "not configured" state; one failing endpoint never blanks the page.
 * ctx = { company, currency, fyStartMonth, asOf, today, fy, from, to, months, can, framework }.
 */
const Ctx = createContext(null);
export const useDashCtx = () => useContext(Ctx);

const pref = (k, d) => { try { return localStorage.getItem(`alphavyne.ui.${k}`) ?? d; } catch { return d; } };
const savePref = (k, v) => { try { localStorage.setItem(`alphavyne.ui.${k}`, v); } catch { /* ignore */ } };

export function useDashboardContext() {
  const { can } = useAuth();
  const companies = useQuery(() => dash.companies(), []);
  const [pick, setPick] = useState(() => pref('company', ''));
  const list = companies.data ?? [];
  const company = list.find((c) => c.code === pick)?.code ?? list[0]?.code ?? '';
  const cur = list.find((c) => c.code === company);
  const today = todayISO();
  const fyStartMonth = cur?.fyStartMonth ?? 4;
  const fy = fiscalYearFor(today, fyStartMonth);
  const value = useMemo(() => ({
    company, currency: cur?.localCurrency ?? 'INR', fyStartMonth, today, asOf: today, fy, from: fyStart(fy, fyStartMonth), to: fyEnd(fy, fyStartMonth),
    months: fiscalMonths(fyStartMonth, today), can, framework: 'IND_AS',
  }), [company, cur, fyStartMonth, today, fy, can]);
  return { ctx: value, companies: list, status: companies.error ? 'error' : companies.data ? (list.length ? 'ready' : 'none') : 'loading', error: companies.error, setCompany: (c) => { setPick(c); savePref('company', c); } };
}

/** Loads one widget's data with loading/error state; `deps` re-run it (company change, retry, any write in the app). */
export function useWidgetData(load, ctx, enabled = true) {
  const [state, setState] = useState({ status: 'loading', data: null, error: null });
  const [tick, setTick] = useState(0);
  const fn = useRef(load); fn.current = load;
  useEffect(() => {
    if (!enabled || !ctx.company) return undefined;
    let live = true;
    setState((s) => ({ ...s, status: s.data ? 'refreshing' : 'loading', error: null }));
    Promise.resolve().then(() => fn.current(ctx))
      .then((data) => live && setState({ status: 'ready', data, error: null }))
      .catch((error) => live && setState({ status: 'error', data: null, error }));
    return () => { live = false; };
  }, [ctx.company, ctx.today, tick, enabled]);   // eslint-disable-line react-hooks/exhaustive-deps
  return { ...state, retry: () => { resetDashboardCache(); setTick((t) => t + 1); } };
}

const errList = (e) => e?.errors ?? [String(e?.message ?? e)];

function KpiWidget({ w, ctx }) {
  const s = useWidgetData(w.load, ctx);
  if (s.status === 'error') return <KpiTile label={w.title} error={errList(s.error)[0]} />;
  if (s.status === 'loading') return <KpiTile label={w.title} loading />;
  const nc = w.notConfigured?.(s.data, ctx);
  if (nc) return <KpiTile label={w.title} notConfigured={nc} to={w.to} />;
  return <KpiTile label={w.title} {...w.tile(s.data, ctx)} />;
}

function CardWidget({ w, ctx }) {
  const s = useWidgetData(w.load, ctx);
  const nc = s.status === 'ready' ? w.notConfigured?.(s.data, ctx) : null;
  const empty = s.status === 'ready' && !nc && w.isEmpty?.(s.data, ctx);
  return (
    <Card title={w.title} span={w.span ?? 2} right={w.to && <Link to={w.to}>{w.toLabel ?? 'Open'} <Icon name="arrow-right" size={14} /></Link>}>
      {s.status === 'loading' ? <SkeletonBlock lines={4} h={16} />
        : s.status === 'error' ? <ErrorState errors={errList(s.error)} title="Could not load" onRetry={s.retry} />
        : nc ? <NotConfigured title="Not configured" compact>{nc}</NotConfigured>
        : empty ? <EmptyState title={w.emptyTitle ?? 'No data yet'}>{w.emptyText ?? 'Nothing to show for this company and period.'}</EmptyState>
        : w.render(s.data, ctx)}
    </Card>
  );
}

/** PLATFORM-103: arrange the tiles of one dashboard (show or hide, order). Saved per person as a LAYOUT setting; a publisher may save it for everybody. */
function LayoutEditor({ dashboard, widgets, can, stored, onSaved }) {
  const [entries, setEntries] = useState(() => arrange(widgets, stored?.data));
  const [msg, setMsg] = useState('');
  const storedKey = `${stored?.id ?? ''}-${stored?.updatedAt ?? ''}`;
  useEffect(() => { setEntries(arrange(widgets, stored?.data)); }, [storedKey]); // eslint-disable-line react-hooks/exhaustive-deps
  const save = async (shared) => {
    setMsg('');
    try { await settings.save('LAYOUT', dashboard, toLayout(dashboard, entries), shared); setMsg(shared ? 'Saved for everybody.' : 'Saved for you.'); onSaved(); }
    catch (e) { setMsg(e.errors?.[0] ?? String(e)); }
  };
  const reset = async () => {
    setMsg('');
    try { if (stored?.mine) await settings.remove(stored.id); setEntries(arrange(widgets, null)); setMsg('Back to the standard arrangement.'); onSaved(); }
    catch (e) { setMsg(e.errors?.[0] ?? String(e)); }
  };
  return (
    <Card title="Arrange this dashboard">
      <ul className="plain" aria-label="Dashboard tiles">
        {entries.map((e, i) => (
          <li key={e.id} className="actions">
            <label className="inline"><input type="checkbox" checked={!e.hidden} aria-label={`Show ${e.title}`} onChange={() => setEntries(toggle(entries, e.id))} /> {e.title}</label>
            <Button size="sm" disabled={i === 0} aria-label={`Move ${e.title} up`} onClick={() => setEntries(move(entries, e.id, -1))}>Up</Button>
            <Button size="sm" disabled={i === entries.length - 1} aria-label={`Move ${e.title} down`} onClick={() => setEntries(move(entries, e.id, 1))}>Down</Button>
          </li>
        ))}
      </ul>
      <div className="actions">
        <Button onClick={() => save(false)}>Save for me</Button>
        {can('iam.setting.publish') && <Button onClick={() => save(true)}>Save for everybody</Button>}
        <Button onClick={reset}>Reset to standard</Button>
        {msg && <span role="status" className="small">{msg}</span>}
      </div>
    </Card>
  );
}

export function DashboardPage({ title, subtitle, widgets, actions }) {
  const { ctx, companies, status, error, setCompany } = useDashboardContext();
  const [editing, setEditing] = useState(false);
  const layouts = useQuery(() => settings.list('LAYOUT').catch(() => []), [editing]);
  const stored = pickLayout(layouts.data, title);
  const arranged = applyLayout(widgets, stored?.data);
  const visible = arranged.filter((w) => !w.perm || ctx.can(w.perm));
  const hidden = arranged.length - visible.length;
  const kpis = visible.filter((w) => w.kind === 'kpi'); const cards = visible.filter((w) => w.kind !== 'kpi');
  const refresh = useCallback(() => { resetDashboardCache(); invalidate(); }, []);
  return (
    <Ctx.Provider value={ctx}>
      <PageHeader title={title} subtitle={subtitle} actions={<>{actions}<Button size="sm" aria-expanded={editing} onClick={() => setEditing(!editing)}>{editing ? 'Close layout' : 'Arrange'}</Button><Button icon="refresh" size="sm" onClick={refresh}>Refresh</Button></>} />
      <FilterBar label="Dashboard filters">
        <label className="inline"><span className="muted">Company code</span>
          <select value={ctx.company} onChange={(e) => setCompany(e.target.value)} aria-label="Company code" disabled={companies.length < 2}>
            {companies.map((c) => <option key={c.code} value={c.code}>{c.code} ({c.localCurrency})</option>)}
          </select></label>
        <span className="small muted">Financial year {ctx.fy}-{String((ctx.fy + 1) % 100).padStart(2, '0')} · as of {ctx.asOf} · amounts in {ctx.currency}</span>
      </FilterBar>
      {editing && <LayoutEditor dashboard={title} widgets={widgets.filter((w) => !w.perm || ctx.can(w.perm))} can={ctx.can} stored={stored} onSaved={() => invalidate()} />}
      {status === 'loading' && <SkeletonBlock lines={4} h={22} />}
      {status === 'error' && <ErrorState errors={errList(error)} title="Cannot load companies" />}
      {status === 'none' && <NotConfigured title="Finance is not set up for any company code you may access">An administrator can switch it on under Admin Console, Finance setup. Dashboards need a company code.</NotConfigured>}
      {status === 'ready' && (
        <>
          {kpis.length > 0 && <TileGrid kind="stat" aria-label="Key figures" role="group">{kpis.map((w) => <KpiWidget key={`${w.id}-${ctx.company}`} w={w} ctx={ctx} />)}</TileGrid>}
          <TileGrid kind="chart">{cards.map((w) => <CardWidget key={`${w.id}-${ctx.company}`} w={w} ctx={ctx} />)}</TileGrid>
          {hidden > 0 && <p className="small muted dash-hidden"><Icon name="lock" size={14} /> {hidden} tile{hidden === 1 ? ' is' : 's are'} hidden because your roles do not include the permission it needs.</p>}
          {visible.length === 0 && <EmptyState icon="lock" title="No tiles available">None of your roles may see the figures on this dashboard.</EmptyState>}
        </>
      )}
    </Ctx.Provider>
  );
}
