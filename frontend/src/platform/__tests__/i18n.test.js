import { describe, expect, it } from 'vitest';
import { lookup, masterLookup } from '../i18n.js';
import { landingTarget } from '../prefsLogic.js';

const b = { language: 'hi', ui: { 'nav:/hcm': 'Manav' }, master: { 'hcm.LEAVE_TYPE|ANNUAL': 'Varshik' } };
describe('translations', () => {
  it('falls back to the screen text, then the key', () => {
    expect(lookup(b, 'nav:/hcm', 'People')).toBe('Manav');
    expect(lookup(b, 'nav:/fi', 'Finance')).toBe('Finance');
    expect(lookup(null, 'nav:/fi')).toBe('nav:/fi');
    expect(masterLookup(b, 'hcm.LEAVE_TYPE', 'ANNUAL', 'Annual leave')).toBe('Varshik');
    expect(masterLookup(b, 'hcm.LEAVE_TYPE', 'SICK', 'Sick leave')).toBe('Sick leave');
  });
  it('only redirects from the root to a plain in-app path', () => {
    expect(landingTarget({ landingPage: '/hcm' }, '/')).toBe('/hcm');
    expect(landingTarget({ landingPage: '/hcm' }, '/fi')).toBe(null);
    expect(landingTarget({ landingPage: 'https://evil.example' }, '/')).toBe(null);
    expect(landingTarget({ landingPage: '//evil.example' }, '/')).toBe(null);
    expect(landingTarget({}, '/')).toBe(null);
  });
});
