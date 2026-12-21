/** HCM wave A1 reports: pure helpers (hours text, percentage tone, CSV download). */
export const hoursText = (milli) => {
  const m = Math.round(Number(milli ?? 0) / 1000 * 100) / 100;
  return Number.isInteger(m) ? String(m) : m.toFixed(2).replace(/0$/, '');
};

/** Utilisation tone: bench rows red, otherwise neutral. The threshold itself is configuration on the server (hcm.utilisation.bench_below_pct). */
export const utilisationTone = (row) => (row.bench ? 'red' : 'neutral');

export const probationText = (r) => (r.overdue ? `overdue by ${Math.abs(r.daysLeft)} day(s)` : r.daysLeft === 0 ? 'ends today' : `${r.daysLeft} day(s) left`);

/** Columns chosen in the ad hoc report, in the order of the server's list, as the comma separated parameter. */
export const columnParam = (all, chosen) => all.filter((c) => chosen.has(c)).join(',');

/** Monday on or before the given date (yyyy-mm-dd), as the timesheet week start. */
export const mondayOf = (iso) => {
  const d = new Date(`${iso}T00:00:00Z`);
  const back = (d.getUTCDay() + 6) % 7;
  d.setUTCDate(d.getUTCDate() - back);
  return d.toISOString().slice(0, 10);
};
