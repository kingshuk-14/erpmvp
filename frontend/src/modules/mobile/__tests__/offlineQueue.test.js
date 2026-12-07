import { beforeEach, describe, expect, it } from 'vitest';
import { applyLocal, enqueue, flush, queue } from '../offlineQueue.js';

const memory = () => { const m = new Map(); return { getItem: (k) => (m.has(k) ? m.get(k) : null), setItem: (k, v) => m.set(k, v), removeItem: (k) => m.delete(k) }; };
let st;
beforeEach(() => { st = memory(); });
const entry = (id, action = 'tick', params = {}) => ({ id, number: 'MO-1', action, params: { ...params, clientRef: id } });
const err = (status, message = 'x') => Object.assign(new Error(message), { status });

describe('offline queue', () => {
  it('keeps entries in order and persists them', () => {
    enqueue(entry('a'), st); enqueue(entry('b'), st);
    expect(queue(st).map((e) => e.id)).toEqual(['a', 'b']);
  });
  it('sends everything in order when online', async () => {
    enqueue(entry('a'), st); enqueue(entry('b'), st);
    const seen = [];
    const r = await flush(async (e) => { seen.push(e.id); }, st);
    expect(seen).toEqual(['a', 'b']);
    expect(r.remaining).toBe(0);
  });
  it('stops at a network failure and keeps the rest for the next try', async () => {
    enqueue(entry('a'), st); enqueue(entry('b'), st); enqueue(entry('c'), st);
    let n = 0;
    const r = await flush(async () => { n += 1; if (n === 2) throw err(0, 'offline'); }, st);
    expect(r.sent.map((e) => e.id)).toEqual(['a']);
    expect(r.remaining).toBe(2);
    expect(queue(st).map((e) => e.id)).toEqual(['b', 'c']);
  });
  it('drops an entry the server refuses and reports it, then carries on', async () => {
    enqueue(entry('a'), st); enqueue(entry('b'), st);
    const r = await flush(async (e) => { if (e.id === 'a') throw err(422, 'Order is COMPLETED'); }, st);
    expect(r.rejected).toHaveLength(1);
    expect(r.rejected[0].message).toBe('Order is COMPLETED');
    expect(r.sent.map((e) => e.id)).toEqual(['b']);
    expect(r.remaining).toBe(0);
  });
  it('does not drop an entry on a server error (5xx): it stays queued', async () => {
    enqueue(entry('a'), st);
    const r = await flush(async () => { throw err(503); }, st);
    expect(r.remaining).toBe(1);
  });
});

describe('applyLocal', () => {
  const order = { status: 'RELEASED', data: { checklistItems: [{ no: 1, text: 'A', done: false }, { no: 2, text: 'B', done: false }], labourMinutesMilli: 0 } };
  it('ticks a step, adds labour and completes on the local copy without touching the original', () => {
    const t = applyLocal(order, entry('1', 'tick', { item: 2, done: 'YES' }));
    expect(t.data.checklistItems[1].done).toBe(true);
    expect(order.data.checklistItems[1].done).toBe(false);
    expect(applyLocal(t, entry('2', 'confirm_labour', { minutes: 30 })).data.labourMinutesMilli).toBe(30000);
    expect(applyLocal(t, entry('3', 'complete', { findings: 'ok' })).status).toBe('COMPLETED');
  });
});
