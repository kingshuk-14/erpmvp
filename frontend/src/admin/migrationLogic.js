// Pure helpers of the data-migration page (kept out of the component so they can be unit-tested without a browser).

/** Header row of a CSV text: handles a BOM, quotes, and comma or semicolon separators (the server detects the same way). */
export function csvHeaders(text) {
  const t = (text ?? '').replace(/^﻿/, '');
  const first = t.split(/\r?\n/).find((l) => l.trim() !== '') ?? '';
  const delim = (first.match(/;/g) ?? []).length > (first.match(/,/g) ?? []).length ? ';' : ',';
  const out = [];
  let cur = '', q = false;
  for (let i = 0; i < first.length; i++) {
    const c = first[i];
    if (q) { if (c === '"') { if (first[i + 1] === '"') { cur += '"'; i++; } else q = false; } else cur += c; }
    else if (c === '"') q = true;
    else if (c === delim) { out.push(cur.trim()); cur = ''; }
    else cur += c;
  }
  if (first) out.push(cur.trim());
  return out;
}

const norm = (s) => String(s ?? '').toLowerCase().replace(/[^a-z0-9]/g, '');

/** Suggested mapping: for every importer column the file header with the same normalised name or label ('' = not mapped). */
export function autoMap(columns, headers) {
  const byNorm = new Map();
  headers.forEach((h) => { if (!byNorm.has(norm(h))) byNorm.set(norm(h), h); });
  const m = {};
  for (const c of columns) m[c.name] = byNorm.get(norm(c.name)) ?? byNorm.get(norm(c.label)) ?? '';
  return m;
}

/** Only the explicit choices go to the server; unmapped optional columns are simply left out. */
export function mappingBody(mapping) {
  const out = {};
  for (const [k, v] of Object.entries(mapping)) if (v) out[k] = v;
  return out;
}

/** Required importer columns that have no file column yet. */
export function missingRequired(columns, mapping) {
  return columns.filter((c) => c.required && !mapping[c.name]).map((c) => c.label || c.name);
}

/** What can be done with a batch in this status. */
export function batchActions(batch, importer) {
  const s = batch?.status;
  return {
    canCommit: (s === 'READY' || s === 'PARTIAL' || s === 'COMMITTING') && batch.invalid === 0 && batch.valid > 0,
    canRevalidate: s === 'STAGED' || s === 'READY',
    canDiscard: s === 'STAGED' || s === 'READY',
    canRollback: (s === 'COMMITTED' || s === 'PARTIAL') && !!importer && importer.rollback !== 'NONE',
    rollbackBlocked: (s === 'COMMITTED' || s === 'PARTIAL') && !!importer && importer.rollback === 'NONE',
  };
}

export const STATUS_TONE = { STAGED: 'amber', READY: 'blue', COMMITTING: 'amber', COMMITTED: 'green', PARTIAL: 'amber', ROLLED_BACK: 'gray', DISCARDED: 'gray' };

/** One-line summary of a batch's counts. */
export function countsLine(b) {
  const parts = [`${b.total} rows`, `${b.valid} valid`, `${b.invalid} invalid`];
  if (b.duplicate) parts.push(`${b.duplicate} already imported`);
  if (b.committed) parts.push(`${b.committed} committed`);
  return parts.join(' · ');
}

/** Importers grouped by module in load order, for the picker. */
export function groupImporters(list) {
  const out = new Map();
  [...list].sort((a, b) => a.order - b.order || a.code.localeCompare(b.code)).forEach((i) => { if (!out.has(i.module)) out.set(i.module, []); out.get(i.module).push(i); });
  return [...out.entries()];
}

/** Starts a browser download of text (a template, the error report or the result file). */
export function download(filename, text) {
  const url = URL.createObjectURL(new Blob([text], { type: 'text/csv;charset=utf-8' }));
  const a = document.createElement('a');
  a.href = url; a.download = filename; document.body.appendChild(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
