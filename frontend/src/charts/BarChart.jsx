import ChartFrame, { categoryTable, describeSeries, seriesColor, useTip } from './ChartFrame.jsx';
import { band, extent, linear, niceScale, stack, tickLabel, valueLabel } from './chartMath.js';

const trunc = (s, n) => (String(s).length > n ? `${String(s).slice(0, n - 1)}…` : String(s));

/** Rounded rectangle with only the data end rounded (r px), anchored to the baseline. up=true: end at the top. */
export function barPath(x, y, w, h, r, up = true) {
  const rr = Math.max(0, Math.min(r, w / 2, h));
  if (h <= 0 || w <= 0) return '';
  return up
    ? `M${x},${y + h}V${y + rr}Q${x},${y} ${x + rr},${y}H${x + w - rr}Q${x + w},${y} ${x + w},${y + rr}V${y + h}Z`
    : `M${x},${y}V${y + h - rr}Q${x},${y + h} ${x + rr},${y + h}H${x + w - rr}Q${x + w},${y + h} ${x + w},${y + h - rr}V${y}Z`;
}

/**
 * Bar chart: vertical or horizontal, single, grouped or stacked series.
 * Props: labels (categories), series [{ key, label, values, color? }], mode 'grouped'|'stacked', orientation, kind 'money'|'count'|'pct', money {currency, minorUnits, system},
 * target (a reference value drawn as a dashed line), onSelect(categoryIndex, seriesIndex) for drill-down, height.
 * Every bar is keyboard focusable (Enter/Space triggers onSelect) and labelled for assistive technology; the table view is the text alternative.
 */
export default function BarChart({ title, labels, series, mode = 'grouped', orientation = 'vertical', kind = 'count', money, target, targetLabel = 'Target', onSelect, height = 260, emptyText = 'No data for this period.' }) {
  const hasData = labels.length > 0 && series.some((s) => s.values.some((v) => Number.isFinite(v) && v !== 0));
  const colored = series.map((s, i) => ({ ...s, color: s.color ?? seriesColor(i) }));
  const legend = colored.map((s) => ({ key: s.key, label: s.label, color: s.color }));
  const table = categoryTable(labels, colored, kind, money);
  const summary = describeSeries(title, labels, colored, kind, money);
  const horizontal = orientation === 'horizontal';
  const H = horizontal ? Math.max(height, labels.length * (colored.length > 1 && mode === 'grouped' ? 14 * colored.length + 14 : 34) + 40) : height;
  return (
    <ChartFrame title={title} summary={summary} legend={legend} table={table} height={H} empty={hasData ? null : emptyText}>
      {(w) => <Plot {...{ w, H, labels, colored, mode, horizontal, kind, money, target, targetLabel, onSelect, title }} />}
    </ChartFrame>
  );
}

function Plot({ w, H, labels, colored, mode, horizontal, kind, money, target, targetLabel, onSelect, title }) {
  const tip = useTip();
  const n = labels.length;
  const maxLabel = horizontal ? Math.min(22, Math.max(...labels.map((l) => String(l).length), 4)) : 0;
  const m = { top: 12, right: horizontal ? 24 : 12, bottom: horizontal ? 28 : 34, left: horizontal ? Math.min(180, maxLabel * 6.4 + 16) : 56 };
  const iw = Math.max(40, w - m.left - m.right); const ih = H - m.top - m.bottom;
  const [lo, hi] = extent(colored, n, mode);
  const sc = niceScale(Math.min(lo, target ?? lo), Math.max(hi, target ?? hi), horizontal ? (iw < 300 ? 2 : 4) : 5);
  const val = linear([sc.min, sc.max], horizontal ? [0, iw] : [ih, 0]);
  const cat = band(n, horizontal ? [0, ih] : [0, iw], 0.3);
  const st = mode === 'stacked' ? stack(colored, n) : null;
  const fmt = (v) => valueLabel(v, kind, money);
  const focusTip = (e, i, extra) => {
    const r = e.currentTarget.getBoundingClientRect(); const p = e.currentTarget.ownerSVGElement.getBoundingClientRect();
    tip.show(r.left - p.left + r.width / 2, r.top - p.top, { title: labels[i], rows: extra });
  };
  const rowsFor = (i) => (mode === 'stacked' ? colored.map((s) => ({ label: s.label, color: s.color, value: fmt(s.values[i] ?? 0) })) : colored.map((s) => ({ label: s.label, color: s.color, value: fmt(s.values[i] ?? 0) })));
  const bars = [];
  labels.forEach((lab, i) => {
    const k = colored.length;
    colored.forEach((s, si) => {
      const v = s.values[i]; if (!Number.isFinite(v) || v === 0) return;
      let a0; let a1; let off; let thick;
      if (mode === 'stacked') { a0 = st[si][i].y0; a1 = st[si][i].y1; off = 0; thick = cat.width; }
      else { a0 = 0; a1 = v; thick = cat.width / k; off = si * thick; }
      const up = a1 >= a0;
      const label = `${lab}, ${s.label}: ${fmt(v)}`;
      let d;
      if (horizontal) {
        const x0 = val(Math.min(a0, a1)); const x1 = val(Math.max(a0, a1));
        const rounded = mode !== 'stacked' || si === colored.length - 1 || !colored.slice(si + 1).some((t) => (t.values[i] ?? 0) !== 0);
        d = rounded ? `M${x0},${cat(i) + off}H${x1 - 4}Q${x1},${cat(i) + off} ${x1},${cat(i) + off + 4}V${cat(i) + off + thick - 4}Q${x1},${cat(i) + off + thick} ${x1 - 4},${cat(i) + off + thick}H${x0}Z` : `M${x0},${cat(i) + off}H${x1}V${cat(i) + off + thick}H${x0}Z`;
        if (x1 - x0 < 6) d = `M${x0},${cat(i) + off}H${x1}V${cat(i) + off + thick}H${x0}Z`;
      } else {
        const yTop = val(Math.max(a0, a1)); const yBot = val(Math.min(a0, a1));
        const topmost = mode !== 'stacked' || !colored.slice(si + 1).some((t) => (t.values[i] ?? 0) > 0);
        d = topmost ? barPath(cat(i) + off, yTop, thick, yBot - yTop, 4, up) : `M${cat(i) + off},${yTop}h${thick}v${yBot - yTop}h${-thick}Z`;
      }
      bars.push(
        <path key={`${i}-${si}`} d={d} fill={s.color} stroke="var(--chart-surface)" strokeWidth="1.5" className={`bar${onSelect ? ' clickable' : ''}`} tabIndex={0} role="img" aria-label={label}
          onMouseMove={(e) => { const p = e.currentTarget.ownerSVGElement.getBoundingClientRect(); tip.show(e.clientX - p.left + 12, e.clientY - p.top - 8, { title: lab, rows: rowsFor(i) }); }}
          onMouseLeave={tip.hide} onFocus={(e) => focusTip(e, i, rowsFor(i))} onBlur={tip.hide}
          onClick={onSelect ? () => onSelect(i, si) : undefined}
          onKeyDown={onSelect ? (e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); onSelect(i, si); } } : undefined} />,
      );
    });
  });
  return (
    <svg width={w} height={H} role="group" aria-label={title} className="chart-svg">
      <g transform={`translate(${m.left},${m.top})`}>
        {sc.ticks.map((t) => (
          <g key={t}>
            {horizontal
              ? <line x1={val(t)} x2={val(t)} y1={0} y2={ih} className={`grid${t === 0 ? ' zero' : ''}`} />
              : <line x1={0} x2={iw} y1={val(t)} y2={val(t)} className={`grid${t === 0 ? ' zero' : ''}`} />}
            {horizontal
              ? <text x={val(t)} y={ih + 16} textAnchor="middle" className="tick">{tickLabel(t, kind, money)}</text>
              : <text x={-8} y={val(t)} dy="0.32em" textAnchor="end" className="tick">{tickLabel(t, kind, money)}</text>}
          </g>
        ))}
        {labels.map((lab, i) => (horizontal
          ? <text key={i} x={-8} y={cat(i) + cat.width / 2} dy="0.32em" textAnchor="end" className="tick"><title>{lab}</title>{trunc(lab, 22)}</text>
          : (n <= 14 || i % Math.ceil(n / 12) === 0) && <text key={i} x={cat(i) + cat.width / 2} y={ih + 18} textAnchor="middle" className="tick"><title>{lab}</title>{trunc(lab, Math.max(5, Math.floor(cat.step / 6.5)))}</text>))}
        {bars}
        {target !== undefined && target !== null && (
          <g>
            {horizontal ? <line x1={val(target)} x2={val(target)} y1={0} y2={ih} className="target" /> : <line x1={0} x2={iw} y1={val(target)} y2={val(target)} className="target" />}
            <text x={horizontal ? val(target) : iw} y={horizontal ? -2 : val(target) - 4} textAnchor="end" className="tick target-label">{targetLabel} {tickLabel(target, kind, money)}</text>
          </g>
        )}
      </g>
    </svg>
  );
}
