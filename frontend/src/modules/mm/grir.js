/** Helpers of the GR/IR balance page (WP-05). Pure, so they are unit tested. */

export const BUCKET_LABELS = ['0-30 days', '31-60 days', '61-90 days', 'over 90 days'];

/** The last day of the month before `now`, as YYYY-MM-DD (the usual close date). */
export function lastMonthEnd(now = new Date()) {
  return new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), 0)).toISOString().slice(0, 10);
}

/** True when the buckets of the report add up to its total (the page shows a warning otherwise). */
export function bucketsAdd(r) {
  return Number(r.b0) + Number(r.b1) + Number(r.b2) + Number(r.b3) === Number(r.total);
}

/** The share of the balance older than 90 days, in whole percent (0 when there is no balance). */
export function overdueShare(r) {
  const t = Number(r.total);
  return t > 0 ? Math.round((Number(r.b3) * 100) / t) : 0;
}
