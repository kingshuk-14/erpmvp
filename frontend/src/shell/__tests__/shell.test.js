import { describe, expect, it } from 'vitest';
import { filterItems, groupItems, score, stepIndex } from '../commandLogic.js';
import { iconFor, moduleIcon } from '../navIcons.js';
import { buildCrumbs, matchNav } from '../navLogic.js';

const items = [
  { id: 1, title: 'Trial balance', group: 'Finance (FI)', keywords: 'ledger report' },
  { id: 2, title: 'Purchase orders', group: 'Materials (MM)' },
  { id: 3, title: 'Executive overview', group: 'Dashboards', keywords: 'kpi management' },
  { id: 4, title: 'Journal register', group: 'Finance (FI)' },
];
describe('command palette scoring', () => {
  it('requires every token', () => { expect(score(items[0], 'trial xyz')).toBe(-1); expect(score(items[0], 'trial bal')).toBeGreaterThan(0); });
  it('matches keywords and ranks word starts higher', () => {
    expect(filterItems(items, 'ledger').map((i) => i.id)).toEqual([1]);
    expect(filterItems(items, 'or')[0].id).toBe(2);
  });
  it('empty query keeps everything in input order', () => { expect(filterItems(items, '').length).toBe(4); });
  it('groups by first appearance', () => { expect(groupItems(items).map((g) => g.group)).toEqual(['Finance (FI)', 'Materials (MM)', 'Dashboards']); });
  it('wraps arrow movement', () => { expect(stepIndex(0, -1, 3)).toBe(2); expect(stepIndex(2, 1, 3)).toBe(0); expect(stepIndex(0, 1, 0)).toBe(0); });
});
describe('nav icons', () => {
  it('picks by label with a fallback', () => { expect(iconFor('Purchase orders')).toBe('cart'); expect(iconFor('Zzz')).toBe('list'); expect(moduleIcon('fi')).toBe('finance'); expect(moduleIcon('??')).toBe('grid'); });
});
describe('nav matching and breadcrumbs', () => {
  const nav = [['/finance', 'Dashboard', 'p', true], ['/finance/journal', 'Journal register', 'p', true], ['/finance/docs/payrun', 'Payment runs', 'p']];
  it('exact entries match only themselves, others by prefix', () => {
    expect(matchNav(nav, '/finance')[1]).toBe('Dashboard');
    expect(matchNav(nav, '/finance/docs/payrun/PR-1')[1]).toBe('Payment runs');
    expect(matchNav(nav, '/finance/journal/new')).toBeUndefined();
    expect(matchNav(nav, '/elsewhere')).toBeUndefined();
  });
  it('builds Home > Module > Section', () => {
    const c = buildCrumbs({ title: 'Finance', root: '/finance' }, nav, '/finance/docs/payrun/PR-1');
    expect(c.map((x) => x.label)).toEqual(['Home', 'Finance', 'Payment runs']);
    expect(c[0].to).toBe('/'); expect(c[2].to).toBeUndefined();
  });
  it('does not repeat the module name for its root page', () => {
    expect(buildCrumbs({ title: 'Finance', root: '/finance' }, nav, '/finance').map((x) => x.label)).toEqual(['Home', 'Finance', 'Dashboard']);
  });
});
