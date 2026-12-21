import { describe, expect, it } from 'vitest';
import { bpsText, folderTree, minorText, sizeText, splitList, tokenOf } from '../w2Logic.js';

describe('w2Logic', () => {
  it('splits lists without blanks or duplicates', () => {
    expect(splitList('a, b\n c,,a')).toEqual(['a', 'b', 'c']);
    expect(splitList(null)).toEqual([]);
  });
  it('formats sizes', () => {
    expect(sizeText(10)).toBe('10 B');
    expect(sizeText(2048)).toBe('2.0 KB');
    expect(sizeText(3 * 1024 * 1024)).toBe('3.0 MB');
  });
  it('orders folders as a tree', () => {
    const t = folderTree([{ path: 'B' }, { path: 'A/X' }, { path: 'A' }]);
    expect(t.map((r) => r.path)).toEqual(['A', 'A/X', 'B']);
    expect(t[1].depth).toBe(1);
    expect(t[1].label).toBe('X');
  });
  it('formats basis points and minor units', () => {
    expect(bpsText(11000)).toBe('110.0 %');
    expect(bpsText(null)).toBe('');
    expect(minorText(250000)).toBe('2500.00');
    expect(minorText(-5)).toBe('-0.05');
  });
  it('reads a token from a link or a bare token', () => {
    const t = 'abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG';
    expect(tokenOf(`http://x/#/offer/${t}`)).toBe(t);
    expect(tokenOf(t)).toBe(t);
    expect(tokenOf('short')).toBe('');
  });
});
