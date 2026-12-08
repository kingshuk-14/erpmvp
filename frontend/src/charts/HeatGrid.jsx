import ChartFrame, { useTip } from './ChartFrame.jsx';
import { rampIndex, valueLabel } from './chartMath.js';

const RAMP = ['var(--seq-1)', 'var(--seq-2)', 'var(--seq-3)', 'var(--seq-4)', 'var(--seq-5)'];

/** Heat grid: rows x columns of numbers on a single-hue sequential ramp. Each cell prints its value (colour is never the only encoding). values[r][c], null = no data. */
export default function HeatGrid({ title, rows, cols, values, kind = 'count', money, cell = 52, onSelect, emptyText = 'No data.' }) {
  const flat = values.flat().filter(Number.isFinite);
  const lo = Math.min(0, ...flat); const hi = Math.max(0, ...flat);
  const table = { columns: ['', ...cols], rows: rows.map((r, i) => [r, ...cols.map((_, j) => (Number.isFinite(values[i]?.[j]) ? valueLabel(values[i][j], kind, money) : '–'))]) };
  return (
    <ChartFrame title={title} table={table} height={rows.length * 34 + 56} empty={flat.length ? null : emptyText} summary={`${title}. ${rows.length} rows by ${cols.length} columns.`}>
      {(w) => <Plot {...{ w, rows, cols, values, kind, money, lo, hi, cell, onSelect, title }} />}
    </ChartFrame>
  );
}
function Plot({ w, rows, cols, values, kind, money, lo, hi, cell, onSelect, title }) {
  const tip = useTip();
  const left = Math.min(170, Math.max(...rows.map((r) => String(r).length)) * 6.4 + 12);
  const cw = Math.max(36, Math.min(cell + 30, (w - left - 8) / Math.max(1, cols.length)));
  const H = rows.length * 34 + 56;
  return (
    <svg width={w} height={H} role="group" aria-label={title} className="chart-svg">
      {cols.map((c, j) => <text key={c} x={left + j * cw + cw / 2} y={14} textAnchor="middle" className="tick">{c}</text>)}
      {rows.map((r, i) => (
        <g key={r}>
          <text x={left - 8} y={24 + i * 34 + 15} dy="0.32em" textAnchor="end" className="tick">{r}</text>
          {cols.map((c, j) => {
            const v = values[i]?.[j]; const has = Number.isFinite(v); const k = has ? rampIndex(v, lo, hi, RAMP.length) : -1; const txt = has ? valueLabel(v, kind, money) : '–';
            return (
              <g key={c} tabIndex={0} role="img" aria-label={`${r}, ${c}: ${txt}`} className={onSelect ? 'bar clickable' : 'bar'}
                onFocus={() => tip.show(left + j * cw + cw / 2, 24 + i * 34, { title: `${r} · ${c}`, rows: [{ label: 'Value', value: txt }] })} onBlur={tip.hide}
                onClick={onSelect && has ? () => onSelect(i, j) : undefined} onKeyDown={onSelect ? (e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); onSelect(i, j); } } : undefined}>
                <rect x={left + j * cw + 1} y={24 + i * 34} width={cw - 2} height={30} rx={4} fill={has ? RAMP[k] : 'var(--surface-3)'} />
                <text x={left + j * cw + cw / 2} y={24 + i * 34 + 15} dy="0.32em" textAnchor="middle" className={`heat-text${k >= 3 ? ' on-dark' : ''}`}>{txt}</text>
              </g>
            );
          })}
        </g>
      ))}
      <g transform={`translate(${left},${H - 14})`}>
        <text x={0} y={0} className="tick" dy="0.32em">Low</text>
        {RAMP.map((c, i) => <rect key={c} x={34 + i * 22} y={-6} width={20} height={12} rx={2} fill={c} />)}
        <text x={34 + RAMP.length * 22 + 6} y={0} className="tick" dy="0.32em">High</text>
      </g>
    </svg>
  );
}
