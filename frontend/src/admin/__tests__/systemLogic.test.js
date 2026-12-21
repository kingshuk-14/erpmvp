import { describe, expect, it } from 'vitest';
import { everyText, jobState, jobTone, sortIndicators, stamp } from '../systemLogic.js';

describe('system page logic', () => {
  it('names the state of a job', () => {
    expect(jobState({ lastOutcome: 'FAILED', scheduled: true })).toBe('Failed');
    expect(jobState({ lastOutcome: 'RAN', stale: true, scheduled: true })).toBe('Stale');
    expect(jobState({ scheduled: true })).toBe('Not run yet');
    expect(jobState({ scheduled: false })).toBe('Not scheduled');
    expect(jobState({ lastOutcome: 'RAN', scheduled: true })).toBe('OK');
    expect(jobState({ lastOutcome: 'RAN', scheduled: false })).toBe('Ran (not scheduled here)');
    expect(jobTone({ lastOutcome: 'FAILED' })).toBe('red');
    expect(jobTone({ lastOutcome: 'RAN', scheduled: true })).toBe('green');
  });
  it('formats intervals and timestamps', () => {
    expect(everyText(5)).toBe('5 s');
    expect(everyText(120)).toBe('2 min');
    expect(everyText(86400)).toBe('24 h');
    expect(stamp('2026-12-09T10:00:00.123Z')).toBe('2026-12-09 10:00:00 UTC');
    expect(stamp(null)).toBe('');
  });
  it('lists problems first', () => {
    const l = sortIndicators([{ key: 'b', severity: 'OK' }, { key: 'z', severity: 'CRITICAL' }, { key: 'a', severity: 'OK' }]);
    expect(l.map((x) => x.key)).toEqual(['z', 'a', 'b']);
  });
});
