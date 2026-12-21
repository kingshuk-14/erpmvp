import { describe, expect, it } from 'vitest';
import { A1_SPECS, resolve } from '../../a1/A1Reports.jsx';
import { W1_SPECS } from '../specs.js';

describe('gap wave 1 report specs', () => {
  it('are registered with the generic report page and point at the w1 endpoints', () => {
    for (const [k, s] of Object.entries(W1_SPECS)) {
      expect(A1_SPECS[k]).toBe(s);
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/(finance|co|ps)\/w1\//.test(s.path)).toBe(true);
      expect(Array.isArray(s.fields)).toBe(true);
    }
  });
  it('take path segments from the filter form and leave blanks out', () => {
    expect(resolve(W1_SPECS['ps-budget-year'].path, { project: 'PRJ 1' })).toBe('/api/ps/w1/projects/PRJ%201/budget-by-year');
    expect(resolve(W1_SPECS['fi-report-download'].path, { id: 'TRIAL_BALANCE', company: '1000', period: '2026-11' })).toBe('/api/finance/w1/reports/TRIAL_BALANCE/download?company=1000&period=2026-11');
    expect(resolve(W1_SPECS['co-availability'].path, { company: '1000', year: '2026', plan: 'P1', asOfMonth: '6', costCentre: '' })).toBe('/api/co/w1/availability/cost-centres?company=1000&year=2026&plan=P1&asOfMonth=6');
  });
  it('prints an estimate from the typed number and downloads the reconciliation as a file', () => {
    expect(resolve(W1_SPECS['co-estimate-print'].path, { number: 'CE-0000001' })).toBe('/api/co/w1/estimates/CE-0000001/pdf');
    expect(W1_SPECS['co-estimate-print'].pdf).toBe(true);
    expect(A1_SPECS.reconciliation.export).toBe('/api/co/w1/reconciliation/export');
  });
  it('offers a download where the page is a file', () => {
    expect(W1_SPECS['co-availability'].export).toBeTruthy();
    expect(W1_SPECS['co-availability'].pdfPath).toBe('/api/co/w1/variance.pdf');
    expect(W1_SPECS['ps-msp-export'].csvOnly).toBe(true);
  });
});
