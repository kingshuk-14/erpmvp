import { describe, expect, it } from 'vitest';
import { restore, screenKey, snapshot, viewsFor } from '../tableViews.js';

const COLS = [{ key: 'a' }, { key: 'b' }, { key: 'c' }];
describe('saved table views', () => {
  it('keys a table by screen and label, without the query', () => {
    expect(screenKey('#/admin/audit?x=1', 'Audit events')).toBe('table:/admin/audit:Audit events');
    expect(screenKey('', 'T')).toBe('table:/:T');
  });
  it('snapshots only what is set', () => {
    expect(snapshot('s', { sort: { key: 'a', dir: 'asc', extra: 1 }, filters: { a: 'x', b: '' }, hidden: new Set(['c', 'b']), size: 50 }))
      .toEqual({ screen: 's', kind: 'table', sort: { key: 'a', dir: 'asc' }, filters: { a: 'x' }, hidden: ['b', 'c'], size: 50 });
  });
  it('restores against the columns that exist now', () => {
    const r = restore({ sort: { key: 'gone', dir: 'asc' }, filters: { a: 'q', gone: 'z' }, hidden: ['b', 'gone'], size: 50 }, COLS);
    expect(r).toEqual({ sort: null, filters: { a: 'q' }, hidden: new Set(['b']), size: 50 });
  });
  it('never hides every column and rejects a bad size or direction', () => {
    expect(restore({ hidden: ['a', 'b', 'c'], size: -4, sort: { key: 'a', dir: 'up' } }, COLS)).toEqual({ sort: null, filters: {}, hidden: new Set(), size: null });
  });
  it('lists the views of one table', () => {
    const l = [{ id: 1, data: { kind: 'table', screen: 's' } }, { id: 2, data: { screen: 's' } }, { id: 3, data: { kind: 'table', screen: 't' } }];
    expect(viewsFor(l, 's').map((v) => v.id)).toEqual([1]);
    expect(viewsFor(null, 's')).toEqual([]);
  });
});
