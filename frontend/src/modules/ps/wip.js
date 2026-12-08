/** Helpers of the unbilled revenue / WIP page (WP-07). Pure, so they are unit tested. */

/** First and last day of the month before `now` (the usual period end close), as YYYY-MM-DD. */
export function lastMonth(now = new Date()) {
  const y = now.getUTCFullYear(), m = now.getUTCMonth();
  const first = new Date(Date.UTC(y, m - 1, 1)), last = new Date(Date.UTC(y, m, 0));
  const f = (d) => d.toISOString().slice(0, 10);
  return { from: f(first), to: f(last) };
}

/** The sentence that explains the variance line of a project, or null when there is nothing to explain. */
export function varianceText(rec) {
  const v = Number(rec?.variance ?? 0), c = Number(rec?.billingControlVariance ?? 0);
  const out = [];
  if (v !== 0) out.push(`Billed in excess of the work done: ${Number(rec.billedInExcess)} (minor units). It is not netted against other projects or periods.`);
  if (c !== 0) out.push(`Project invoices in Sales differ from the billing plan by ${c} (minor units): find the difference before posting the journal.`);
  return out.length ? out.join(' ') : null;
}

/** True when the reconciliation of the project closes: billed before + in period + unbilled = revenue recognised to date. */
export function reconciles(rec) {
  return Number(rec.billedBeforePeriod) + Number(rec.billedInPeriod) + Number(rec.unbilledAtPeriodEnd) === Number(rec.revenueRecognisedToDate);
}
