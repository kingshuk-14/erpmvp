import { describe, it, expect } from 'vitest';
import { chainBody } from '../ApprovalChains.jsx';
import { parseConfigValue } from '../ConfigItems.jsx';

describe('approval chain form', () => {
  const base = { docType: ' mm.PO ', company: '', currency: '', min: '0', max: '', description: 'd', steps: [{ permission: 'mm.po.release', label: '' }, { permission: '', label: 'ignored' }] };
  it('turns the form into a chain: blank scope means any, amounts become minor units, empty steps are dropped', () => {
    expect(chainBody(base)).toEqual({ docType: 'mm.PO', company: '*', currency: '*', minAmount: 0, maxAmount: null, description: 'd', active: true,
      steps: [{ level: 1, permission: 'mm.po.release', label: 'Level 1' }] });
    expect(chainBody({ ...base, min: '1000.50', max: '5000' }).maxAmount).toBe(500000);
  });
  it('refuses a chain with no step or a malformed amount', () => {
    expect(() => chainBody({ ...base, steps: [{ permission: '', label: '' }] })).toThrow(/step/);
    expect(() => chainBody({ ...base, min: 'abc' })).toThrow(/Amounts/);
  });
});

describe('configuration value parsing', () => {
  it('parses by the declared type', () => {
    expect(parseConfigValue('NUMBER', '250')).toBe(250);
    expect(parseConfigValue('BOOLEAN', 'true')).toBe(true);
    expect(parseConfigValue('STRING_LIST', 'a, b ,,c')).toEqual(['a', 'b', 'c']);
    expect(parseConfigValue('STRING', ' STANDARD ')).toBe('STANDARD');
    expect(() => parseConfigValue('NUMBER', 'x')).toThrow();
    expect(() => parseConfigValue('BOOLEAN', 'yes')).toThrow();
  });
});
