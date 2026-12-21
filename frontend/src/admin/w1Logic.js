/** Wave 1 admin pages: pure helpers (tone of a log level, grouping of the inventory, state of a session, progress of a campaign). */
export const LEVEL_TONE = { INFO: 'neutral', WARN: 'orange', ERROR: 'red' };

export const INVENTORY_TONE = { TAGGED: 'green', UNDECIDED: 'orange', SUSPECT: 'red', STALE: 'orange' };

/** Counts of the inventory rows by status, always listing the four statuses. */
export function inventoryCounts(rows) {
  const out = { TAGGED: 0, UNDECIDED: 0, SUSPECT: 0, STALE: 0 };
  for (const r of rows ?? []) if (r.status in out) out[r.status] += 1;
  return out;
}

export const SESSION_TONE = { OPEN: 'green', REVOKED: 'red', EXPIRED: 'neutral' };

/** Percentage of a campaign's items that have a decision (0 when it has none). */
export function campaignProgress(c) {
  if (!c || !c.total) return 0;
  return Math.round(((c.confirmed + c.revoked) / c.total) * 100);
}

/** A comma/space separated list of codes to a clean upper-case array without duplicates. */
export function parseCodes(text) {
  return [...new Set(String(text ?? '').split(/[\s,;]+/).map((x) => x.trim().toUpperCase()).filter(Boolean))];
}

const SECURITY_WORDS = ['LOGIN', 'LOCK', 'PASSWORD', 'ROLE', 'SESSION', 'SOD', 'SCOPE', 'GROUP', 'RECERT', 'MFA', 'LOGOUT', 'REVOKE'];

/** True for an identity-and-access audit action that a security reviewer wants to see (sign-ins, locks, role and scope changes, sessions). */
export function isSecurityAction(action) {
  const a = String(action ?? '').toUpperCase();
  return SECURITY_WORDS.some((w) => a.includes(w));
}

/** The security-relevant events of an audit feed, newest first, at most `max`. */
export function securityEvents(feed, max = 100) {
  const rows = (feed?.events ?? []).filter((e) => isSecurityAction(e.action));
  rows.sort((a, b) => b.id - a.id);
  return rows.slice(0, max);
}
