import { describe, expect, it } from 'vitest';
import { PATTERNS, bars, decode, symbols } from '../barcode128.js';

describe('Code 128 B', () => {
  it('has 107 patterns; every data pattern is 6 elements of 11 modules and all are different', () => {
    expect(PATTERNS).toHaveLength(107);
    PATTERNS.slice(0, 106).forEach((p, i) => { expect(p, `symbol ${i}`).toHaveLength(6); expect([...p].reduce((a, c) => a + Number(c), 0), `symbol ${i}`).toBe(11); });
    expect(PATTERNS[106]).toBe('2331112');
    expect([...PATTERNS[106]].reduce((a, c) => a + Number(c), 0)).toBe(13);
    expect(new Set(PATTERNS).size).toBe(107);
  });
  it('knows the well-known symbols', () => {
    expect(PATTERNS[0]).toBe('212222');     // space
    expect(PATTERNS[104]).toBe('211214');   // start B
    expect(PATTERNS[33]).toBe('111323');    // A
  });
  it('computes the check symbol the way the specification says', () => {
    // start B (104) + 1x'P'(48) ... : "PJJ123C" is the example of the specification
    const v = symbols('PJJ123C');
    expect(v[0]).toBe(104);
    expect(v.slice(1, -2)).toEqual([48, 42, 42, 17, 18, 19, 35]);
    expect(v[v.length - 2]).toBe((104 + 48 * 1 + 42 * 2 + 42 * 3 + 17 * 4 + 18 * 5 + 19 * 6 + 35 * 7) % 103);
    expect(v[v.length - 1]).toBe(106);
  });
  it('round-trips the text printed on a traveller', () => {
    for (const t of ['PRD-0000012/10', 'PRD-0000001', 'a b~']) expect(decode(symbols(t))).toBe(t);
    const v = symbols('PRD-0000012/10'); v[v.length - 2] = (v[v.length - 2] + 1) % 103;
    expect(() => decode(v)).toThrow(/Check symbol/);
  });
  it('refuses what it cannot print', () => {
    expect(() => symbols('')).toThrow();
    expect(() => symbols('Zoë')).toThrow(/cannot be printed/);
  });
  it('lays out bars with quiet zones', () => {
    const b = bars('A');
    expect(b.bars[0].x).toBe(10);
    expect(b.width).toBe(10 + 11 * 3 + 13 + 10);   // start, A, check, stop, quiet zones
    expect(b.bars.every((r) => r.w >= 1 && r.w <= 4)).toBe(true);
  });
});
