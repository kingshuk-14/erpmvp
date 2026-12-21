import { Children, createContext, useContext, useLayoutEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import Icon from './Icon.jsx';
import { Skeleton } from './States.jsx';
import { Sparkline } from '../charts/Sparkline.jsx';

/**
 * THE TILE SET (docs/UI_GUIDE.md, 'Tile standard'). Every KPI tile, module tile, chart card and content card in the app is one of these;
 * pages never style their own. All styling is in styles/tiles.css and reads only tokens.
 *   <TileGrid kind="stat|module|chart|mini"> ... </TileGrid>   the grid (equal gaps, balanced columns, aligned slot rows)
 *   <StatTile/>  KPI: title, value (+unit, sparkline), subtitle (delta and hint). <ModuleTile/> launcher tile. <ChartCard/> (alias Card) card with a head and a body.
 *   <Tile/> the bare surface for the rare other case (login panel, status strip, mini tile).
 */

const GridCtx = createContext({ cols: null, kind: null });

/** Column count: a single row when everything fits; otherwise the largest of the two widest counts that leaves a full last row, or at least two tiles (never a lone orphan). */
export function balancedColumns(count, maxFit) {
  if (maxFit <= 1 || count <= 1) return 1;
  if (count <= maxFit) return count;
  const score = (c) => { const rem = count % c; return rem === 0 ? 0 : rem === 1 ? 3 : 1; };
  let best = maxFit;
  for (let c = maxFit - 1; c >= Math.max(2, maxFit - 1); c--) if (score(c) < score(best)) best = c;
  return best;
}
/** Chart grids use a 4-, 2- or 1-column base so span-1..4 widgets always add up to whole rows. */
export function chartColumns(maxFit) { return maxFit >= 4 ? 4 : maxFit >= 2 ? 2 : 1; }

export function TileGrid({ kind = 'stat', count, className = '', style, children, ...rest }) {
  const ref = useRef(null);
  const n = count ?? Children.toArray(children).filter(Boolean).length;
  const [cols, setCols] = useState(null);
  useLayoutEffect(() => {
    const el = ref.current; if (!el) return undefined;
    const measure = () => {
      el.style.removeProperty('--tile-cols');
      const fit = getComputedStyle(el).gridTemplateColumns.split(' ').filter(Boolean).length || 1;   // what auto-fill resolves to at the minimum width
      const c = kind === 'chart' ? chartColumns(fit) : kind === 'mini' ? fit : balancedColumns(n, fit);
      el.style.setProperty('--tile-cols', String(c)); setCols((o) => (o === c ? o : c));
    };
    measure();
    if (typeof ResizeObserver === 'undefined') return undefined;
    let w = el.clientWidth;
    const ro = new ResizeObserver(() => { if (el.clientWidth !== w) { w = el.clientWidth; measure(); } }); ro.observe(el);
    return () => ro.disconnect();
  }, [kind, n]);
  return (
    <GridCtx.Provider value={{ cols, kind }}>
      <div ref={ref} className={`tile-grid ${kind === 'module' ? 'tiles' : ''} ${className}`} data-kind={kind} style={style} {...rest}>{children}</div>
    </GridCtx.Provider>
  );
}

/** The bare surface. `as` = element or component (form, li, div ...), `to` makes it a link, `tone` adds the status stripe, `fill` a status background, `dense` the small padding. */
export function Tile({ as, to, tone, fill, dense, kind = 'plain', className = '', children, ...rest }) {
  const cls = `tile tile-${kind}${dense ? ' tile-dense' : ''}${to ? ' tile-link' : ''} ${className}`.trim();
  const props = { className: cls, 'data-tone': tone || undefined, 'data-fill': fill || undefined, ...rest };
  if (to) return <Link to={to} {...props}>{children}</Link>;
  const As = as ?? 'div';
  return <As {...props}>{children}</As>;
}

/** KPI tile. States: loading, error, notConfigured (amber), empty value ('–'). The subtitle row is always present so tiles with and without a delta are the same height. */
export function StatTile({ label, value, unit, hint, delta, direction, good = 'up', spark, to, tone, loading, error, notConfigured, className = '' }) {
  const state = loading ? <Skeleton h={22} w="60%" />
    : notConfigured ? <span className="tile-state warn"><Icon name="alert" size={16} /><span>{typeof notConfigured === 'string' ? notConfigured : 'Not configured'}</span></span>
    : error ? <span className="tile-state err"><Icon name="x-circle" size={16} /><span>{typeof error === 'string' ? error : 'Unavailable'}</span></span>
    : null;
  const shown = value ?? '–';
  return (
    <Tile to={to} tone={tone === 'pos' ? 'success' : tone === 'neg' ? 'error' : tone} kind="stat" className={className} aria-busy={loading || undefined}>
      <div className="tile-title" title={label}>{label}</div>
      <div className="tile-value-row">
        {state ?? (
          <>
            <span className="tile-value num" title={typeof shown === 'string' || typeof shown === 'number' ? `${shown}${unit ? ` ${unit}` : ''}` : undefined}>{shown}{unit && <span className="tile-unit"> {unit}</span>}</span>
            {spark && spark.length > 1 && <Sparkline data={spark} label={`${label} trend`} className="tile-spark" />}
          </>
        )}
      </div>
      <div className="tile-sub">
        {!state && delta && (
          <span className={`tile-delta ${direction === 'flat' || !direction ? 'flat' : direction === good ? 'fav' : 'unfav'}`}>
            <Icon name={direction === 'up' ? 'arrow-up' : direction === 'down' ? 'arrow-down' : 'minus'} size={12} />
            <span className="sr-only">{direction === 'up' ? 'Up' : direction === 'down' ? 'Down' : 'No change'}: </span>{delta}
          </span>
        )}
        {!state && hint && <span className="tile-hint" title={typeof hint === 'string' ? hint : undefined}>{hint}</span>}
      </div>
    </Tile>
  );
}

/** Launcher tile: icon slot, title (+ badge), description, footer (micro KPI or status chip). `footer` false = no footer slot at all. */
export function ModuleTile({ to, icon, title, description, badge, footer, neutral, ariaLabel }) {
  return (
    <Tile to={to} kind="module" aria-label={ariaLabel}>
      <div className="tile-head">
        <span className="tile-icon" data-neutral={neutral || undefined}><Icon name={icon} size={22} /></span>
        <h2 className="tile-title"><span title={title}>{title}</span></h2>
        {badge}
      </div>
      <p className="tile-desc" title={description || undefined}>{description}</p>
      {footer !== false && <div className="tile-foot" data-filled={footer ? '' : undefined}>{footer}</div>}
    </Tile>
  );
}

/** Footer content of a module tile: a headline number with its label and an optional sparkline. */
export function MicroKpi({ value, label, tone, spark }) {
  return (
    <>
      <div className="tile-micro"><div className="tile-micro-value num" style={tone ? { color: `var(--${tone})` } : undefined}>{value}</div><div className="tile-micro-label">{label}</div></div>
      {spark && <Sparkline data={spark} label={label} className="tile-spark" />}
    </>
  );
}

/** Card with a head (title, optional action) and a body: charts, tables and forms. In a chart grid `span` (1..4 of 4 columns) is honoured and clamped to the columns available. */
export function ChartCard({ title, right, span, children, className = '', as = 'section', ...rest }) {
  const { cols, kind } = useContext(GridCtx);
  const inGrid = kind === 'chart';
  const style = inGrid && span ? { gridColumn: `span ${Math.min(span, cols ?? span)}` } : undefined;
  return (
    <Tile as={as} kind="card" className={`card tile-chart ${className}`} style={style} data-span={inGrid && span ? span : undefined} {...rest}>
      {(title || right) && <header className="tile-head"><h2 className="tile-title" title={typeof title === 'string' ? title : undefined}>{title}</h2>{right && <span className="tile-action">{right}</span>}</header>}
      <div className="tile-body">{children}</div>
    </Tile>
  );
}
