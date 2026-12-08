import { describe, expect, it } from 'vitest';
import { cellText, clampPage, compareValues, filterRows, nextSort, paginate, sortRows, toCsv } from '../tableLogic.js';

const cols = [{ key: 'name', header: 'Name' }, { key: 'amt', header: 'Amount' }, { key: 'x', header: 'Computed', accessor: (r) => r.amt * 2 }];
const rows = [{ name: 'beta', amt: 10 }, { name: 'Alpha', amt: 5 }, { name: 'item10', amt: 7 }, { name: 'item2', amt: null }];
describe('tableLogic', () => {
  it('compares numbers numerically, text naturally, empties last', () => {
    expect(compareValues(2, 10)).toBeLessThan(0); expect(compareValues('item2', 'item10')).toBeLessThan(0); expect(compareValues(null, 1)).toBeGreaterThan(0); expect(compareValues('', '')).toBe(0);
  });
  it('sorts stably in both directions', () => {
    expect(sortRows(rows, cols, { key: 'name', dir: 'asc' }).map((r) => r.name)).toEqual(['Alpha', 'beta', 'item2', 'item10']);
    expect(sortRows(rows, cols, { key: 'amt', dir: 'asc' }).map((r) => r.amt)).toEqual([5, 7, 10, null]);
    expect(sortRows(rows, cols, null)).toBe(rows); expect(sortRows(rows, cols, { key: 'zzz', dir: 'asc' })).toBe(rows);
  });
  it('uses accessors for sorting and filtering', () => {
    expect(sortRows(rows, cols, { key: 'x', dir: 'asc' })[1].name).toBe('Alpha');
    expect(cellText(cols[2], rows[0])).toBe('20');
  });
  it('filters with AND semantics, case-insensitively', () => {
    expect(filterRows(rows, cols, { name: 'ITEM' }).length).toBe(2); expect(filterRows(rows, cols, { name: 'item', amt: '7' }).length).toBe(1); expect(filterRows(rows, cols, { name: '' })).toBe(rows);
  });
  it('paginates and clamps', () => { expect(paginate([1, 2, 3, 4, 5], 2, 2)).toEqual([3, 4]); expect(clampPage(9, 5, 2)).toBe(3); expect(clampPage(0, 0, 10)).toBe(1); });
  it('cycles the sort state', () => {
    const a = nextSort(null, 'n'); const b = nextSort(a, 'n'); expect(a.dir).toBe('asc'); expect(b.dir).toBe('desc'); expect(nextSort(b, 'n')).toBeNull(); expect(nextSort(b, 'other').dir).toBe('asc');
  });
  it('exports CSV with quoting', () => { expect(toCsv([{ name: 'a,b', amt: 1 }, { name: 'say "hi"', amt: 2 }], cols.slice(0, 2))).toBe('Name,Amount\n"a,b",1\n"say ""hi""",2'); });
});
