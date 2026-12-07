// Client-side GS1 element-string reader for the scan screens, so a phone can show and queue what it scanned while offline. It mirrors the server parser
// (wm.internal.service.Gs1): the server remains the authority and re-parses every barcode. Supported AIs: 00 01 02 10 11 13 15 17 20 21 30 37 240 241 400 410 414 310n.
const FIXED = { '00': 18, '01': 14, '02': 14, '11': 6, '13': 6, '15': 6, '17': 6, '20': 2, 410: 13, 414: 13, 3100: 6, 3101: 6, 3102: 6, 3103: 6, 3104: 6, 3105: 6 };
const VARIABLE = { 10: 20, 21: 20, 30: 8, 37: 8, 240: 30, 241: 30, 400: 30 };
export const GS = '\u001d';

export function checkDigit(data) {
  let sum = 0;
  for (let i = 0; i < data.length; i++) sum += Number(data[data.length - 1 - i]) * (i % 2 === 0 ? 3 : 1);
  return (10 - (sum % 10)) % 10;
}
export const checkOk = (d) => /^\d{2,}$/.test(d) && checkDigit(d.slice(0, -1)) === Number(d.slice(-1));

export function parseGs1(input) {
  let s = (input ?? '').trim();
  const out = { ok: false, ais: {}, errors: [], gtin14: null, count: 0, serial: null, batch: null, code: null };
  if (!s) { out.errors.push('Empty barcode.'); return out; }
  if (/^\][A-Za-z][0-9A-Za-z]/.test(s)) s = s.slice(3);
  const ais = out.ais;
  if (s.startsWith('(')) {
    const re = /\((\d{2,4})\)([^(]*)/g;
    let m;
    while ((m = re.exec(s)) !== null) { if (!(m[1] in FIXED) && !(m[1] in VARIABLE)) out.errors.push(`AI ${m[1]} is not supported.`); ais[m[1]] = m[2]; }
  } else if (/^(01|00)\d/.test(s) && (s.length > 14 || s.includes(GS))) {
    let i = 0;
    while (i < s.length) {
      if (s[i] === GS) { i++; continue; }
      let ai = null;
      for (let len = 2; len <= 4 && i + len <= s.length; len++) { const c = s.slice(i, i + len); if (c in FIXED || c in VARIABLE) { ai = c; break; } }
      if (!ai) { out.errors.push(`Unknown AI at ${i}.`); break; }
      i += ai.length;
      const end = ai in FIXED ? i + FIXED[ai] : (s.indexOf(GS, i) < 0 ? s.length : s.indexOf(GS, i));
      if (end > s.length) { out.errors.push(`AI ${ai} is too short.`); break; }
      ais[ai] = s.slice(i, end); i = end;
    }
  } else if (/^(\d{8}|\d{12,14})$/.test(s)) {
    if (!checkOk(s)) out.errors.push(`Check digit of ${s} is wrong.`); else ais['01'] = s.padStart(14, '0');
  } else { out.code = s; return { ...out, ok: true }; }
  for (const k of ['00', '01', '02']) if (ais[k] && !checkOk(ais[k])) out.errors.push(`Check digit of AI ${k} is wrong.`);
  out.gtin14 = ais['01'] ?? ais['02'] ?? null;
  out.serial = ais['21'] ?? null; out.batch = ais['10'] ?? null;
  const c = ais['37'] ?? ais['30']; out.count = c && /^\d{1,8}$/.test(c) ? Number(c) : 0;
  out.ok = out.errors.length === 0;
  return out;
}

/** A bin label is "BIN:code"; everything else is an item. */
export const isBinLabel = (s) => /^bin:/i.test((s ?? '').trim());
export const binOf = (s) => (s ?? '').trim().replace(/^bin:/i, '').toUpperCase();
