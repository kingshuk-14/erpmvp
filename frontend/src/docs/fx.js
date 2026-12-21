// Foreign-currency facts of a sales document or receipt (WP-06): pure helpers, unit tested in docs/__tests__/fx.test.js.
import { formatMoneyFull } from '../charts/chartMath.js';

/** The rate data a document carries, or null when it is in the company currency (no docRate stored). */
export function fxFacts(doc) {
  const d = doc?.data ?? {};
  if (!d.docRate) return null;
  return {
    currency: doc.currency,
    rate: String(d.docRate),
    source: d.rateSource === 'ENTERED' ? 'typed on the document' : 'Master data > Exchange rates',
    rateDate: d.rateDate ?? null,
    localCurrency: d.localCurrency ?? 'INR',
    amountLocal: d.amountLocal ?? null,
    amount: doc.amount ?? null,
  };
}

/** Money in a given currency from minor units (two decimals), Indian grouping for INR. */
export const fxMoney = (minor, currency) => formatMoneyFull(minor, { currency });

/** Realised exchange differences recorded on the applications of a receipt: [{document, bookedLocal, settledLocal, gainLoss}], gain positive. */
export function realisedRows(doc) {
  const apps = Array.isArray(doc?.data?.applications) ? doc.data.applications : [];
  return apps.flatMap((a) => (Array.isArray(a.realisedFx) ? a.realisedFx : []));
}

export const gainLossLabel = (v) => (v > 0 ? 'Gain' : v < 0 ? 'Loss' : 'None');
