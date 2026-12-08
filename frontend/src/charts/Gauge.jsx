import { useId } from 'react';
import ChartFrame, { useTip } from './ChartFrame.jsx';
import { arcPath, clamp, gaugeAngle, linear, niceScale, polar, tickLabel, valueLabel } from './chartMath.js';

/** Semicircle gauge. bands: [{ to, tone: 'success'|'warning'|'error' }] ascending; the needle value is also printed (never colour alone). */
export function Gauge({ label, value, min = 0, max = 100, bands = [], kind = 'pct', money, hint }) {
  const id = useId();
  const w = 200; const h = 120; const cx = 100; const cy = 104; const ro = 86; const ri = 64;
  const a = gaugeAngle(value ?? min, min, max);
  const tip = polar(cx, cy, ri - 6, a);
  let from = min;
  const text = value === null || value === undefined ? 'no value' : valueLabel(value, kind, money);
  const band = bands.find((b) => value <= b.to);
  return (
    <figure className="gauge" aria-label={label}>
      <svg viewBox={`0 0 ${w} ${h}`} role="img" aria-labelledby={id} className="chart-svg">
        <title id={id}>{`${label}: ${text}${band ? ` (${band.tone === 'success' ? 'on track' : band.tone === 'warning' ? 'watch' : 'critical'})` : ''}`}</title>
        {(bands.length ? bands : [{ to: max, tone: 'neutral' }]).map((b, i) => { const s = gaugeAngle(from, min, max); const e = gaugeAngle(b.to, min, max); from = b.to; return <path key={i} d={arcPath(cx, cy, ro, ri, s, e)} className={`gauge-band ${b.tone}`} />; })}
        {value !== null && value !== undefined && <line x1={cx} y1={cy} x2={tip.x} y2={tip.y} className="gauge-needle" />}
        <circle cx={cx} cy={cy} r={5} className="gauge-hub" />
        <text x={cx - ro + 11} y={cy + 14} textAnchor="middle" className="tick">{tickLabel(min, kind, money)}</text>
        <text x={cx + ro - 11} y={cy + 14} textAnchor="middle" className="tick">{tickLabel(max, kind, money)}</text>
      </svg>
      <div className="gauge-value num">{text}</div>
      <div className="gauge-label">{label}</div>
      {hint && <div className="small muted">{hint}</div>}
    </figure>
  );
}

/** Bullet chart rows: [{ label, value, target, max, to? }] - actual bar, target tick, qualitative background. Value text is always printed. */
export function BulletChart({ title, rows, kind = 'pct', money, emptyText = 'No data.' }) {
  const table = { columns: ['Item', 'Actual', 'Target'], rows: rows.map((r) => [r.label, valueLabel(r.value, kind, money), r.target === undefined ? '–' : valueLabel(r.target, kind, money)]) };
  return (
    <ChartFrame title={title} table={table} height={rows.length * 38 + 8} empty={rows.length ? null : emptyText} summary={`${title}. ${table.rows.map((r) => `${r[0]} ${r[1]} of ${r[2]}`).join('; ')}.`}>
      {(w) => <BulletPlot w={w} rows={rows} kind={kind} money={money} title={title} />}
    </ChartFrame>
  );
}
function BulletPlot({ w, rows, kind, money, title }) {
  const tip = useTip();
  const left = Math.min(180, Math.max(...rows.map((r) => String(r.label).length)) * 6.4 + 12); const right = 90;
  const iw = Math.max(40, w - left - right);
  return (
    <svg width={w} height={rows.length * 38 + 8} role="group" aria-label={title} className="chart-svg">
      {rows.map((r, i) => {
        const max = r.max ?? niceScale(0, Math.max(r.value, r.target ?? 0), 4).max; const x = linear([0, max], [0, iw]);
        const y = i * 38 + 6; const label = `${r.label}: ${valueLabel(r.value, kind, money)}${r.target !== undefined ? ` against ${valueLabel(r.target, kind, money)}` : ''}`;
        return (
          <g key={r.label} tabIndex={0} role="img" aria-label={label} onFocus={() => tip.show(left + x(r.value), y, { title: r.label, rows: [{ label: 'Actual', value: valueLabel(r.value, kind, money) }, ...(r.target !== undefined ? [{ label: 'Target', value: valueLabel(r.target, kind, money) }] : [])] })} onBlur={tip.hide}>
            <text x={left - 8} y={y + 12} textAnchor="end" dy="0.32em" className="tick">{r.label.length > 26 ? `${r.label.slice(0, 25)}…` : r.label}</text>
            <rect x={left} y={y} width={iw} height={24} rx={3} className="bullet-bg" />
            <rect x={left} y={y + 7} width={clamp(x(Math.max(0, r.value)), 0, iw)} height={10} rx={2} className="bullet-bar" />
            {r.target !== undefined && <line x1={left + x(r.target)} x2={left + x(r.target)} y1={y + 2} y2={y + 22} className="bullet-target" />}
            <text x={left + iw + 8} y={y + 12} dy="0.32em" className="tick strong">{valueLabel(r.value, kind, money)}</text>
          </g>
        );
      })}
    </svg>
  );
}
