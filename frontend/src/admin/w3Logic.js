// Pure helpers of the wave-3 admin pages.
/** Query parameters of the audit viewer: blanks dropped. Dates stay yyyy-mm-dd; the server reads the end day as inclusive. */
export function auditParams(f) {
  const p = {};
  for (const k of ['module', 'actor', 'objectType', 'objectId', 'action']) if (String(f[k] ?? '').trim()) p[k] = String(f[k]).trim();
  if (f.from) p.from = f.from;
  if (f.to) p.to = f.to;
  if (f.limit) p.limit = f.limit;
  return p;
}
/** Rows of the security summary per day for a table: [{day, event, count}] newest day first. */
export function summaryRows(summary) {
  const out = [];
  for (const [day, m] of Object.entries(summary?.perDay ?? {})) for (const [event, count] of Object.entries(m)) out.push({ day, event, count });
  return out.sort((a, b) => (a.day < b.day ? 1 : a.day > b.day ? -1 : a.event.localeCompare(b.event)));
}
export const sumCounts = (m) => Object.values(m ?? {}).reduce((a, b) => a + Number(b), 0);
export const failedTotal = (totals) => Object.entries(totals ?? {}).filter(([k]) => k.toUpperCase().includes('FAIL')).reduce((a, [, v]) => a + Number(v), 0);
/** Link a person can open for a pre-boarding or opt-out token path returned by the API. */
export const publicLink = (origin, pathname, path) => `${origin}${pathname}#${path}`;
/** Plain-language list of the gaps of one row of the country data or master data report. */
export const gapText = (r) => (r.problems ?? r.missing ?? []).join('; ');
