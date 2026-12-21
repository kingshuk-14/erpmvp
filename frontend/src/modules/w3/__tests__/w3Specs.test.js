import { describe, expect, it } from 'vitest';
import { A1_SPECS, resolve } from '../../a1/A1Reports.jsx';
import { W3C_SPECS } from '../commercialSpecs.js';
import { W3_ACTIONS } from '../actions.jsx';

describe('wave W3 commercial report specs', () => {
  it('are registered with the generic report page and have a path and a title', () => {
    for (const [k, s] of Object.entries(W3C_SPECS)) {
      expect(A1_SPECS[k]).toBe(s);
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/[a-z]+\/w3\//.test(s.path)).toBe(true);
      for (const m of s.path.matchAll(/:(\w+)/g)) expect(s.fields.map((f) => f[0])).toContain(m[1]);
    }
  });
  it('leave blank filters out of the query and fill the path', () => {
    expect(resolve(W3C_SPECS['src-optimise-exact'].path, { event: 'RFQ-1', maxShareBp: '6000', maxSuppliers: '' })).toBe('/api/src/w3/events/RFQ-1/optimise-exact?maxShareBp=6000');
  });
});

describe('wave W3 action specs', () => {
  it('post to a wave 3 path and name every path segment as a field', () => {
    for (const [k, s] of Object.entries(W3_ACTIONS)) {
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/[a-z]+\/w3\//.test(s.path)).toBe(true);
      for (const m of s.path.matchAll(/:(\w+)/g)) expect(s.fields.map((f) => f[0])).toContain(m[1]);
      expect(k).toMatch(/^[a-z]+-/);
    }
  });
});
