import { describe, expect, it } from 'vitest';
import { auditParams, failedTotal, gapText, publicLink, sumCounts, summaryRows } from '../w3Logic.js';

describe('wave 3 admin logic', () => {
  it('builds audit parameters, dates as written', () => {
    expect(auditParams({ module: ' iam ', actor: '', from: '2026-12-01', to: '2026-12-31', limit: '100', action: 'LOGIN_' }))
      .toEqual({ module: 'iam', action: 'LOGIN_', from: '2026-12-01', to: '2026-12-31', limit: '100' });
    expect(auditParams({})).toEqual({});
  });
  it('flattens the security summary newest day first', () => {
    const rows = summaryRows({ perDay: { '2026-12-01': { LOGIN_FAILED: 2 }, '2026-12-03': { LOGIN_FAILED: 1, ROLE_GRANTED: 1 } } });
    expect(rows.map((r) => `${r.day} ${r.event} ${r.count}`)).toEqual(['2026-12-03 LOGIN_FAILED 1', '2026-12-03 ROLE_GRANTED 1', '2026-12-01 LOGIN_FAILED 2']);
    expect(summaryRows(null)).toEqual([]);
  });
  it('counts', () => {
    expect(sumCounts({ A: 2, B: 3 })).toBe(5);
    expect(failedTotal({ LOGIN_FAILED: 4, LOGIN_OK: 9, MFA_FAILURE: 1 })).toBe(5);
  });
  it('links and gaps', () => {
    expect(publicLink('https://x', '/', '/preboarding/t')).toBe('https://x/#/preboarding/t');
    expect(gapText({ problems: ['a', 'b'] })).toBe('a; b');
    expect(gapText({ missing: ['pan'] })).toBe('pan');
  });
});
