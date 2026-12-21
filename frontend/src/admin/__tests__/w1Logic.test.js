import { describe, expect, it } from 'vitest';
import { campaignProgress, inventoryCounts, parseCodes, LEVEL_TONE } from '../w1Logic.js';

describe('w1Logic', () => {
  it('counts the inventory by status and always lists the four statuses', () => {
    expect(inventoryCounts([])).toEqual({ TAGGED: 0, UNDECIDED: 0, SUSPECT: 0, STALE: 0 });
    expect(inventoryCounts([{ status: 'TAGGED' }, { status: 'SUSPECT' }, { status: 'SUSPECT' }, { status: 'OTHER' }]).SUSPECT).toBe(2);
    expect(inventoryCounts(null).TAGGED).toBe(0);
  });
  it('computes campaign progress', () => {
    expect(campaignProgress({ total: 4, confirmed: 1, revoked: 1 })).toBe(50);
    expect(campaignProgress({ total: 0 })).toBe(0);
    expect(campaignProgress(undefined)).toBe(0);
  });
  it('parses role codes: upper case, no blanks, no duplicates', () => {
    expect(parseCodes(' sales, buyer;Sales  admin ')).toEqual(['SALES', 'BUYER', 'ADMIN']);
    expect(parseCodes('')).toEqual([]);
  });
  it('maps levels to tones', () => { expect(LEVEL_TONE.ERROR).toBe('red'); });
});

import { isSecurityAction, securityEvents } from '../w1Logic.js';

describe('security events (PLATFORM-121)', () => {
  it('recognises sign-in, lock, role and session actions', () => {
    expect(isSecurityAction('LOGIN_FAILED')).toBe(true);
    expect(isSecurityAction('role_updated')).toBe(true);
    expect(isSecurityAction('INVOICE_POSTED')).toBe(false);
  });
  it('lists the newest first and caps the list', () => {
    const feed = { events: [{ id: 1, action: 'LOGIN_FAILED' }, { id: 2, action: 'OTHER' }, { id: 3, action: 'USER_LOCKED' }] };
    expect(securityEvents(feed).map((e) => e.id)).toEqual([3, 1]);
    expect(securityEvents(feed, 1)).toHaveLength(1);
    expect(securityEvents(null)).toEqual([]);
  });
});
