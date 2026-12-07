// Pure helpers for the permission matrix (unit-tested).

/** Groups permission views ({code,module,object,action}) by module then object, sorted. */
export function groupPermissions(perms) {
  const byModule = new Map();
  for (const p of [...perms].sort((a, b) => a.code.localeCompare(b.code))) {
    if (!byModule.has(p.module)) byModule.set(p.module, []);
    byModule.get(p.module).push(p);
  }
  return [...byModule].map(([module, items]) => ({ module, items }));
}

/** Effective permission set of a role after unsaved edits: edits is {code: true|false}. */
export function effective(role, edits = {}) {
  const set = new Set(role.permissions);
  for (const [code, on] of Object.entries(edits)) { if (on) set.add(code); else set.delete(code); }
  return set;
}

/** Applies one toggle to an edits map, dropping the entry when it equals the saved state (so "dirty" is exact). */
export function toggle(role, edits, code) {
  const next = { ...edits };
  const wanted = !effective(role, edits).has(code);
  if (wanted === role.permissions.includes(code)) delete next[code]; else next[code] = wanted;
  return next;
}

export const isDirty = (edits) => Object.keys(edits).length > 0;
export const toList = (role, edits) => [...effective(role, edits)].sort();

/** "A, b ,c" -> ['A','b','c']; '*' stays '*'. */
export const parseList = (s) => [...new Set(String(s ?? '').split(',').map((x) => x.trim()).filter(Boolean))];
