// Pure logic of the command palette (Ctrl+K): scoring and filtering. Unit-tested.

/** Every whitespace-separated token must occur (case-insensitive) in the title or keywords; earlier and word-start matches rank higher. Returns -1 when it does not match. */
export function score(item, query) {
  const q = query.trim().toLowerCase();
  if (!q) return item.rank ?? 0;
  const hay = `${item.title} ${item.keywords ?? ''}`.toLowerCase();
  const title = item.title.toLowerCase();
  let total = 0;
  for (const t of q.split(/\s+/)) {
    const i = hay.indexOf(t);
    if (i < 0) return -1;
    const ti = title.indexOf(t);
    total += 100 - Math.min(i, 60) + (ti === 0 ? 40 : ti > 0 && /\W/.test(title[ti - 1]) ? 20 : 0);
  }
  return total + (item.rank ?? 0);
}

export function filterItems(items, query, limit = 40) {
  return items.map((it) => [it, score(it, query)]).filter(([, s]) => s >= 0).sort((a, b) => b[1] - a[1]).slice(0, limit).map(([it]) => it);
}

/** Groups items by `group` keeping the order of first appearance. */
export function groupItems(items) {
  const out = []; const idx = new Map();
  items.forEach((it) => { if (!idx.has(it.group)) { idx.set(it.group, out.length); out.push({ group: it.group, items: [] }); } out[idx.get(it.group)].items.push(it); });
  return out;
}

/** Index after pressing an arrow key in a list of n options (wraps). */
export const stepIndex = (i, delta, n) => (n === 0 ? 0 : (i + delta + n) % n);
