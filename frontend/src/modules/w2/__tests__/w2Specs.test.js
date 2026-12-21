import { describe, expect, it } from 'vitest';
import { A1_SPECS, resolve } from '../../a1/A1Reports.jsx';
import { W2C_SPECS } from '../commercialSpecs.js';
import { W2_ACTIONS } from '../actions.jsx';

describe('wave W2 commercial report specs', () => {
  it('are registered with the generic report page and have a path and a title', () => {
    for (const [k, s] of Object.entries(W2C_SPECS)) {
      expect(A1_SPECS[k]).toBe(s);
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/[a-z]+\/w2\//.test(s.path)).toBe(true);
      expect(Array.isArray(s.fields)).toBe(true);
    }
  });
  it('leave blank filters out of the query', () => {
    expect(resolve(W2C_SPECS['crm-ticket-time'].path, { ticket: '', customer: '', from: '2026-01-01', to: '' })).toBe('/api/crm/w2/ticket-time/report?from=2026-01-01');
  });
});

describe('wave W2 action specs', () => {
  it('post to a wave 2 path and name every path segment as a field', () => {
    for (const [k, s] of Object.entries(W2_ACTIONS)) {
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/[a-z]+\/w2\//.test(s.path)).toBe(true);
      for (const m of s.path.matchAll(/:(\w+)/g)) expect(s.fields.map((f) => f[0])).toContain(m[1]);
      expect(k).toMatch(/^[a-z]+-/);
    }
  });
});
