import { createContext, useCallback, useContext, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { valueLabel } from './chartMath.js';

export const SERIES_COLORS = ['var(--series-1)', 'var(--series-2)', 'var(--series-3)', 'var(--series-4)', 'var(--series-5)', 'var(--series-6)', 'var(--series-7)', 'var(--series-8)'];
export const seriesColor = (i) => SERIES_COLORS[i % SERIES_COLORS.length];
/** Marker shapes (second encoding next to colour): used in legends and line-chart points so a series is identifiable without colour. */
export const MARKERS = ['circle', 'square', 'diamond', 'triangle'];

/** Width of an element, kept up to date with ResizeObserver (falls back to `initial` where it is unavailable, e.g. in tests). */
export function useWidth(ref, initial = 640) {
  const [w, setW] = useState(initial);
  useLayoutEffect(() => {
    const el = ref.current; if (!el) return undefined;
    const read = () => setW(Math.max(160, Math.floor(el.getBoundingClientRect().width) || initial));
    read();
    if (typeof ResizeObserver === 'undefined') return undefined;
    const ro = new ResizeObserver(read); ro.observe(el);
    return () => ro.disconnect();
  }, [ref, initial]);
  return w;
}

const TipCtx = createContext({ show: () => {}, hide: () => {} });
export const useTip = () => useContext(TipCtx);

export function Marker({ shape = 'circle', x, y, size = 8, fill, stroke = 'var(--chart-surface)' }) {
  const r = size / 2;
  const common = { fill, stroke, strokeWidth: 2 };
  if (shape === 'square') return <rect x={x - r} y={y - r} width={size} height={size} rx={1} {...common} />;
  if (shape === 'diamond') return <path d={`M${x},${y - r - 1}L${x + r + 1},${y}L${x},${y + r + 1}L${x - r - 1},${y}Z`} {...common} />;
  if (shape === 'triangle') return <path d={`M${x},${y - r - 1}L${x + r + 1},${y + r}L${x - r - 1},${y + r}Z`} {...common} />;
  return <circle cx={x} cy={y} r={r} {...common} />;
}

/** Legend swatch: a small shape in the series colour (shape differs per series). Text stays in the text colour. */
const Swatch = ({ color, shape = 'square', dashed }) => (
  <svg width="14" height="14" viewBox="0 0 14 14" aria-hidden="true" focusable="false">
    {dashed ? <line x1="0" x2="14" y1="7" y2="7" stroke={color} strokeWidth="2" strokeDasharray="3 2" /> : <Marker shape={shape} x={7} y={7} size={9} fill={color} stroke="none" />}
  </svg>
);

/**
 * Frame shared by every chart: legend (always for 2+ series), a measured plot area, the tooltip layer and the table view toggle.
 * `table` = { columns: string[], rows: (string|number)[][] } is the text alternative; the "Table" button swaps the plot for it.
 * children: (width) => <svg>...</svg>. `empty` renders a message instead of the plot.
 */
export default function ChartFrame({ title, summary, legend, table, height = 260, empty, children, className = '', minWidth }) {
  const plotRef = useRef(null);
  const w = useWidth(plotRef);
  const [tip, setTip] = useState(null);
  const [asTable, setAsTable] = useState(false);
  const show = useCallback((x, y, content) => setTip({ x, y, ...content }), []);
  const hide = useCallback(() => setTip(null), []);
  useEffect(() => { if (empty) setTip(null); }, [empty]);
  const flip = tip && tip.x > w * 0.62;
  return (
    <figure className={`chart ${className}`} aria-label={title}>
      <div className="chart-bar">
        {legend && legend.length > 1 ? (
          <ul className="chart-legend" aria-label="Legend">{legend.map((l) => <li key={l.key ?? l.label}><Swatch color={l.color} shape={l.shape} dashed={l.dashed} />{l.label}</li>)}</ul>
        ) : <span />}
        {table && !empty && <button type="button" className="btn ghost sm chart-toggle" aria-pressed={asTable} onClick={() => setAsTable(!asTable)}>{asTable ? 'Show chart' : 'View as table'}</button>}
      </div>
      <TipCtx.Provider value={{ show, hide }}>
        <div className="chart-plot" ref={plotRef} style={{ minHeight: empty ? 0 : height }}>
          {empty ? <div className="chart-empty">{empty}</div>
            : asTable && table ? (
              <div className="chart-table" tabIndex={0} role="region" aria-label={`${title} data`}>
                <table className="tbl compact"><thead><tr>{table.columns.map((c, i) => <th key={c} className={i ? 'r' : ''}>{c}</th>)}</tr></thead>
                  <tbody>{table.rows.map((r, i) => <tr key={i}>{r.map((v, j) => <td key={j} className={j ? 'r num' : ''}>{v}</td>)}</tr>)}</tbody></table>
              </div>
            ) : (
              <>
                {children(Math.max(minWidth ?? 0, w))}
                {tip && (
                  <div className={`chart-tip${flip ? ' flip' : ''}`} style={{ left: tip.x, top: tip.y }} role="presentation">
                    {tip.title && <div className="chart-tip-title">{tip.title}</div>}
                    {tip.rows?.map((r) => <div key={r.label} className="chart-tip-row">{r.color && <span className="chart-tip-dot" style={{ background: r.color }} />}<span>{r.label}</span><strong className="num">{r.value}</strong></div>)}
                  </div>
                )}
              </>
            )}
        </div>
      </TipCtx.Provider>
      {summary && <figcaption className="sr-only">{summary}</figcaption>}
    </figure>
  );
}

/** Builds the table-view rows of a category chart. */
export function categoryTable(labels, series, kind, opts, first = 'Category') {
  return { columns: [first, ...series.map((s) => s.label)], rows: labels.map((l, i) => [l, ...series.map((s) => (s.values[i] === null || s.values[i] === undefined ? '–' : valueLabel(s.values[i], kind, opts)))]) };
}
/** One-sentence summary for assistive technology. */
export function describeSeries(title, labels, series, kind, opts) {
  if (!labels.length) return `${title}: no data.`;
  const parts = series.map((s) => {
    const vals = s.values.filter((v) => Number.isFinite(v)); if (!vals.length) return `${s.label}: no values`;
    const max = Math.max(...vals); const mi = s.values.indexOf(max);
    return `${s.label} peaks at ${valueLabel(max, kind, opts)} (${labels[mi]})`;
  });
  return `${title}. ${labels.length} categories from ${labels[0]} to ${labels[labels.length - 1]}. ${parts.join('; ')}.`;
}
