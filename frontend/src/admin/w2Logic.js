// Pure helpers of the gap wave 2 pages (kept out of the components so they can be unit tested).

export const GRANT_TONE = { REQUESTED: 'orange', ACTIVE: 'blue', EXPIRED: 'neutral', ENDED: 'neutral', REJECTED: 'red', REVIEWED: 'green' };
export const DELIVERY_TONE = { PENDING: 'orange', DONE: 'green', DEAD: 'red', RETRY: 'orange' };
export const INBOUND_TONE = { RECEIVED: 'orange', PROCESSED: 'green', ERROR: 'red', SET_ASIDE: 'neutral' };

/** Splits a comma or line separated text into trimmed, non-empty, unique entries. */
export function splitList(text) {
  const out = [];
  for (const part of String(text ?? '').split(/[\n,]/)) {
    const v = part.trim();
    if (v && !out.includes(v)) out.push(v);
  }
  return out;
}

/** Human size of a file. */
export function sizeText(bytes) {
  const n = Number(bytes) || 0;
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  return `${(n / 1024 / 1024).toFixed(1)} MB`;
}

/** Folder rows as a tree order with depth, from rows that carry a path like "A/B". */
export function folderTree(rows) {
  return [...(rows ?? [])].sort((a, b) => String(a.path).localeCompare(String(b.path))).map((r) => ({ ...r, depth: String(r.path).split('/').length - 1, label: String(r.path).split('/').pop() }));
}

/** Basis points as a percentage text: 11000 -> "110.0 %". */
export function bpsText(bps) {
  if (bps == null || Number.isNaN(Number(bps))) return '';
  return `${(Number(bps) / 100).toFixed(1)} %`;
}

/** Minor units as text with two decimals (the currency is shown beside it). */
export function minorText(minor) {
  const n = Number(minor);
  if (!Number.isFinite(n)) return '';
  const neg = n < 0 ? '-' : '';
  const a = Math.abs(n);
  return `${neg}${Math.floor(a / 100)}.${String(a % 100).padStart(2, '0')}`;
}

/** Offer link token from a pasted link or token. */
export function tokenOf(input) {
  const s = String(input ?? '').trim();
  const m = s.match(/offer\/([A-Za-z0-9_-]{20,100})/);
  return m ? m[1] : /^[A-Za-z0-9_-]{20,100}$/.test(s) ? s : '';
}
