/** Helpers of the labour cost view of a project (WP-04): wording of line statuses and hour formatting. Pure, so it is unit tested. */

export const LABOUR_STATUS = {
  BOOKABLE: 'Ready to book',
  BOOKED: 'Booked',
  NO_GRADE: 'No grade stamped on the timesheet (approved before grades were required, or the employee had none)',
  NO_RATE: 'The grade has no cost rate on the work date',
  CURRENCY_MISMATCH: 'The cost rate is in another currency than the project; nothing is converted',
  NO_WBS: 'The activity does not name a leaf WBS element of the project',
  BUDGET_BLOCKED: 'Would exceed a blocking budget',
};

/** Hours from thousandths, without floating point: 7500 -> "7.5", 23500 -> "23.5", 8000 -> "8". */
export function hoursText(milli) {
  const n = Number(milli ?? 0);
  const sign = n < 0 ? '-' : '';
  const a = Math.abs(n);
  const whole = Math.trunc(a / 1000);
  const frac = String(a % 1000).padStart(3, '0').replace(/0+$/, '');
  return sign + whole + (frac ? '.' + frac : '');
}

/** True when some hours could not be costed, so the view must say so instead of showing a clean total. */
export function hasUnrated(preview) {
  return Number(preview?.unratedHoursMilli ?? 0) > 0 || (preview?.lines ?? []).some((l) => l.status === 'NO_GRADE' || l.status === 'NO_RATE');
}

/** Counts of lines per status, in a stable order, for the summary sentence. */
export function statusCounts(lines) {
  const out = {};
  for (const l of lines ?? []) out[l.status] = (out[l.status] ?? 0) + 1;
  return Object.entries(out).sort(([a], [b]) => a.localeCompare(b));
}
