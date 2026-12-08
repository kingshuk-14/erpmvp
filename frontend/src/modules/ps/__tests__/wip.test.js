import { describe, expect, it } from 'vitest';
import { lastMonth, reconciles, varianceText } from '../wip.js';

describe('wip helpers', () => {
  it('takes the month before now as the period', () => {
    expect(lastMonth(new Date('2026-12-08T10:00:00Z'))).toEqual({ from: '2026-11-01', to: '2026-11-30' });
    expect(lastMonth(new Date('2027-01-02T10:00:00Z'))).toEqual({ from: '2026-12-01', to: '2026-12-31' });
    expect(lastMonth(new Date('2028-03-01T10:00:00Z'))).toEqual({ from: '2028-02-01', to: '2028-02-29' });
  });
  it('explains excess billing and control differences, and says nothing when clean', () => {
    expect(varianceText({ variance: 0, billingControlVariance: 0 })).toBeNull();
    expect(varianceText({ variance: -620000, billedInExcess: 620000, billingControlVariance: 0 })).toContain('in excess');
    expect(varianceText({ variance: 0, billingControlVariance: 5 })).toContain('differ');
  });
  it('checks the reconciliation identity', () => {
    expect(reconciles({ billedBeforePeriod: 1, billedInPeriod: 2, unbilledAtPeriodEnd: 3, revenueRecognisedToDate: 6 })).toBe(true);
    expect(reconciles({ billedBeforePeriod: 1, billedInPeriod: 2, unbilledAtPeriodEnd: 3, revenueRecognisedToDate: 7 })).toBe(false);
  });
});
