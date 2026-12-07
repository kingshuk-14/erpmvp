// Offline queue for the mobile maintenance screens (PM-009). Entries are state changes made on a phone (tick a checklist step, confirm labour, sign off, complete);
// each carries a client reference the server applies once, so replaying an entry after a dropped connection can never double-book labour.
const QUEUE = 'alphavyne.mobile.queue';
const CACHE = 'alphavyne.mobile.cache';

const read = (storage, key, fallback) => { try { return JSON.parse(storage.getItem(key)) ?? fallback; } catch { return fallback; } };

export const queue = (storage = localStorage) => read(storage, QUEUE, []);
const saveQueue = (q, storage) => storage.setItem(QUEUE, JSON.stringify(q));

export function enqueue(entry, storage = localStorage) {
  const q = queue(storage);
  q.push(entry);
  saveQueue(q, storage);
  return q.length;
}

export const clientRef = () => (globalThis.crypto?.randomUUID ? globalThis.crypto.randomUUID() : `ref-${Date.now()}-${Math.random().toString(36).slice(2)}`);

/**
 * Sends the queued entries in order. A network failure (status 0) stops the run and keeps the rest; a refusal by the server (4xx) drops that entry and reports it,
 * because replaying it cannot succeed. Returns { sent, rejected: [{entry, message}], remaining }.
 */
export async function flush(send, storage = localStorage) {
  const sent = [], rejected = [];
  let q = queue(storage);
  while (q.length > 0) {
    const entry = q[0];
    try {
      await send(entry);
      sent.push(entry);
    } catch (e) {
      if (!e || e.status === 0 || e.status === undefined || e.status >= 500) break;
      rejected.push({ entry, message: e.message });
    }
    q = q.slice(1);
    saveQueue(q, storage);
  }
  return { sent, rejected, remaining: queue(storage).length };
}

export const readCache = (storage = localStorage) => read(storage, CACHE, { orders: {}, list: [] });
export const writeCache = (c, storage = localStorage) => storage.setItem(CACHE, JSON.stringify(c));

/** Applies an entry to a locally cached order so the phone shows its own change before the server has it. */
export function applyLocal(order, entry) {
  const o = JSON.parse(JSON.stringify(order));
  const p = entry.params;
  if (entry.action === 'tick') (o.data.checklistItems ?? []).forEach((i) => { if (Number(i.no) === Number(p.item)) { i.done = p.done === 'YES'; if (p.note) i.note = p.note; } });
  if (entry.action === 'confirm_labour') o.data.labourMinutesMilli = (o.data.labourMinutesMilli ?? 0) + Math.round(Number(p.minutes) * 1000);
  if (entry.action === 'sign_off') o.data.signOff = { name: p.name, at: new Date().toISOString(), local: true };
  if (entry.action === 'complete') { o.status = 'COMPLETED'; o.data.findings = p.findings; }
  return o;
}
