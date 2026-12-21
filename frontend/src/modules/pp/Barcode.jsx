import { bars } from './barcode128.js';

/** Code 128 barcode of a text as inline SVG, with the text underneath. `unit` is the width of one module in px. */
export default function Barcode({ value, unit = 2, height = 56 }) {
  let b;
  try { b = bars(value); } catch { return <span className="mono">{value}</span>; }
  return (
    <svg role="img" aria-label={`Barcode ${value}`} width={b.width * unit} height={height + 18} viewBox={`0 0 ${b.width * unit} ${height + 18}`} style={{ background: '#fff', maxWidth: '100%' }}>
      {b.bars.map((r) => <rect key={r.x} x={r.x * unit} y={0} width={r.w * unit} height={height} fill="#000" />)}
      <text x={(b.width * unit) / 2} y={height + 14} textAnchor="middle" fontFamily="monospace" fontSize="13" fill="#000">{value}</text>
    </svg>
  );
}
