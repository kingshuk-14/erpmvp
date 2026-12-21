import { describe, expect, it } from 'vitest';
import { A1_SPECS, resolve } from '../../a1/A1Reports.jsx';
import { W1C_SPECS } from '../commercialSpecs.js';

describe('wave W1 commercial report specs', () => {
  it('are registered with the generic report page and have a path and a title', () => {
    for (const [k, s] of Object.entries(W1C_SPECS)) {
      expect(A1_SPECS[k]).toBe(s);
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/[a-z]+\/w1\//.test(s.path)).toBe(true);
      expect(Array.isArray(s.fields)).toBe(true);
    }
  });
  it('take a path segment from the filter form', () => {
    expect(resolve(W1C_SPECS['crm-ticket-suggestions'].path, { number: 'TK-1' })).toBe('/api/crm/w1/tickets/TK-1/suggestions');
    expect(resolve(W1C_SPECS['crm-account-contacts'].path, { customer: 'BP 1' })).toBe('/api/crm/w1/accounts/BP%201/contacts');
  });
  it('resolve the sales hierarchy path', () => {
    expect(resolve(W1C_SPECS['sd-hierarchy'].path, { customer: 'BP-1', company: '1000' })).toBe('/api/sd/w1/customers/BP-1/hierarchy?company=1000');
  });
  it('resolve the sourcing paths', () => {
    expect(resolve(W1C_SPECS['src-optimise'].path, { number: 'RFQ-1', maxShareBp: '6000', maxSuppliers: '2' })).toBe('/api/src/w1/events/RFQ-1/optimise?maxShareBp=6000&maxSuppliers=2');
  });
  it('leave blank filters out of the query', () => {
    expect(resolve(W1C_SPECS['crm-kb-search'].path, { q: '', limit: '10' })).toBe('/api/crm/w1/kb/search?limit=10');
  });
});
