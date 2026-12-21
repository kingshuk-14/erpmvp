import { describe, expect, it } from 'vitest';
import { A1_SPECS, resolve } from '../../a1/A1Reports.jsx';
import { B2_SPECS } from '../specs.js';

describe('wave B2 report specs', () => {
  it('are registered with the generic report page and have a path and a title', () => {
    for (const [k, s] of Object.entries(B2_SPECS)) {
      expect(A1_SPECS[k]).toBe(s);
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/[a-z]+\/b2\//.test(s.path)).toBe(true);
      expect(Array.isArray(s.fields)).toBe(true);
    }
  });
  it('take a path segment from the filter form', () => {
    expect(resolve(B2_SPECS['mm-order-history'].path, { po: 'PO-1' })).toBe('/api/mm/b2/reports/order-history/PO-1');
    expect(resolve(B2_SPECS['mm-asn-receipt'].path, { asn: 'AS 1' })).toBe('/api/mm/b2/reports/asn/AS%201/receipt-draft');
    expect(resolve(B2_SPECS['src-registration-requirements'].path, { number: 'SR-1' })).toBe('/api/src/b2/registrations/SR-1/requirements');
  });
  it('leave blank filters out of the query', () => {
    expect(resolve(B2_SPECS['mm-open-orders'].path, { company: '1000', vendor: '', asOf: '2026-12-01' })).toBe('/api/mm/b2/reports/open-orders?company=1000&asOf=2026-12-01');
  });
});
