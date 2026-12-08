import { useState } from 'react';
import ChartFrame, { categoryTable, describeSeries, Marker, MARKERS, seriesColor, useTip } from './ChartFrame.jsx';
import { areaPath, band, linear, linePath, niceScale, tickLabel, valueLabel } from './chartMath.js';

/**
 * Line / area chart with a crosshair tooltip. series: [{ key, label, values (null = gap), color?, area?, dashed? }].
 * One keyboard tab stop: Left/Right (or Home/End) move between categories; the active category is announced through a live region and shows the tooltip.
 * onSelect(categoryIndex) for drill-down (Enter or click).
 */
export default function LineChart({ title, labels, series, kind = 'count', money, height = 260, onSelect, emptyText = 'No data for this period.', yMin }) {
  const colored = series.map((s, i) => ({ ...s, color: s.color ?? (s.dashed ? 'var(--series-neutral)' : seriesColor(i)), shape: MARKERS[i % MARKERS.length] }));
  const hasData = labels.length > 0 && colored.some((s) => s.values.some((v) => Number.isFinite(v)));
  const legend = colored.map((s) => ({ key: s.key, label: s.label, color: s.color, shape: s.shape, dashed: s.dashed }));
  return (
    <ChartFrame title={title} summary={describeSeries(title, labels, colored, kind, money)} legend={legend} table={categoryTable(labels, colored, kind, money)} height={height} empty={hasData ? null : emptyText}>
      {(w) => <Plot {...{ w, height, labels, colored, kind, money, onSelect, title, yMin }} />}
    </ChartFrame>
  );
}

function Plot({ w, height, labels, colored, kind, money, onSelect, title, yMin }) {
  const tip = useTip();
  const [active, setActive] = useState(null);
  const n = labels.length;
  const m = { top: 12, right: 16, bottom: 30, left: 56 };
  const iw = Math.max(40, w - m.left - m.right); const ih = height - m.top - m.bottom;
  const all = colored.flatMap((s) => s.values).filter(Number.isFinite);
  const sc = niceScale(yMin !== undefined ? yMin : Math.min(...all, 0), Math.max(...all, 0), 5, yMin === undefined);
  const y = linear([sc.min, sc.max], [ih, 0]);
  const xb = band(n, [0, iw], 0);
  const x = (i) => (n === 1 ? iw / 2 : xb(i) + xb.step / 2);
  const fmt = (v) => valueLabel(v, kind, money);
  const rowsFor = (i) => colored.map((s) => ({ label: s.label, color: s.color, value: Number.isFinite(s.values[i]) ? fmt(s.values[i]) : '–' }));
  const place = (i) => {
    setActive(i);
    const ys = colored.map((s) => s.values[i]).filter(Number.isFinite).map(y);
    tip.show(m.left + x(i) + 12, m.top + (ys.length ? Math.min(...ys) : ih / 2) - 8, { title: labels[i], rows: rowsFor(i) });
  };
  const leave = () => { setActive(null); tip.hide(); };
  const nearest = (e) => { const r = e.currentTarget.getBoundingClientRect(); return Math.max(0, Math.min(n - 1, Math.round((e.clientX - r.left - m.left) / (xb.step || 1) - 0.5 + (n === 1 ? 0.5 : 0)))); };
  const key = (e) => {
    const cur = active ?? -1; let next = null;
    if (e.key === 'ArrowRight') next = Math.min(n - 1, cur + 1); else if (e.key === 'ArrowLeft') next = Math.max(0, cur === -1 ? 0 : cur - 1); else if (e.key === 'Home') next = 0; else if (e.key === 'End') next = n - 1;
    else if ((e.key === 'Enter' || e.key === ' ') && onSelect && active !== null) { e.preventDefault(); onSelect(active); return; } else if (e.key === 'Escape') { leave(); return; }
    if (next !== null) { e.preventDefault(); place(next); }
  };
  return (
    <>
      <svg width={w} height={height} role="group" aria-label={`${title}. Use the left and right arrow keys to move between points.`} className="chart-svg" tabIndex={0}
        onKeyDown={key} onFocus={() => { if (active === null) place(n - 1); }} onBlur={leave} onMouseMove={(e) => place(nearest(e))} onMouseLeave={leave} onClick={onSelect ? () => active !== null && onSelect(active) : undefined}>
        <g transform={`translate(${m.left},${m.top})`}>
          {sc.ticks.map((t) => (
            <g key={t}><line x1={0} x2={iw} y1={y(t)} y2={y(t)} className={`grid${t === 0 ? ' zero' : ''}`} /><text x={-8} y={y(t)} dy="0.32em" textAnchor="end" className="tick">{tickLabel(t, kind, money)}</text></g>
          ))}
          {labels.map((lab, i) => (n <= 12 || i % Math.ceil(n / 10) === 0) && <text key={i} x={x(i)} y={ih + 18} textAnchor="middle" className="tick">{lab}</text>)}
          {active !== null && <line x1={x(active)} x2={x(active)} y1={0} y2={ih} className="crosshair" />}
          {colored.map((s) => {
            const pts = s.values.map((v, i) => (Number.isFinite(v) ? { x: x(i), y: y(v) } : null));
            return (
              <g key={s.key}>
                {s.area && <path d={areaPath(pts, y(Math.max(sc.min, 0)))} fill={s.color} className="area" />}
                <path d={linePath(pts)} stroke={s.color} className={`line${s.dashed ? ' dashed' : ''}`} fill="none" />
                {!s.dashed && pts.map((p, i) => p && (n <= 24 || i === active) && <Marker key={i} shape={s.shape} x={p.x} y={p.y} size={active === i ? 10 : 7} fill={s.color} />)}
              </g>
            );
          })}
        </g>
      </svg>
      <div className="sr-only" role="status" aria-live="polite">{active !== null ? `${labels[active]}: ${colored.map((s) => `${s.label} ${Number.isFinite(s.values[active]) ? fmt(s.values[active]) : 'no value'}`).join(', ')}` : ''}</div>
    </>
  );
}
