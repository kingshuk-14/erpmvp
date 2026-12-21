import { describe, expect, it } from 'vitest';
import { reconSummary } from '../ledgerRecon.js';

describe('reconSummary', () => {
  it('counts the accounts that differ and checks each row adds up', () => {
    const rows = [
      { common: 40000, indAsOnly: 25000, usGaapOnly: 0, indAs: 65000, usGaap: 40000, difference: 25000 },
      { common: -100, indAsOnly: 0, usGaapOnly: 0, indAs: -100, usGaap: -100, difference: 0 },
    ];
    expect(reconSummary({ rows })).toEqual({ differing: 1, consistent: true });
    expect(reconSummary({ rows: [{ common: 1, indAsOnly: 0, usGaapOnly: 0, indAs: 1, usGaap: 1, difference: 5 }] }).consistent).toBe(false);
  });
});
