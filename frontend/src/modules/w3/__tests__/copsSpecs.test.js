import { describe, expect, it } from 'vitest';
import { A1_SPECS, resolve } from '../../a1/A1Reports.jsx';
import { W3P_SPECS } from '../copsSpecs.js';
import { W3P_ACTIONS } from '../copsActions.jsx';

describe('wave W3 Controlling and Project report specs', () => {
  it('are registered with the generic report page and have a path and a title', () => {
    for (const [k, s] of Object.entries(W3P_SPECS)) {
      expect(A1_SPECS[k]).toBe(s);
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/(co|ps)\/w3\//.test(s.path)).toBe(true);
      for (const m of s.path.matchAll(/:(\w+)/g)) expect(s.fields.map((f) => f[0])).toContain(m[1]);
    }
  });
  it('fill the path and leave blank filters out of the query', () => {
    expect(resolve(W3P_SPECS['ps-fx-result'].path, { project: 'P-1', currency: 'USD', asOf: '' })).toBe('/api/ps/w3/projects/P-1/fx-result?currency=USD');
    expect(resolve(W3P_SPECS['co-overhead-preview'].path, { company: '1000', objectType: 'ORDER', object: '', to: '2026-11-30' })).toBe('/api/co/w3/overhead/preview?company=1000&objectType=ORDER&to=2026-11-30');
  });
});

describe('wave W3 Controlling and Project action specs', () => {
  it('post to a wave 3 path and name every path segment as a field', () => {
    for (const [k, s] of Object.entries(W3P_ACTIONS)) {
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/(co|ps)\/w3\//.test(s.path)).toBe(true);
      for (const m of s.path.matchAll(/:(\w+)/g)) expect(s.fields.map((f) => f[0])).toContain(m[1]);
      expect(k).toMatch(/^(co|ps)-/);
    }
  });
});
