import { describe, expect, it } from 'vitest';
import { A1_SPECS, resolve } from '../../a1/A1Reports.jsx';
import { W2_FINCO_SPECS } from '../fincoSpecs.js';

describe('gap wave 2 FI, CO and PS report specs', () => {
  it('are registered with the generic report page and point at the w2 endpoints', () => {
    for (const [k, s] of Object.entries(W2_FINCO_SPECS)) {
      expect(A1_SPECS[k]).toBe(s);
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/(finance|co|ps)\/w2\//.test(s.path)).toBe(true);
      expect(Array.isArray(s.fields)).toBe(true);
    }
  });
  it('take path segments from the filter form', () => {
    expect(resolve(W2_FINCO_SPECS['ps-assignments'].path, { project: 'PJ-1', from: '', to: '' })).toBe('/api/ps/w2/projects/PJ-1/assignments');
  });
});
