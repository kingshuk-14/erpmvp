// Code 128 (subset B) encoder for the traveller and the shop-floor terminal (wave 9b). Own code, no dependency (licence policy).
// A keyboard-wedge scanner reads the bars and types the text, so the terminal needs nothing but a focused input.
// Verified by unit tests (pattern table, check digit, round trip); NOT verified with a physical scanner (A-505).

/** Bar/space widths (modules) of the 107 symbols; each of 0..105 is 6 elements adding up to 11 modules; 106 is the 7-element stop pattern (13 modules). */
export const PATTERNS = [
  '212222', '222122', '222221', '121223', '121322', '131222', '122213', '122312', '132212', '221213',
  '221312', '231212', '112232', '122132', '122231', '113222', '123122', '123221', '223211', '221132',
  '221231', '213212', '223112', '312131', '311222', '321122', '321221', '312212', '322112', '322211',
  '212123', '212321', '232121', '111323', '131123', '131321', '112313', '132113', '132311', '211313',
  '231113', '231311', '112133', '112331', '132131', '113123', '113321', '133121', '313121', '211331',
  '231131', '213113', '213311', '213131', '311123', '311321', '331121', '312113', '312311', '332111',
  '314111', '221411', '431111', '111224', '111422', '121124', '121421', '141122', '141221', '112214',
  '112412', '122114', '122411', '142112', '142211', '241211', '221114', '413111', '241112', '134111',
  '111242', '121142', '121241', '114212', '124112', '124211', '411212', '421112', '421211', '212141',
  '214121', '412121', '111143', '111341', '131141', '114113', '114311', '411113', '411311', '113141',
  '114131', '311141', '411131', '211412', '211214', '211232', '2331112',
];
const START_B = 104, STOP = 106;

/** Symbol values of the text: start B, one value per character (ASCII 32..126), check symbol, stop. */
export function symbols(text) {
  const s = String(text ?? '');
  if (s.length === 0) throw new Error('Nothing to encode.');
  const values = [START_B];
  for (const ch of s) {
    const c = ch.charCodeAt(0);
    if (c < 32 || c > 126) throw new Error(`Character '${ch}' cannot be printed in Code 128 B.`);
    values.push(c - 32);
  }
  let sum = START_B;
  for (let i = 1; i < values.length; i++) sum += i * values[i];
  values.push(sum % 103);
  values.push(STOP);
  return values;
}

/** Inverse of {@link symbols}: the text behind the values, after checking start, check symbol and stop. Used by the tests as a round trip. */
export function decode(values) {
  if (values[0] !== START_B || values[values.length - 1] !== STOP) throw new Error('Not a Code 128 B symbol sequence.');
  const body = values.slice(1, -2);
  let sum = START_B;
  body.forEach((v, i) => { sum += (i + 1) * v; });
  if (sum % 103 !== values[values.length - 2]) throw new Error('Check symbol does not match.');
  return body.map((v) => String.fromCharCode(v + 32)).join('');
}

/** Bars to draw: [{ x, w }] in modules, quiet zones of 10 modules on both sides, and the total width in modules. */
export function bars(text) {
  const out = [];
  let x = 10;
  for (const v of symbols(text)) {
    const p = PATTERNS[v];
    for (let i = 0; i < p.length; i++) {
      const w = Number(p[i]);
      if (i % 2 === 0) out.push({ x, w });
      x += w;
    }
  }
  return { bars: out, width: x + 10 };
}
