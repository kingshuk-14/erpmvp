import { describe, expect, it } from 'vitest';
import { A1_SPECS, resolve } from '../../a1/A1Reports.jsx';
import { W4C_SPECS } from '../commercialSpecs.js';
import { W4_ACTIONS } from '../actions.jsx';

describe('wave W4 commercial report specs', () => {
  it('are registered with the generic report page and name every path segment as a field', () => {
    for (const [k, s] of Object.entries(W4C_SPECS)) {
      expect(A1_SPECS[k]).toBe(s);
      expect(s.title.length).toBeGreaterThan(3);
      for (const m of s.path.matchAll(/:(\w+)/g)) expect(s.fields.map((f) => f[0])).toContain(m[1]);
    }
  });
  it('leave blank filters out of the query', () => {
    expect(resolve(W4C_SPECS['sd-profitability'].path, { company: '1000', by: 'CUSTOMER,MONTH', from: '' })).toBe('/api/sd/w4/profitability?company=1000&by=CUSTOMER%2CMONTH');
  });
});

describe('wave W4 action specs', () => {
  it('post to a wave 4 (or the wave 2 invitation) path and name every path segment as a field', () => {
    for (const s of Object.entries(W4_ACTIONS).filter(([k]) => /^(mm|crm|src)-/.test(k)).map(([, v]) => v)) {
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/[a-z]+\/w[24]\//.test(s.path)).toBe(true);
      for (const m of s.path.matchAll(/:(\w+)/g)) expect(s.fields.map((f) => f[0])).toContain(m[1]);
    }
  });
});
