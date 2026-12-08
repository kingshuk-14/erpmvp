import { useId } from 'react';

/** Tiny trend line for KPI tiles. data: numbers (plain, any unit). Scales to the width of its container (viewBox with a non-scaling stroke). */
export function Sparkline({ data, label = 'Trend', className = '', area = true, width = 100, height = 28 }) {
  const id = useId();
  const vals = (data ?? []).filter((v) => Number.isFinite(v));
  if (vals.length < 2) return null;
  const lo = Math.min(...vals); const hi = Math.max(...vals); const span = hi - lo || 1;
  const pad = 3;
  const pts = vals.map((v, i) => [pad + (i / (vals.length - 1)) * (width - 2 * pad), height - pad - ((v - lo) / span) * (height - 2 * pad)]);
  const d = pts.map((p, i) => `${i ? 'L' : 'M'}${p[0].toFixed(1)},${p[1].toFixed(1)}`).join('');
  const last = pts[pts.length - 1];
  const dir = vals[vals.length - 1] > vals[0] ? 'rising' : vals[vals.length - 1] < vals[0] ? 'falling' : 'flat';
  return (
    <svg className={`sparkline ${className}`} viewBox={`0 0 ${width} ${height}`} preserveAspectRatio="none" role="img" aria-labelledby={id}>
      <title id={id}>{`${label}: ${dir}, ${vals.length} points`}</title>
      {area && <path d={`${d}L${last[0]},${height}L${pts[0][0]},${height}Z`} className="spark-area" />}
      <path d={d} className="spark-line" vectorEffect="non-scaling-stroke" />
    </svg>
  );
}
