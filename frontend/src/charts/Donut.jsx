import ChartFrame, { seriesColor, useTip } from './ChartFrame.jsx';
import { arcPath, donutSlices, valueLabel, formatPct } from './chartMath.js';

/** Donut chart. items: [{ label, value, color? }]; `center` = { value, label } shown in the hole (defaults to the total). Legend always lists value and share. */
export default function Donut({ title, items, kind = 'count', money, size = 200, center, onSelect, emptyText = 'No data.' }) {
  const colored = items.map((it, i) => ({ ...it, color: it.color ?? seriesColor(i) }));
  const total = colored.reduce((s, it) => s + Math.max(0, it.value), 0);
  const legend = colored.map((it) => ({ key: it.label, label: `${it.label} · ${valueLabel(it.value, kind, money)} (${total ? formatPct(it.value / total) : '0%'})`, color: it.color }));
  const table = { columns: ['Item', 'Value', 'Share'], rows: colored.map((it) => [it.label, valueLabel(it.value, kind, money), total ? formatPct(it.value / total) : '–']) };
  return (
    <ChartFrame title={title} summary={`${title}. ${colored.map((it) => `${it.label} ${valueLabel(it.value, kind, money)}`).join('; ')}.`} legend={legend}
      table={table} height={size} empty={total > 0 ? null : emptyText} className="chart-donut">
      {(w) => <Plot {...{ w, size, colored, total, kind, money, center, onSelect, title }} />}
    </ChartFrame>
  );
}
function Plot({ w, size, colored, total, kind, money, center, onSelect, title }) {
  const tip = useTip();
  const cx = w / 2; const cy = size / 2; const ro = size / 2 - 6; const ri = ro * 0.62;
  const slices = donutSlices(colored.map((c) => c.value));
  return (
    <svg width={w} height={size} role="group" aria-label={title} className="chart-svg">
      {slices.map((s, i) => s.end > s.start && (
        <path key={i} d={arcPath(cx, cy, ro, ri, s.start, s.end)} fill={colored[i].color} stroke="var(--chart-surface)" strokeWidth="2" tabIndex={0} role="img" className={`bar${onSelect ? ' clickable' : ''}`}
          aria-label={`${colored[i].label}: ${valueLabel(colored[i].value, kind, money)}, ${formatPct(s.share)}`}
          onMouseMove={(e) => { const p = e.currentTarget.ownerSVGElement.getBoundingClientRect(); tip.show(e.clientX - p.left + 12, e.clientY - p.top - 8, { title: colored[i].label, rows: [{ label: formatPct(s.share), value: valueLabel(colored[i].value, kind, money) }] }); }}
          onMouseLeave={tip.hide} onFocus={() => tip.show(cx + 14, cy - 10, { title: colored[i].label, rows: [{ label: formatPct(s.share), value: valueLabel(colored[i].value, kind, money) }] })} onBlur={tip.hide}
          onClick={onSelect ? () => onSelect(i) : undefined} onKeyDown={onSelect ? (e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); onSelect(i); } } : undefined} />
      ))}
      <text x={cx} y={cy - 2} textAnchor="middle" className="donut-value">{center?.value ?? valueLabel(total, kind, money)}</text>
      <text x={cx} y={cy + 16} textAnchor="middle" className="tick">{center?.label ?? 'Total'}</text>
    </svg>
  );
}
