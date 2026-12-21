import { describe, expect, it } from 'vitest';
import { fxFacts, fxMoney, gainLossLabel, realisedRows } from '../fx.js';

describe('foreign-currency facts (WP-06)', () => {
  it('a document in the company currency has none', () => {
    expect(fxFacts({ currency: 'INR', amount: 100, data: {} })).toBeNull();
    expect(fxFacts(null)).toBeNull();
  });
  it('reads the rate, its source and the INR value', () => {
    const f = fxFacts({ currency: 'USD', amount: 100000, data: { docRate: '83.5', rateSource: 'ENTERED', rateDate: '2026-11-19', localCurrency: 'INR', amountLocal: 8350000 } });
    expect(f.rate).toBe('83.5');
    expect(f.source).toBe('typed on the document');
    expect(f.amountLocal).toBe(8350000);
    expect(fxFacts({ currency: 'USD', data: { docRate: '84', rateSource: 'MASTER_DATA' } }).source).toBe('Master data > Exchange rates');
  });
  it('formats USD with western and INR with lakh grouping', () => {
    expect(fxMoney(100000, 'USD')).toBe('$1,000.00');
    expect(fxMoney(8350000, 'INR')).toBe('₹83,500.00');
    expect(fxMoney(1700000000, 'INR')).toBe('₹1,70,00,000.00');
  });
  it('collects the realised differences of every application', () => {
    const doc = { data: { applications: [{ realisedFx: [{ document: 'JV/1', gainLoss: 100 }] }, {}, { realisedFx: [{ document: 'JV/2', gainLoss: -100 }] }] } };
    expect(realisedRows(doc).map((r) => r.document)).toEqual(['JV/1', 'JV/2']);
    expect(realisedRows({})).toEqual([]);
    expect([gainLossLabel(5), gainLossLabel(-5), gainLossLabel(0)]).toEqual(['Gain', 'Loss', 'None']);
  });
});
