// Pure helpers of the migration reconciliation page (unit-tested without a browser). Amounts are minor units; the page shows them with the currency's decimals.

/** Minor units to a plain decimal string with a thousands-free dot (the same notation the import files use). */
export function minorToText(v, minorUnits = 2) {
  const n = Number(v ?? 0);
  const neg = n < 0;
  const abs = String(Math.abs(n)).padStart(minorUnits + 1, '0');
  const t = minorUnits === 0 ? abs : `${abs.slice(0, -minorUnits)}.${abs.slice(-minorUnits)}`;
  return neg ? `-${t}` : t;
}

export const STATUS_TONE = { OPEN: 'amber', SIGNED_OFF: 'green', SUPERSEDED: 'gray' };

/** Rows of a section that are not OK, or all rows. */
export function visibleRows(rows, onlyDifferences) { return (rows ?? []).filter((r) => !onlyDifferences || r.status !== 'OK'); }

/** One line that tells the reader what the run found. */
export function summaryLine(run) {
  if (!run) return '';
  const d = run.differences;
  return d === 0 ? 'No differences: the new ledger agrees with the legacy figures.' : `${d} difference${d === 1 ? '' : 's'} to explain before sign-off (differences, unbalanced legacy file, rejected rows).`;
}

/** What the sign-off form may do for this run and user: the server enforces the same rules, this only avoids offering a button that cannot work. */
export function signOffState(run, username, can) {
  if (!run) return { canSign: false, reason: '' };
  if (run.status !== 'OPEN') return { canSign: false, reason: run.status === 'SIGNED_OFF' ? `Signed off by ${run.signedBy}.` : 'Superseded by a newer sign-off.' };
  if (!can) return { canSign: false, reason: 'Your roles do not include the controller sign-off.' };
  if (run.createdBy === username) return { canSign: false, reason: 'You ran this reconciliation; a different controller must sign it off.' };
  if (!run.hashValid) return { canSign: false, reason: 'The stored report no longer matches its hash. Run the reconciliation again.' };
  return { canSign: true, reason: '', noteRequired: run.differences > 0 };
}

export function noteOk(run, note) { return run.differences === 0 || String(note ?? '').trim().length >= 10; }
