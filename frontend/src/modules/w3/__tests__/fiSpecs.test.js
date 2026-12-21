import { describe, expect, it } from 'vitest';
import { A1_SPECS, resolve } from '../../a1/A1Reports.jsx';
import { W3_FI_SPECS, W3_FI_NAV } from '../fiSpecs.js';
import { W3_FI_ACTIONS, W3_FI_ACTION_NAV } from '../fiActions.jsx';

describe('gap wave 3 Finance pages', () => {
  it('report specs are registered with the generic report page and point at the w3 endpoints', () => {
    for (const [k, s] of Object.entries(W3_FI_SPECS)) {
      expect(A1_SPECS[k]).toBe(s);
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/finance\/(w3\/|consolidation\/)/.test(s.path)).toBe(true);
      expect(Array.isArray(s.fields)).toBe(true);
    }
  });
  it('every menu entry has a spec and a permission code of the right shape', () => {
    for (const [path, key, label, perm] of W3_FI_NAV) {
      expect(W3_FI_SPECS[key]).toBeTruthy();
      expect(path.startsWith('/finance/w3/')).toBe(true);
      expect(label.length).toBeGreaterThan(3);
      expect(/^[a-z_]+\.[a-z_]+\.[a-z_]+$/.test(perm)).toBe(true);
    }
    for (const [path, key, , perm] of W3_FI_ACTION_NAV) {
      expect(W3_FI_ACTIONS[key]).toBeTruthy();
      expect(path.startsWith('/finance/w3/')).toBe(true);
      expect(/^[a-z_]+\.[a-z_]+\.[a-z_]+$/.test(perm)).toBe(true);
    }
  });
  it('actions are POST forms on w3 endpoints; paths are unique', () => {
    for (const s of Object.values(W3_FI_ACTIONS)) expect(s.path.startsWith('/api/finance/w3/')).toBe(true);
    const paths = [...W3_FI_NAV, ...W3_FI_ACTION_NAV].map((n) => n[0]);
    expect(new Set(paths).size).toBe(paths.length);
  });
  it('take path segments from the filter form', () => {
    expect(resolve(W3_FI_SPECS['fi3-consolidation-ext'].path, { run: 'CR-1' })).toBe('/api/finance/consolidation/CR-1/extended');
  });
});
