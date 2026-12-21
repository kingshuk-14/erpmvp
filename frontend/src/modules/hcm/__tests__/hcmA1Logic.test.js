import { describe, expect, it } from 'vitest';
import { columnParam, hoursText, mondayOf, probationText, utilisationTone } from '../hcmA1Logic.js';

describe('hcm A1 logic', () => {
  it('shows milli-hours as hours', () => {
    expect(hoursText(8000)).toBe('8');
    expect(hoursText(7500)).toBe('7.5');
    expect(hoursText(undefined)).toBe('0');
  });
  it('flags bench rows', () => {
    expect(utilisationTone({ bench: true })).toBe('red');
    expect(utilisationTone({ bench: false })).toBe('neutral');
  });
  it('words probation status', () => {
    expect(probationText({ daysLeft: -3, overdue: true })).toBe('overdue by 3 day(s)');
    expect(probationText({ daysLeft: 0 })).toBe('ends today');
    expect(probationText({ daysLeft: 12 })).toBe('12 day(s) left');
  });
  it('keeps the server column order', () => {
    expect(columnParam(['number', 'name', 'grade'], new Set(['grade', 'number']))).toBe('number,grade');
  });
  it('finds the Monday of a week', () => {
    expect(mondayOf('2026-12-09')).toBe('2026-12-07');
    expect(mondayOf('2026-12-07')).toBe('2026-12-07');
    expect(mondayOf('2026-12-13')).toBe('2026-12-07');
  });
});
