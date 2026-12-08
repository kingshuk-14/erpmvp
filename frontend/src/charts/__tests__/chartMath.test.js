import { describe, expect, it } from 'vitest';
import {
  areaPath, arcPath, band, clamp, donutSlices, extent, formatMoneyFull, formatMoneyShort, formatPct, funnelStages, gaugeAngle, groupIndian, linear, linePath,
  niceScale, polar, rampIndex, stack, tickLabel, toMajor, valueLabel,
} from '../chartMath.js';

describe('niceScale', () => {
  it('rounds to 1/2/2.5/5 steps and includes zero', () => {
    const s = niceScale(3, 87, 5);
    expect(s.min).toBe(0); expect(s.max).toBe(100); expect(s.step).toBe(20);
    expect(s.ticks).toEqual([0, 20, 40, 60, 80, 100]);
  });
  it('handles negatives and a flat series', () => {
    expect(niceScale(-30, 70, 5).ticks[0]).toBeLessThanOrEqual(-30);
    const flat = niceScale(5, 5); expect(flat.max).toBeGreaterThanOrEqual(5); expect(flat.ticks[0]).toBe(0);
    expect(niceScale(0, 0).ticks.length).toBeGreaterThan(1);
  });
  it('survives NaN input', () => { expect(niceScale(NaN, NaN).ticks.length).toBeGreaterThan(1); });
});
describe('scales', () => {
  it('maps and inverts', () => {
    const y = linear([0, 100], [200, 0]);
    expect(y(0)).toBe(200); expect(y(100)).toBe(0); expect(y(50)).toBe(100); expect(y.invert(100)).toBe(50);
  });
  it('degenerate domain maps to the middle', () => { expect(linear([5, 5], [0, 10])(5)).toBe(5); });
  it('band places n bands with padding', () => {
    const b = band(4, [0, 400], 0.2);
    expect(b.step).toBe(100); expect(b.width).toBe(80); expect(b(0)).toBe(10); expect(b(3)).toBe(310);
  });
  it('clamp', () => { expect(clamp(5, 0, 3)).toBe(3); expect(clamp(-1, 0, 3)).toBe(0); });
});
describe('stack and extent', () => {
  const series = [{ values: [1, 2, -1] }, { values: [3, 0, -2] }];
  it('stacks positives up and negatives down', () => {
    const st = stack(series, 3);
    expect(st[0][0]).toEqual({ y0: 0, y1: 1 }); expect(st[1][0]).toEqual({ y0: 1, y1: 4 });
    expect(st[0][2]).toEqual({ y0: 0, y1: -1 }); expect(st[1][2]).toEqual({ y0: -1, y1: -3 });
  });
  it('extent for stacked and grouped', () => {
    expect(extent(series, 3, 'stacked')).toEqual([-3, 4]);
    expect(extent(series, 3, 'grouped')).toEqual([-2, 3]);
  });
});
describe('paths', () => {
  it('lines break at null', () => {
    expect(linePath([{ x: 0, y: 1 }, { x: 1, y: 2 }, null, { x: 3, y: 4 }])).toBe('M0.00,1.00L1.00,2.00M3.00,4.00');
  });
  it('area closes to the baseline per run', () => {
    expect(areaPath([{ x: 0, y: 1 }, { x: 2, y: 3 }], 10)).toBe('M0.00,10.00L0.00,1.00L2.00,3.00L2.00,10.00Z');
  });
  it('polar zero is 12 o\'clock', () => {
    const p = polar(50, 50, 10, 0); expect(p.x).toBeCloseTo(50); expect(p.y).toBeCloseTo(40);
    const q = polar(50, 50, 10, Math.PI / 2); expect(q.x).toBeCloseTo(60); expect(q.y).toBeCloseTo(50);
  });
  it('arc path is closed and full circles split', () => {
    expect(arcPath(50, 50, 40, 20, 0, 1)).toMatch(/^M.*Z$/);
    expect(arcPath(50, 50, 40, 20, 0, Math.PI * 2).match(/M/g).length).toBe(2);
    expect(arcPath(50, 50, 40, 0, 0, 1)).toContain('M50,50');
  });
});
describe('donut and funnel', () => {
  it('slices sum to the circle and ignore non-positive values', () => {
    const s = donutSlices([50, 25, 25, 0, -3], 0);
    expect(s[0].share).toBeCloseTo(0.5); expect(s[3].start).toBe(s[3].end);
    expect(s[2].end).toBeCloseTo(Math.PI * 2);
  });
  it('all zero gives empty slices', () => { expect(donutSlices([0, 0]).every((s) => s.share === 0)).toBe(true); });
  it('funnel ratios and conversions', () => {
    const f = funnelStages([{ value: 100 }, { value: 40 }, { value: 10 }]);
    expect(f[0].ratio).toBe(1); expect(f[1].ratio).toBe(0.4); expect(f[1].conversion).toBeCloseTo(0.4); expect(f[2].conversion).toBeCloseTo(0.25); expect(f[0].conversion).toBeNull();
  });
  it('funnel survives zeros', () => { expect(funnelStages([{ value: 0 }, { value: 0 }])[1].conversion).toBeNull(); });
});
describe('gauge and heat ramp', () => {
  it('gauge sweeps 180 degrees', () => {
    expect(gaugeAngle(0, 0, 100)).toBeCloseTo(-Math.PI / 2); expect(gaugeAngle(100, 0, 100)).toBeCloseTo(Math.PI / 2);
    expect(gaugeAngle(500, 0, 100)).toBeCloseTo(Math.PI / 2);
  });
  it('rampIndex bins and clamps', () => {
    expect(rampIndex(0, 0, 10, 5)).toBe(0); expect(rampIndex(10, 0, 10, 5)).toBe(4); expect(rampIndex(5, 0, 10, 5)).toBe(2); expect(rampIndex(NaN, 0, 10, 5)).toBe(0);
  });
});
describe('money formatting (minor units in, rupees out)', () => {
  it('converts minor to major', () => { expect(toMajor(12345)).toBe(123.45); expect(toMajor(5, 0)).toBe(5); });
  it('Indian grouping', () => {
    expect(groupIndian(1234567.5, 2)).toBe('12,34,567.50'); expect(groupIndian(999)).toBe('999'); expect(groupIndian(100000)).toBe('1,00,000'); expect(groupIndian(-1500)).toBe('-1,500');
  });
  it('lakh and crore', () => {
    expect(formatMoneyShort(36000000)).toBe('₹3.6 L');     // 3,60,000.00 rupees
    expect(formatMoneyShort(250000000)).toBe('₹25 L');
    expect(formatMoneyShort(1200000000)).toBe('₹1.2 Cr');
    expect(formatMoneyShort(1250000000000)).toBe('₹125 Cr');
    expect(formatMoneyShort(4500000)).toBe('₹45,000');
    expect(formatMoneyShort(-1200000000)).toBe('-₹1.2 Cr');
  });
  it('international system for other currencies and on request', () => {
    expect(formatMoneyShort(250000000, { currency: 'USD' })).toBe('$2.5 M');
    expect(formatMoneyShort(250000000, { currency: 'INR', system: 'intl' })).toBe('₹2.5 M');
    expect(formatMoneyShort(12300, { currency: 'USD' })).toBe('$123');
  });
  it('null and symbol off', () => { expect(formatMoneyShort(null)).toBe('–'); expect(formatMoneyShort(1200000000, { symbol: false })).toBe('1.2 Cr'); });
  it('full precision', () => {
    expect(formatMoneyFull(123456750)).toBe('₹12,34,567.50'); expect(formatMoneyFull(123456750, { currency: 'USD' })).toBe('$1,234,567.50'); expect(formatMoneyFull(undefined)).toBe('–');
  });
  it('percent and labels', () => {
    expect(formatPct(6800, { fromBp: true })).toBe('68%'); expect(formatPct(0.256, { decimals: 1 })).toBe('25.6%'); expect(formatPct(NaN)).toBe('–');
    expect(tickLabel(1200000000, 'money')).toBe('1.2 Cr'); expect(tickLabel(1500, 'count')).toBe('1,500'); expect(tickLabel(40, 'pct')).toBe('40%');
    expect(valueLabel(1234500, 'money')).toBe('₹12,345.00');
  });
});
