// PLATFORM-103: a person's arrangement of one dashboard (which tiles are shown and in which order). Pure helpers; the arrangement is stored as a LAYOUT setting.
/** Entries { id, title, hidden } in the order of the layout; tiles not named by the layout follow in their original order, ids no longer on the dashboard are ignored. */
export function arrange(widgets, layout) {
  const order = Array.isArray(layout?.order) ? layout.order : [];
  const hidden = new Set(Array.isArray(layout?.hidden) ? layout.hidden : []);
  const byId = new Map(widgets.map((w) => [w.id, w]));
  const seen = new Set();
  const out = [];
  for (const id of order) if (byId.has(id) && !seen.has(id)) { seen.add(id); out.push(byId.get(id)); }
  for (const w of widgets) if (!seen.has(w.id)) out.push(w);
  return out.map((w) => ({ id: w.id, title: w.title ?? w.id, hidden: hidden.has(w.id) }));
}
/** The widgets to draw: in layout order, without the hidden ones. A layout can never hide every tile (the page would look broken); then all show. */
export function applyLayout(widgets, layout) {
  const entries = arrange(widgets, layout);
  const shown = entries.filter((e) => !e.hidden);
  const ids = (shown.length ? shown : entries).map((e) => e.id);
  const byId = new Map(widgets.map((w) => [w.id, w]));
  return ids.map((id) => byId.get(id));
}
export function move(entries, id, delta) {
  const i = entries.findIndex((e) => e.id === id), j = i + delta;
  if (i < 0 || j < 0 || j >= entries.length) return entries;
  const next = entries.slice();
  [next[i], next[j]] = [next[j], next[i]];
  return next;
}
export const toggle = (entries, id) => entries.map((e) => (e.id === id ? { ...e, hidden: !e.hidden } : e));
export const toLayout = (dashboard, entries) => ({ dashboard, order: entries.map((e) => e.id), hidden: entries.filter((e) => e.hidden).map((e) => e.id) });
/** Which stored layout applies: the person's own, else a published one. */
export function pickLayout(list, dashboard) {
  const mine = (list ?? []).filter((v) => v.data?.dashboard === dashboard);
  return mine.find((v) => v.mine) ?? mine.find((v) => v.shared) ?? null;
}
