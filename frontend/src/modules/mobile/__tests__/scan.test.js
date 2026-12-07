import { beforeEach, describe, expect, it } from 'vitest';
import { binOf, GS, isBinLabel, parseGs1 } from '../gs1.js';
import { enqueue, flush, queue, readCache } from '../scanQueue.js';

const memory = () => { const m = new Map(); return { getItem: (k) => (m.has(k) ? m.get(k) : null), setItem: (k, v) => m.set(k, v), removeItem: (k) => m.delete(k) }; };
let st;
beforeEach(() => { st = memory(); });
const entry = (id) => ({ id, session: 'SS-1', code: '4006381333931', bin: 'A1', source: 'SCANNER' });
const err = (status, message = 'x') => Object.assign(new Error(message), { status });

describe('GS1 reader (mirror of the server parser)', () => {
  it('reads bracketed and raw element strings and bare GTINs', () => {
    const a = parseGs1('(01)09501101530003(17)271231(10)AB-123(21)SN9(37)6');
    expect(a.ok).toBe(true); expect(a.gtin14).toBe('09501101530003'); expect(a.batch).toBe('AB-123'); expect(a.serial).toBe('SN9'); expect(a.count).toBe(6);
    const r = parseGs1(`]C10109501101530003` + `10LOT7${GS}21S1`);
    expect(r.ok).toBe(true); expect(r.batch).toBe('LOT7'); expect(r.serial).toBe('S1');
    expect(parseGs1('4006381333931').gtin14).toBe('04006381333931');
  });
  it('refuses a wrong check digit, an unsupported AI and an empty scan; plain text is an internal code', () => {
    expect(parseGs1('4006381333932').ok).toBe(false);
    expect(parseGs1('(01)09501101530004').ok).toBe(false);
    expect(parseGs1('(99)1').ok).toBe(false);
    expect(parseGs1('').ok).toBe(false);
    const c = parseGs1('MAT-77'); expect(c.ok).toBe(true); expect(c.code).toBe('MAT-77');
  });
  it('tells bin labels from items', () => {
    expect(isBinLabel('BIN:a1')).toBe(true); expect(binOf('bin:a1')).toBe('A1'); expect(isBinLabel('4006381333931')).toBe(false);
  });
});

describe('scan queue', () => {
  it('sends in order, records outcomes and keeps what a network failure interrupted', async () => {
    enqueue(entry('a'), st); enqueue(entry('b'), st); enqueue(entry('c'), st);
    let n = 0;
    const r = await flush(async (e) => { n += 1; if (n === 3) throw err(0, 'offline'); return { status: e.id === 'b' ? 'REJECTED' : 'APPLIED', message: 'm-' + e.id }; }, st);
    expect(r).toEqual({ sent: 1, rejected: 1, remaining: 1 });
    expect(queue(st).map((e) => e.id)).toEqual(['c']);
    const log = readCache(st).log['SS-1'];
    expect(log.find((x) => x.id === 'b')).toMatchObject({ status: 'REJECTED', message: 'm-b' });
  });
  it('drops an entry the server refuses with a 4xx and goes on', async () => {
    enqueue(entry('a'), st); enqueue(entry('b'), st);
    const r = await flush(async (e) => { if (e.id === 'a') throw err(422, 'no'); return { status: 'APPLIED', message: '' }; }, st);
    expect(r).toEqual({ sent: 1, rejected: 1, remaining: 0 });
  });
});
