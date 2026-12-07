// All monetary values in the ledger are INTEGER minor units (paise). Never floats.

/** Text to integer minor units of a currency with `minorUnits` decimals (default 2). NaN when the text is not a valid amount. */
export function parseAmount(input, minorUnits = 2) {
  const f = 10 ** minorUnits;
  if (typeof input === 'number') {
    return Number.isFinite(input) ? Math.round(input * f) : NaN;
  }
  const s = String(input ?? '').replace(/[,\s₹]/g, '');
  if (s === '') return 0;
  const re = minorUnits === 0 ? /^\d+$/ : new RegExp(`^\\d+(\\.\\d{1,${minorUnits}})?$`);
  if (!re.test(s)) return NaN;
  const [whole, frac = ''] = s.split('.');
  return Number(whole) * f + (minorUnits === 0 ? 0 : Number(frac.padEnd(minorUnits, '0')));
}

const nf = new Intl.NumberFormat('en-IN', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});

export const formatMoney = (minor) => nf.format(minor / 100);

// Statement style: zero as a dash, negatives in parentheses.
export const formatAccounting = (minor) => {
  if (!minor) return '–';
  return minor < 0 ? `(${nf.format(-minor / 100)})` : nf.format(minor / 100);
};

/** Formats minor units of any currency (2 decimals unless the currency says otherwise). */
export const formatCurrency = (minor, minorUnits = 2) => new Intl.NumberFormat('en-IN', {
  minimumFractionDigits: minorUnits, maximumFractionDigits: minorUnits,
}).format(minor / 10 ** minorUnits);
