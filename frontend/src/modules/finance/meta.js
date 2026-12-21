// Small UI-side constants and a pre-flight check. The server remains the authority on every rule.
import { parseAmount } from './money.js';

export const TYPE_LABELS = { ASSET: 'Asset', LIABILITY: 'Liability', EQUITY: 'Equity', INCOME: 'Income', EXPENSE: 'Expense' };
export const accountTypeOf = (code) => ({ 1: 'ASSET', 2: 'LIABILITY', 3: 'EQUITY', 4: 'INCOME', 5: 'EXPENSE' })[String(code)[0]];
export const normalSide = (type) => (type === 'ASSET' || type === 'EXPENSE' ? 'D' : 'C');

export const SCOPES = {
  ALL: 'Both ledgers (Ind AS and US GAAP)',
  IND_AS: 'Ind AS ledger only',
  US_GAAP: 'US GAAP ledger only',
};

export const ENTRY_TYPES = {
  STANDARD: { label: 'Journal voucher' },
  ADJUSTING: { label: 'Adjusting entry' },
  OPENING: { label: 'Opening balance' },
  MIGRATION: { label: 'Data migration' },
  REVERSAL: { label: 'Reversal' },
};

// Draft lines carry parsed integer minor units (NaN when the text is not a valid amount). `minorUnits` maps a currency code to its
// number of decimals (from the currency master); a line without currency is in the company's local currency (2 decimals assumed).
export function toDraft(form, minorUnits = {}) {
  return {
    ...form,
    lines: form.lines.map((l) => {
      const mu = l.currency ? (minorUnits[l.currency] ?? 2) : (minorUnits[form.localCurrency] ?? 2);
      return { account: l.account, debit: parseAmount(l.debit, mu), credit: parseAmount(l.credit, mu), memo: l.memo, currency: l.currency || null };
    }),
  };
}

// Mirrors the server's checks so the Post button can be disabled with helpful hints.
export function draftProblems(draft, accounts, periods) {
  const errors = [];
  const byCode = new Map(accounts.map((a) => [a.code, a]));
  const period = periods.find((p) => p.id === (draft.date || '').slice(0, 7));
  if (!/^\d{4}-\d{2}-\d{2}$/.test(draft.date || '')) errors.push('Posting date is missing or invalid.');
  else if (!period) errors.push(`No fiscal period exists for ${draft.date.slice(0, 7)}. Add the fiscal year first.`);
  else if (period.status !== 'OPEN') errors.push(`Fiscal period ${period.id} is closed.`);
  if (!String(draft.narration || '').trim()) errors.push('Narration is required.');
  if (draft.lines.length < 2) errors.push('An entry needs at least two lines.');

  let dr = 0;
  let cr = 0;
  let ok = true;
  draft.lines.forEach((l, i) => {
    const n = i + 1;
    const a = byCode.get(l.account);
    if (!a) errors.push(`Line ${n}: select an account.`);
    else if (a.group) errors.push(`Line ${n}: ${a.code} is a group account.`);
    else if (!a.active) errors.push(`Line ${n}: account ${a.code} is inactive.`);
    if (Number.isNaN(l.debit) || Number.isNaN(l.credit)) { errors.push(`Line ${n}: enter a valid amount (up to 2 decimals).`); ok = false; }
    else if (l.debit > 0 && l.credit > 0) errors.push(`Line ${n}: a line cannot carry both a debit and a credit.`);
    else if (l.debit === 0 && l.credit === 0) errors.push(`Line ${n}: amount is zero.`);
    else { dr += l.debit; cr += l.credit; }
  });
  // Lines in different currencies are balanced by the server after conversion (with a one-minor-unit rounding allowance).
  const mixed = new Set(draft.lines.map((l) => l.currency || '')).size > 1;
  if (ok && draft.lines.length >= 2 && dr !== cr && !mixed) errors.push('Debits and credits are not equal.');
  return errors;
}
