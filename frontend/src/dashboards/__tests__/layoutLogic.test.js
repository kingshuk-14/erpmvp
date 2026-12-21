import { describe, expect, it } from 'vitest';
import { applyLayout, arrange, move, pickLayout, toLayout, toggle } from '../layoutLogic.js';

const W = [{ id: 'a', title: 'A' }, { id: 'b', title: 'B' }, { id: 'c', title: 'C' }];
describe('dashboard layout', () => {
  it('keeps the original order without a layout', () => { expect(applyLayout(W, null).map((w) => w.id)).toEqual(['a', 'b', 'c']); });
  it('orders and hides, ignores unknown ids, appends new tiles', () => {
    expect(applyLayout(W, { order: ['c', 'zzz', 'a'], hidden: ['a'] }).map((w) => w.id)).toEqual(['c', 'b']);
    expect(arrange(W, { order: ['c'] }).map((e) => e.id)).toEqual(['c', 'a', 'b']);
  });
  it('never hides every tile', () => { expect(applyLayout(W, { hidden: ['a', 'b', 'c'] })).toHaveLength(3); });
  it('moves and toggles', () => {
    const e = arrange(W, null);
    expect(move(e, 'c', -1).map((x) => x.id)).toEqual(['a', 'c', 'b']);
    expect(move(e, 'a', -1)).toBe(e);
    expect(toLayout('d', toggle(move(e, 'b', 1), 'a'))).toEqual({ dashboard: 'd', order: ['a', 'c', 'b'], hidden: ['a'] });
  });
  it('prefers the person\'s own layout over a published one', () => {
    const l = [{ id: 1, shared: true, mine: false, data: { dashboard: 'x' } }, { id: 2, shared: false, mine: true, data: { dashboard: 'x' } }, { id: 3, mine: true, data: { dashboard: 'y' } }];
    expect(pickLayout(l, 'x').id).toBe(2);
    expect(pickLayout(l.slice(0, 1), 'x').id).toBe(1);
    expect(pickLayout(l, 'z')).toBeNull();
  });
});
