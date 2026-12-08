import ChartFrame, { seriesColor, useTip } from './ChartFrame.jsx';
import { formatPct, funnelStages, valueLabel } from './chartMath.js';

/** Funnel: stages [{ label, value }] top to bottom. Shows the value and the stage-to-stage conversion on every stage; each stage is focusable and can drill down. */
export default function Funnel({ title, stages, kind = 'count', money, onSelect, emptyText = 'No data.' }) {
  const st = funnelStages(stages);
  const table = { columns: ['Stage', 'Value', 'Conversion from previous'], rows: st.map((s) => [s.label, valueLabel(s.value, kind, money), s.conversion === null ? '–' : formatPct(s.conversion)]) };
  const empty = st.some((s) => s.value > 0) ? null : emptyText;
  return (
    <ChartFrame title={title} table={table} height={st.length * 44 + 8} empty={empty} summary={`${title}. ${table.rows.map((r) => `${r[0]} ${r[1]}`).join('; ')}.`}>
      {(w) => <Plot w={w} st={st} kind={kind} money={money} onSelect={onSelect} title={title} />}
    </ChartFrame>
  );
}
function Plot({ w, st, kind, money, onSelect, title }) {
  const tip = useTip();
  const left = Math.min(170, Math.max(...st.map((s) => String(s.label).length)) * 6.4 + 12);
  const iw = Math.max(60, w - left - 150); const H = st.length * 44 + 8;
  return (
    <svg width={w} height={H} role="group" aria-label={title} className="chart-svg">
      {st.map((s, i) => {
        const bw = Math.max(6, iw * s.ratio); const y = i * 44 + 4; const val = valueLabel(s.value, kind, money);
        return (
          <g key={s.label} tabIndex={0} role="img" aria-label={`${s.label}: ${val}${s.conversion === null ? '' : `, ${formatPct(s.conversion)} of the previous stage`}`} className={onSelect ? 'bar clickable' : 'bar'}
            onFocus={() => tip.show(left + (iw + bw) / 2, y, { title: s.label, rows: [{ label: 'Value', value: val }] })} onBlur={tip.hide}
            onClick={onSelect ? () => onSelect(i) : undefined} onKeyDown={onSelect ? (e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); onSelect(i); } } : undefined}>
            <text x={left - 8} y={y + 18} dy="0.32em" textAnchor="end" className="tick">{s.label}</text>
            <rect x={left + (iw - bw) / 2} y={y} width={bw} height={36} rx={4} fill={seriesColor(0)} opacity={1 - i * 0.12} stroke="var(--chart-surface)" strokeWidth="1.5" />
            <text x={left + iw + 12} y={y + 12} dy="0.32em" className="tick strong">{val}</text>
            <text x={left + iw + 12} y={y + 28} dy="0.32em" className="tick">{s.conversion === null ? 'entry stage' : `${formatPct(s.conversion)} of previous`}</text>
          </g>
        );
      })}
    </svg>
  );
}
