// Pure chart maths and number formatting. No React, no DOM: everything here is unit-tested (see __tests__/chartMath.test.js).
// MONEY CONVENTION: amounts arrive in integer MINOR units (paise, cents) exactly as the API returns them; formatters divide by 10^minorUnits for display.
// Charts only ever plot the rupee value (a double) for geometry; the ledger numbers themselves are never altered.

export const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));

/** "Nice" axis for [min,max]: returns { min, max, step, ticks } with 1/2/2.5/5 x 10^k steps. Always includes 0 when includeZero. */
export function niceScale(min, max, count = 5, includeZero = true) {
  let lo = Number.isFinite(min) ? min : 0; let hi = Number.isFinite(max) ? max : 1;
  if (includeZero) { lo = Math.min(lo, 0); hi = Math.max(hi, 0); }
  if (lo === hi) { hi = lo + 1; }
  const raw = (hi - lo) / Math.max(1, count);
  const mag = 10 ** Math.floor(Math.log10(raw));
  const norm = raw / mag;
  const step = (norm <= 1 ? 1 : norm <= 2 ? 2 : norm <= 2.5 ? 2.5 : norm <= 5 ? 5 : 10) * mag;
  const nmin = Math.floor(lo / step) * step; const nmax = Math.ceil(hi / step) * step;
  const ticks = [];
  for (let v = nmin; v <= nmax + step / 2; v += step) ticks.push(Math.abs(v) < step / 1e6 ? 0 : +v.toPrecision(12));
  return { min: nmin, max: nmax, step, ticks };
}

/** Linear scale domain -> range (works with inverted ranges for SVG y axes). */
export function linear([d0, d1], [r0, r1]) {
  const f = (v) => (d1 === d0 ? (r0 + r1) / 2 : r0 + ((v - d0) / (d1 - d0)) * (r1 - r0));
  f.invert = (p) => (r1 === r0 ? d0 : d0 + ((p - r0) / (r1 - r0)) * (d1 - d0));
  return f;
}

/** Band scale for n categories over [r0,r1] with padding (0..1) between bands. */
export function band(n, [r0, r1], padding = 0.2) {
  const step = n === 0 ? 0 : (r1 - r0) / n;
  const width = step * (1 - padding);
  const offset = (step - width) / 2;
  const f = (i) => r0 + i * step + offset;
  f.width = width; f.step = step;
  return f;
}

/** Stack series values per category. series: [{ values: number[] }]. Returns [[{ y0, y1 }...] per series]. Negative values stack downward from 0. */
export function stack(series, n) {
  const pos = Array(n).fill(0); const neg = Array(n).fill(0);
  return series.map((s) => Array.from({ length: n }, (_, i) => {
    const v = s.values[i] ?? 0;
    if (v >= 0) { const y0 = pos[i]; pos[i] += v; return { y0, y1: pos[i] }; }
    const y0 = neg[i]; neg[i] += v; return { y0, y1: neg[i] };
  }));
}

/** Extent of a stacked or grouped dataset including zero. */
export function extent(series, n, mode = 'grouped') {
  if (mode === 'stacked') {
    const st = stack(series, n); let lo = 0; let hi = 0;
    st.forEach((s) => s.forEach((p) => { lo = Math.min(lo, p.y0, p.y1); hi = Math.max(hi, p.y0, p.y1); }));
    return [lo, hi];
  }
  let lo = 0; let hi = 0;
  series.forEach((s) => s.values.forEach((v) => { if (Number.isFinite(v)) { lo = Math.min(lo, v); hi = Math.max(hi, v); } }));
  return [lo, hi];
}

/** SVG path for a polyline; null values break the line. pts: [{x, y}|null]. */
export function linePath(pts) {
  let d = ''; let pen = false;
  pts.forEach((p) => { if (!p || !Number.isFinite(p.y)) { pen = false; return; } d += `${pen ? 'L' : 'M'}${p.x.toFixed(2)},${p.y.toFixed(2)}`; pen = true; });
  return d;
}
/** Closed area path between the line and a baseline y (gaps split the area). */
export function areaPath(pts, baseY) {
  const runs = []; let cur = [];
  pts.forEach((p) => { if (!p || !Number.isFinite(p.y)) { if (cur.length) runs.push(cur); cur = []; } else cur.push(p); });
  if (cur.length) runs.push(cur);
  return runs.map((r) => `M${r[0].x.toFixed(2)},${baseY.toFixed(2)}${r.map((p) => `L${p.x.toFixed(2)},${p.y.toFixed(2)}`).join('')}L${r[r.length - 1].x.toFixed(2)},${baseY.toFixed(2)}Z`).join('');
}

/** Point of a polar coordinate (angle in radians, 0 = 12 o'clock, clockwise). */
export const polar = (cx, cy, r, a) => ({ x: cx + r * Math.sin(a), y: cy - r * Math.cos(a) });
/** Donut/pie slice path from angle a0 to a1 (radians), inner radius ri (0 = pie). Full circles are drawn as two halves. */
export function arcPath(cx, cy, ro, ri, a0, a1) {
  const span = a1 - a0;
  if (span >= Math.PI * 2 - 1e-6) { const m = a0 + Math.PI; return `${arcPath(cx, cy, ro, ri, a0, m)}${arcPath(cx, cy, ro, ri, m, a0 + Math.PI * 2)}`; }
  const large = span > Math.PI ? 1 : 0;
  const o0 = polar(cx, cy, ro, a0); const o1 = polar(cx, cy, ro, a1);
  if (ri <= 0) return `M${cx},${cy}L${o0.x.toFixed(2)},${o0.y.toFixed(2)}A${ro},${ro} 0 ${large} 1 ${o1.x.toFixed(2)},${o1.y.toFixed(2)}Z`;
  const i1 = polar(cx, cy, ri, a1); const i0 = polar(cx, cy, ri, a0);
  return `M${o0.x.toFixed(2)},${o0.y.toFixed(2)}A${ro},${ro} 0 ${large} 1 ${o1.x.toFixed(2)},${o1.y.toFixed(2)}L${i1.x.toFixed(2)},${i1.y.toFixed(2)}A${ri},${ri} 0 ${large} 0 ${i0.x.toFixed(2)},${i0.y.toFixed(2)}Z`;
}
/** Slices for a donut: [{ value, start, end, share }] in radians; non-positive values get no slice. */
export function donutSlices(values, gap = 0.02) {
  const total = values.reduce((s, v) => s + (v > 0 ? v : 0), 0);
  let a = 0;
  return values.map((v) => {
    if (!(v > 0) || total === 0) return { value: v, start: a, end: a, share: 0 };
    const span = (v / total) * Math.PI * 2; const start = a; a += span;
    const g = values.filter((x) => x > 0).length > 1 ? Math.min(gap, span / 3) : 0;
    return { value: v, start: start + g / 2, end: a - g / 2, share: v / total };
  });
}

/** Funnel geometry: each stage is a centred bar whose width is value/max of the first stage; conversion = value / previous value. */
export function funnelStages(stages) {
  const max = Math.max(0, ...stages.map((s) => s.value)) || 1;
  return stages.map((s, i) => ({ ...s, ratio: s.value / max, conversion: i === 0 || !stages[i - 1].value ? null : s.value / stages[i - 1].value }));
}

/** Interpolates a sequential colour ramp (array of CSS colours) -> index for v within [lo,hi]. */
export function rampIndex(v, lo, hi, steps) {
  if (!Number.isFinite(v) || hi <= lo) return 0;
  return clamp(Math.floor(((v - lo) / (hi - lo)) * steps), 0, steps - 1);
}

/** Gauge value to angle in a 180 degree arc, -PI/2 (left) .. +PI/2 (right). */
export const gaugeAngle = (v, lo, hi) => -Math.PI / 2 + clamp((v - lo) / (hi - lo || 1), 0, 1) * Math.PI;

// ---------- number formatting ----------
const SYMBOL = { INR: '₹', USD: '$', EUR: '€', GBP: '£', JPY: '¥' };
export const currencySymbol = (c) => SYMBOL[c] ?? (c ? `${c} ` : '');

/** Minor units -> major units (rupees). minorUnits defaults to 2. */
export const toMajor = (minor, minorUnits = 2) => minor / 10 ** minorUnits;

/** Indian digit grouping (12,34,567.50) for a major-unit number. */
export function groupIndian(n, decimals = 0) {
  const neg = n < 0; const [i, f] = Math.abs(n).toFixed(decimals).split('.');
  const last3 = i.slice(-3); const rest = i.slice(0, -3);
  const grouped = rest ? `${rest.replace(/\B(?=(\d{2})+(?!\d))/g, ',')},${last3}` : last3;
  return `${neg ? '-' : ''}${grouped}${f ? `.${f}` : ''}`;
}

/**
 * Compact money for axes, tiles and tooltips. Minor units in, rupees out.
 * system 'indian': 1,00,000 = 1 L (lakh), 1,00,00,000 = 1 Cr (crore); 'intl': K / M / B. Default: indian for INR, intl otherwise.
 */
export function formatMoneyShort(minor, { currency = 'INR', minorUnits = 2, system, symbol = true } = {}) {
  if (minor === null || minor === undefined || !Number.isFinite(minor)) return '–';
  const v = toMajor(minor, minorUnits); const a = Math.abs(v);
  const sys = system ?? (currency === 'INR' ? 'indian' : 'intl');
  const sym = symbol ? currencySymbol(currency) : '';
  const fmt = (x, unit) => { const t = x >= 100 ? x.toFixed(0) : x >= 10 ? x.toFixed(1) : x.toFixed(2); return `${v < 0 ? '-' : ''}${sym}${t.replace(/\.?0+$/, '')}${unit ? ` ${unit}` : ''}`; };
  if (sys === 'indian') {
    if (a >= 1e7) return fmt(a / 1e7, 'Cr');
    if (a >= 1e5) return fmt(a / 1e5, 'L');
    return `${v < 0 ? '-' : ''}${sym}${groupIndian(a, 0)}`;
  }
  if (a >= 1e9) return fmt(a / 1e9, 'B');
  if (a >= 1e6) return fmt(a / 1e6, 'M');
  if (a >= 1e3) return fmt(a / 1e3, 'K');
  return `${v < 0 ? '-' : ''}${sym}${a.toFixed(0)}`;
}
/** Full precision money for tooltips and tables: ₹12,34,567.50 (Indian grouping for INR). */
export function formatMoneyFull(minor, { currency = 'INR', minorUnits = 2 } = {}) {
  if (minor === null || minor === undefined || !Number.isFinite(minor)) return '–';
  const v = toMajor(minor, minorUnits);
  const body = currency === 'INR' ? groupIndian(v, minorUnits) : new Intl.NumberFormat('en-US', { minimumFractionDigits: minorUnits, maximumFractionDigits: minorUnits }).format(v);
  return `${currencySymbol(currency)}${body}`;
}
/** Percent from basis points (6800 -> "68%") or from a ratio. */
export const formatPct = (value, { fromBp = false, decimals = 0 } = {}) => (value === null || value === undefined || !Number.isFinite(value) ? '–' : `${((fromBp ? value / 100 : value * 100)).toFixed(decimals).replace(/\.0+$/, '')}%`);
/** Plain count with Indian grouping. */
export const formatCount = (n) => (n === null || n === undefined || !Number.isFinite(n) ? '–' : groupIndian(n, 0));

/** Axis tick label for the chosen value kind. kind: 'money' (values are minor units) | 'count' | 'pct'. */
export function tickLabel(v, kind, opts) {
  if (kind === 'money') return formatMoneyShort(v, { ...opts, symbol: false });
  if (kind === 'pct') return `${v}%`;
  return formatCount(v);
}
/** Full value label for the chosen kind. */
export function valueLabel(v, kind, opts) {
  if (kind === 'money') return formatMoneyFull(v, opts);
  if (kind === 'pct') return `${v}%`;
  return formatCount(v);
}
