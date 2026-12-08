import { describe, expect, it } from 'vitest';
import { bucketsAdd, lastMonthEnd, overdueShare } from '../grir.js';

describe('grir helpers', () => {
  it('uses the end of the month before now', () => {
    expect(lastMonthEnd(new Date('2026-12-08T10:00:00Z'))).toBe('2026-11-30');
    expect(lastMonthEnd(new Date('2027-01-01T00:00:00Z'))).toBe('2026-12-31');
    expect(lastMonthEnd(new Date('2028-03-15T00:00:00Z'))).toBe('2028-02-29');
  });
  it('checks that the buckets add up and gives the share over 90 days', () => {
    expect(bucketsAdd({ b0: 1, b1: 2, b2: 3, b3: 4, total: 10 })).toBe(true);
    expect(bucketsAdd({ b0: 1, b1: 2, b2: 3, b3: 4, total: 11 })).toBe(false);
    expect(overdueShare({ b3: 25, total: 100 })).toBe(25);
    expect(overdueShare({ b3: 0, total: 0 })).toBe(0);
  });
});
