import { describe, expect, it } from 'vitest';
import { A1_SPECS, cleanQuery, resolve } from '../../a1/A1Reports.jsx';
import { B1_SPECS } from '../specs.js';

describe('wave B1 report specs', () => {
  it('every B1 spec is registered with the generic report page and names its endpoint', () => {
    for (const [k, s] of Object.entries(B1_SPECS)) {
      expect(A1_SPECS[k]).toBe(s);
      expect(s.path).toMatch(/^\/api\/(ps|co|finance|crm|sd|mm|src)\/b1\//);
      expect(s.title.length).toBeGreaterThan(5);
      expect(s.fields.length).toBeGreaterThan(0);
    }
  });

  it('a project report takes the project number into the path and the rest into the query', () => {
    expect(resolve(B1_SPECS['ps-progress'].path, { project: 'PJ-0000001', asOf: '2026-12-01' })).toBe('/api/ps/b1/projects/PJ-0000001/progress-measurement?asOf=2026-12-01');
    expect(resolve(B1_SPECS['ps-forecast'].path, { project: 'PJ 1' })).toBe('/api/ps/b1/projects/PJ%201/forecast');
  });

  it('blank optional filters are left out of the query', () => {
    expect(resolve(B1_SPECS['co-cost-report'].path, { company: '1000', definition: '', groups: '', year: '2026', fromMonth: '1', toMonth: '12' })).toBe('/api/co/b1/reports/run?company=1000&year=2026&fromMonth=1&toMonth=12');
    expect(cleanQuery({ a: '', b: 'x' })).toEqual({ b: 'x' });
  });

  it('the cost report can be exported and the closing cockpit asks for company and period', () => {
    expect(B1_SPECS['co-cost-report'].export).toBe('/api/co/b1/reports/export');
    expect(B1_SPECS['ps-closing'].fields.map(([k]) => k)).toEqual(['company', 'period']);
  });
});
