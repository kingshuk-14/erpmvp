import { describe, expect, it } from 'vitest';
import { A1_SPECS, resolve } from '../../a1/A1Reports.jsx';
import { W4_ACTIONS } from '../actions.jsx';
import { W4_ACTION_NAV, W4_KIND_NAV, W4_NAV, W4_SPECS } from '../specs.js';

describe('wave W4 report specs', () => {
  it('are registered with the generic report page and have a path and a title', () => {
    for (const [k, s] of Object.entries(W4_SPECS)) {
      expect(A1_SPECS[k]).toBe(s);
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/(pm|plm|wm)\/w4\//.test(s.path)).toBe(true);
      for (const m of s.path.matchAll(/:(\w+)/g)) expect(s.fields.map((f) => f[0])).toContain(m[1]);
    }
  });
  it('fill the path and leave blank filters out of the query', () => {
    expect(resolve(W4_SPECS['pm-cost-compare'].path, { number: 'MO-1' })).toBe('/api/pm/w4/orders/MO-1/cost-compare');
    expect(resolve(W4_SPECS['plm-explosion'].path, { material: 'M1', plant: '1010', qty: '2', on: '', multiLevel: 'true' })).toBe('/api/plm/w4/explosion?material=M1&plant=1010&qty=2&multiLevel=true');
  });
  it('every navigation entry points at a spec of its own module with a permission', () => {
    for (const [mod, rows] of Object.entries(W4_NAV)) for (const [path, label, perm, key] of rows) {
      expect(path.startsWith(`/${mod}/`)).toBe(true);
      expect(label.length).toBeGreaterThan(3);
      expect(perm).toMatch(/^[a-z]+\.w4\.[a-z]+$/);
      expect(W4_SPECS[key].path.startsWith(`/api/${mod}/w4/`)).toBe(true);
    }
  });
  it('list the new document kinds with a read permission of their module', () => {
    for (const [mod, rows] of Object.entries(W4_KIND_NAV)) for (const [path, , perm] of rows) {
      expect(path.startsWith(`/${mod}/`)).toBe(true);
      expect(perm.startsWith(`${mod}.`) && perm.endsWith('.read')).toBe(true);
    }
  });
});

describe('wave W4 action specs', () => {
  it('post to a wave 4 path, name every path segment as a field and are all reachable from the navigation', () => {
    const keys = new Set(Object.values(W4_ACTION_NAV).flat().map((r) => r[3]));
    for (const [k, s] of Object.entries(W4_ACTIONS).filter(([k]) => /^(pm|plm|wm)-/.test(k))) {
      expect(/^\/api\/(pm|plm|wm)\/w4\//.test(s.path)).toBe(true);
      for (const m of s.path.matchAll(/:(\w+)/g)) expect(s.fields.map((f) => f[0])).toContain(m[1]);
      expect(keys.has(k)).toBe(true);
    }
    expect(W4_ACTIONS['plm-bom-mass-replace'].lists).toEqual(['boms']);
  });
});
