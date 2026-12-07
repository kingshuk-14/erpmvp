// Offline queue for the warehouse scan screens (WM-002). Same idea as offlineQueue.js (maintenance): every scan carries a client reference the server applies once, so replaying
// after a dropped connection never moves stock twice. Separate storage keys, so the two phone apps never flush each other's entries. Each outcome is kept in a local log.
const QUEUE = 'alphavyne.scan.queue';
const CACHE = 'alphavyne.scan.cache';
const read = (st, key, fb) => { try { return JSON.parse(st.getItem(key)) ?? fb; } catch { return fb; } };

export const queue = (st = localStorage) => read(st, QUEUE, []);
export function enqueue(entry, st = localStorage) { const q = queue(st); q.push(entry); st.setItem(QUEUE, JSON.stringify(q)); return q.length; }
export const readCache = (st = localStorage) => read(st, CACHE, { sessions: [], log: {} });
export const writeCache = (c, st = localStorage) => st.setItem(CACHE, JSON.stringify(c));
export const clientRef = () => (globalThis.crypto?.randomUUID ? globalThis.crypto.randomUUID() : `ref-${Date.now()}-${Math.random().toString(36).slice(2)}`);

export function logOutcome(session, id, patch, st = localStorage) {
  const c = readCache(st);
  const l = c.log[session] ?? [];
  const i = l.findIndex((x) => x.id === id);
  if (i >= 0) l[i] = { ...l[i], ...patch }; else l.push({ id, ...patch });
  c.log[session] = l.slice(-200);
  writeCache(c, st);
}

/**
 * Sends the queued scans in order with send(entry) -> result {status, message}. A network failure (status 0 / 5xx) stops the run and keeps the rest; a result of REJECTED or a 4xx
 * refusal is recorded in the log and dropped (replaying cannot succeed). Returns { sent, rejected, remaining }.
 */
export async function flush(send, st = localStorage) {
  let sent = 0, rejected = 0;
  let q = queue(st);
  while (q.length > 0) {
    const e = q[0];
    try {
      const r = await send(e);
      if (r.status === 'REJECTED') { rejected++; logOutcome(e.session, e.id, { status: 'REJECTED', message: r.message }, st); } else { sent++; logOutcome(e.session, e.id, { status: r.status, message: r.message }, st); }
    } catch (x) {
      if (!x || x.status === 0 || x.status === undefined || x.status >= 500) break;
      rejected++; logOutcome(e.session, e.id, { status: 'REJECTED', message: x.message }, st);
    }
    q = q.slice(1);
    st.setItem(QUEUE, JSON.stringify(q));
  }
  return { sent, rejected, remaining: queue(st).length };
}
