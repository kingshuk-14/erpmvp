import { describe, expect, it } from 'vitest';
import { A1_SPECS, resolve } from '../../a1/A1Reports.jsx';
import { HCM_B1_SPECS } from '../hcmB1Specs.js';

describe('HCM gap wave report specs', () => {
  it('are registered with the generic report page and point at the HCM gap-wave API', () => {
    for (const [k, s] of Object.entries(HCM_B1_SPECS)) {
      expect(A1_SPECS[k]).toBe(s);
      expect(s.title.length).toBeGreaterThan(3);
      expect(s.path.startsWith('/api/hcm/b1/')).toBe(true);
      expect(Array.isArray(s.fields)).toBe(true);
    }
  });
  it('take the policy number from the filter and leave blank filters out', () => {
    expect(resolve(HCM_B1_SPECS['hcm-policy-report'].path, { policy: 'PL-0000001' })).toBe('/api/hcm/b1/policies/PL-0000001/report');
    expect(resolve(HCM_B1_SPECS['hcm-directory'].path, { q: '' })).toBe('/api/hcm/b1/directory');
    expect(resolve(HCM_B1_SPECS['hcm-attrition'].path, { from: '2026-01-01', to: '2026-12-31' })).toBe('/api/hcm/b1/attrition?from=2026-01-01&to=2026-12-31');
  });
});
