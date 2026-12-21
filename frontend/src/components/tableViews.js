// PLATFORM-100: saved views of a table (sort, filters, hidden columns, page size), per screen and table. Pure helpers; stored as VIEW settings.
const SIZES = 500;
/** The key under which the views of one table on one screen are stored. */
export const screenKey = (hash, label) => `table:${String(hash ?? '').replace(/^#/, '').split('?')[0] || '/'}:${label ?? ''}`;

export function snapshot(screen, { sort, filters, hidden, size }) {
  const f = {};
  for (const [k, v] of Object.entries(filters ?? {})) if (v) f[k] = String(v);
  return { screen, kind: 'table', sort: sort ? { key: sort.key, dir: sort.dir } : null, filters: f, hidden: [...(hidden ?? [])].sort(), size: Number(size) || 25 };
}

/** Applies a stored view to the columns that exist now: unknown columns are ignored, at least one column stays visible. */
export function restore(data, columns) {
  const keys = new Set(columns.map((c) => c.key));
  const filters = {};
  for (const [k, v] of Object.entries(data?.filters ?? {})) if (keys.has(k) && v) filters[k] = String(v);
  let hidden = new Set((data?.hidden ?? []).filter((k) => keys.has(k)));
  if (hidden.size >= keys.size) hidden = new Set();
  const sort = data?.sort && keys.has(data.sort.key) && (data.sort.dir === 'asc' || data.sort.dir === 'desc') ? { key: data.sort.key, dir: data.sort.dir } : null;
  const size = Number.isInteger(data?.size) && data.size > 0 && data.size <= SIZES ? data.size : null;
  return { sort, filters, hidden, size };
}

export const viewsFor = (list, screen) => (list ?? []).filter((v) => v.data?.kind === 'table' && v.data?.screen === screen);
