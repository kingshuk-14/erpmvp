import { describe, expect, it } from 'vitest';
import { A1_SPECS, cleanQuery } from '../A1Reports.jsx';

describe('wave A2 ledger dimension reports', () => {
  it('the profit and loss spec offers every dimension, including practice, and exports to CSV', () => {
    const s = A1_SPECS['dim-pl'];
    const by = s.fields.find(([k]) => k === 'by');
    expect(by[3]).toEqual(['profitCentre', 'segment', 'project', 'wbs', 'costCentre', 'practice']);
    expect(s.path).toBe('/api/finance/a2/dimensions/profit-and-loss');
    expect(s.export).toBe('/api/finance/a2/dimensions/profit-and-loss/export');
  });

  it('the trial balance spec has an optional value and an optional start', () => {
    const s = A1_SPECS['dim-tb'];
    expect(s.fields.map(([k]) => k)).toEqual(['company', 'by', 'value', 'from', 'asOf']);
    expect(s.export).toBe('/api/finance/a2/dimensions/trial-balance/export');
  });

  it('blank filters are left out of the query', () => {
    expect(cleanQuery({ company: '1000', by: 'segment', value: '', from: '' })).toEqual({ company: '1000', by: 'segment' });
  });
});

describe('wave A2 payables reports (A-1302)', () => {
  it('the ageing, advances and claim specs point at the payables endpoints and keep optional filters optional', () => {
    expect(A1_SPECS['ap-ageing'].path).toBe('/api/finance/a2/ap/ageing');
    expect(A1_SPECS['ap-advances'].path).toBe('/api/finance/a2/ap/advances');
    expect(A1_SPECS['ap-claims'].path).toBe('/api/finance/a2/ap/expense-claims');
    expect(A1_SPECS['ap-ageing'].fields.map(([k]) => k)).toEqual(['company', 'asOf', 'vendor', 'msmeOnly']);
    expect(cleanQuery({ company: '1000', asOf: '2026-12-01', vendor: '', msmeOnly: 'false' })).toEqual({ company: '1000', asOf: '2026-12-01', msmeOnly: 'false' });
  });
});

describe('A-1303 GST reports', () => {
  it('the credit workings and the liability register take a company and a period and export to CSV', () => {
    for (const k of ['gst-itc', 'gst-liability']) {
      const s = A1_SPECS[k];
      expect(s.fields.map(([f]) => f)).toEqual(['company', 'from', 'to']);
      expect(s.export).toBe(`${s.path}/export`);
      expect(s.path.startsWith('/api/finance/a2/gst/')).toBe(true);
    }
  });

  it('the status page takes only the company and has no export', () => {
    const s = A1_SPECS['gst-status'];
    expect(s.fields.map(([f]) => f)).toEqual(['company']);
    expect(s.export).toBeUndefined();
    expect(s.subtitle).toMatch(/Nothing ships/);
  });
});

describe('wave A2 revenue and billing reports', () => {
  it('each report calls its endpoint with a company and a period', () => {
    const paths = { 'billing-preview': '/api/ps/a2/billing/preview', 'billing-reconciliation': '/api/ps/a2/billing/reconciliation', 'results-analysis': '/api/ps/a2/revenue/results-analysis', 'revenue-roll-forward': '/api/ps/a2/revenue/roll-forward' };
    for (const [k, path] of Object.entries(paths)) {
      expect(A1_SPECS[k].path).toBe(path);
      expect(A1_SPECS[k].fields[0][0]).toBe('company');
    }
  });

  it('the results analysis asks for a period end and the roll-forward for a period', () => {
    expect(A1_SPECS['results-analysis'].fields.map(([k]) => k)).toEqual(['company', 'to']);
    expect(A1_SPECS['revenue-roll-forward'].fields.map(([k]) => k)).toEqual(['company', 'from', 'to']);
    expect(A1_SPECS['billing-preview'].fields.map(([k]) => k)).toEqual(['company', 'from', 'to', 'project']);
  });
});
