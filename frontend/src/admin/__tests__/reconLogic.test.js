import { describe, it, expect } from 'vitest';
import { minorToText, noteOk, signOffState, summaryLine, visibleRows } from '../reconLogic.js';

describe('amounts', () => {
  it('formats minor units with the currency decimals', () => {
    expect(minorToText(500050)).toBe('5000.50');
    expect(minorToText(-1)).toBe('-0.01');
    expect(minorToText(5, 0)).toBe('5');
    expect(minorToText(7, 3)).toBe('0.007');
    expect(minorToText(null)).toBe('0.00');
  });
});

describe('rows and summary', () => {
  it('can hide the rows that agree', () => {
    const rows = [{ status: 'OK' }, { status: 'DIFFERENCE' }];
    expect(visibleRows(rows, true)).toHaveLength(1);
    expect(visibleRows(rows, false)).toHaveLength(2);
    expect(visibleRows(undefined, true)).toEqual([]);
  });
  it('says what was found', () => {
    expect(summaryLine({ differences: 0 })).toMatch(/No differences/);
    expect(summaryLine({ differences: 1 })).toMatch(/1 difference to explain/);
    expect(summaryLine({ differences: 3 })).toMatch(/3 differences/);
  });
});

describe('sign-off', () => {
  const run = { status: 'OPEN', createdBy: 'ruth', differences: 2, hashValid: true };
  it('is offered to another controller only', () => {
    expect(signOffState(run, 'carl', true)).toEqual({ canSign: true, reason: '', noteRequired: true });
    expect(signOffState(run, 'ruth', true).canSign).toBe(false);
    expect(signOffState(run, 'ruth', true).reason).toMatch(/different controller/);
    expect(signOffState(run, 'carl', false).canSign).toBe(false);
    expect(signOffState({ ...run, hashValid: false }, 'carl', true).reason).toMatch(/hash/);
  });
  it('is closed once signed or superseded', () => {
    expect(signOffState({ ...run, status: 'SIGNED_OFF', signedBy: 'carl' }, 'cora', true).reason).toBe('Signed off by carl.');
    expect(signOffState({ ...run, status: 'SUPERSEDED' }, 'cora', true).canSign).toBe(false);
  });
  it('wants a written note when there are differences', () => {
    expect(noteOk(run, 'short')).toBe(false);
    expect(noteOk(run, 'cheque in transit, memo 12')).toBe(true);
    expect(noteOk({ ...run, differences: 0 }, '')).toBe(true);
  });
});
