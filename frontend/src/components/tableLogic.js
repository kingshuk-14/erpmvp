// Pure helpers behind DataTable (kept free of React so they can be unit-tested).

/** Compare two cell values: numbers numerically, everything else as case-insensitive natural text; null/undefined sort last. */
export function compareValues(a, b) {
  const an = a === null || a === undefined || a === ''; const bn = b === null || b === undefined || b === '';
  if (an || bn) return an === bn ? 0 : an ? 1 : -1;
  if (typeof a === 'number' && typeof b === 'number') return a - b;
  return String(a).localeCompare(String(b), undefined, { numeric: true, sensitivity: 'base' });
}

/** Value a column sorts/filters on: sortValue(row) > accessor(row) > row[key]. */
export const cellValue = (col, row) => (col.sortValue ? col.sortValue(row) : col.accessor ? col.accessor(row) : row[col.key]);
export const cellText = (col, row) => { const v = col.filterValue ? col.filterValue(row) : cellValue(col, row); return v === null || v === undefined ? '' : String(v); };

/** sort = { key, dir: 'asc'|'desc' } or null. Stable. */
export function sortRows(rows, columns, sort) {
  if (!sort) return rows;
  const col = columns.find((c) => c.key === sort.key);
  if (!col) return rows;
  const dir = sort.dir === 'desc' ? -1 : 1;
  return rows.map((r, i) => [r, i]).sort((x, y) => dir * compareValues(cellValue(col, x[0]), cellValue(col, y[0])) || x[1] - y[1]).map((p) => p[0]);
}

/** filters = { columnKey: text }. Case-insensitive "contains" on every filled filter (AND). */
export function filterRows(rows, columns, filters) {
  const active = Object.entries(filters).filter(([, v]) => v !== '' && v !== undefined);
  if (!active.length) return rows;
  return rows.filter((r) => active.every(([k, v]) => {
    const col = columns.find((c) => c.key === k);
    return col ? cellText(col, r).toLowerCase().includes(String(v).toLowerCase()) : true;
  }));
}

export const paginate = (rows, page, pageSize) => rows.slice((page - 1) * pageSize, page * pageSize);
export const clampPage = (page, total, pageSize) => Math.min(Math.max(1, page), Math.max(1, Math.ceil(total / pageSize)));

/** Next sort state when a header is activated: none -> asc -> desc -> none. */
export function nextSort(sort, key) {
  if (!sort || sort.key !== key) return { key, dir: 'asc' };
  return sort.dir === 'asc' ? { key, dir: 'desc' } : null;
}

/** Rows as CSV text (visible columns only; values quoted when needed). */
export function toCsv(rows, columns) {
  const esc = (v) => { const s = v === null || v === undefined ? '' : String(v); return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s; };
  return [columns.map((c) => esc(typeof c.header === 'string' ? c.header : c.key)).join(','), ...rows.map((r) => columns.map((c) => esc(cellText(c, r))).join(','))].join('\n');
}
