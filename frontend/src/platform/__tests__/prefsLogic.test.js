import { describe, expect, it } from 'vitest';
import { sampleDate, sampleNumber } from '../prefsLogic.js';

describe('preferences preview', () => {
  it('groups numbers the Indian or the Western way', () => {
    expect(sampleNumber({ numberGrouping: 'INDIAN' })).toBe('12,34,567.50');
    expect(sampleNumber({ numberGrouping: 'WESTERN' })).toBe('1,234,567.50');
    expect(sampleNumber({ numberGrouping: 'INDIAN' }, 999)).toBe('999.00');
  });
  it('shows the sample instant in the chosen time zone and date order', () => {
    expect(sampleDate({ timeZone: 'Asia/Kolkata', dateFormat: 'DMY' })).toBe('19-11-2026 20:00 (Asia/Kolkata)');
    expect(sampleDate({ timeZone: 'America/New_York', dateFormat: 'MDY' })).toBe('11-19-2026 09:30 (America/New_York)');
    expect(sampleDate({ timeZone: 'UTC', dateFormat: 'YMD' })).toBe('2026-11-19 14:30 (UTC)');
  });
});
