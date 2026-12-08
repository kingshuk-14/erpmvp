import { describe, expect, it } from 'vitest';
import { LABOUR_STATUS, hasUnrated, hoursText, statusCounts } from '../labour.js';

describe('labour cost view helpers', () => {
  it('formats hours from thousandths without floating point', () => {
    expect(hoursText(7500)).toBe('7.5');
    expect(hoursText(8000)).toBe('8');
    expect(hoursText(23500)).toBe('23.5');
    expect(hoursText(333)).toBe('0.333');
    expect(hoursText(0)).toBe('0');
    expect(hoursText(null)).toBe('0');
    expect(hoursText(-1250)).toBe('-1.25');
  });
  it('says so when hours could not be costed', () => {
    expect(hasUnrated({ unratedHoursMilli: 1000, lines: [] })).toBe(true);
    expect(hasUnrated({ unratedHoursMilli: 0, lines: [{ status: 'NO_RATE' }] })).toBe(true);
    expect(hasUnrated({ unratedHoursMilli: 0, lines: [{ status: 'BOOKABLE' }, { status: 'BOOKED' }] })).toBe(false);
    expect(hasUnrated(null)).toBe(false);
  });
  it('counts lines per status in a stable order and every status has wording', () => {
    expect(statusCounts([{ status: 'BOOKED' }, { status: 'BOOKABLE' }, { status: 'BOOKED' }])).toEqual([['BOOKABLE', 1], ['BOOKED', 2]]);
    expect(statusCounts(undefined)).toEqual([]);
    for (const s of ['BOOKABLE', 'BOOKED', 'NO_GRADE', 'NO_RATE', 'CURRENCY_MISMATCH', 'NO_WBS', 'BUDGET_BLOCKED']) expect(LABOUR_STATUS[s]).toBeTruthy();
  });
});
