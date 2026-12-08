import { describe, expect, it } from 'vitest';
import {
  agingSummary, attainmentSummary, cashSeries, countBy, cumulative, fiscalMonths, fiscalYearFor, lastChange, lastMonths, pctText, pipelineSummary, projectRows,
  topVendors, utilisation, workforceSummary, workingDays,
} from '../transforms.js';

describe('fiscal calendar', () => {
  it('fiscal year start', () => { expect(fiscalYearFor('2026-12-07', 4)).toBe(2026); expect(fiscalYearFor('2027-02-01', 4)).toBe(2026); expect(fiscalYearFor('2026-01-31', 1)).toBe(2026); });
  it('months from the start of the year to today, with real month ends', () => {
    const m = fiscalMonths(4, '2027-02-10');
    expect(m.length).toBe(11); expect(m[0]).toMatchObject({ id: '2026-04', from: '2026-04-01', to: '2026-04-30', label: 'Apr 26' });
    expect(m[10].to).toBe('2027-02-28'); expect(fiscalMonths(4, '2027-04-02').length).toBe(1);
  });
  it('leap February', () => { expect(fiscalMonths(4, '2028-03-01').pop().to).toBe('2028-03-31'); expect(lastMonths(1, '2028-02-10')[0].to).toBe('2028-02-29'); });
  it('last months cross the year boundary', () => { expect(lastMonths(3, '2026-01-15').map((x) => x.id)).toEqual(['2025-11', '2025-12', '2026-01']); });
});
describe('series helpers', () => {
  it('cumulative', () => { expect(cumulative([1, 2, null, 3])).toEqual([1, 3, 3, 6]); });
  it('last change', () => {
    expect(lastChange([100, 110]).direction).toBe('up'); expect(lastChange([100, 110]).delta).toBeCloseTo(0.1);
    expect(lastChange([0, 5]).delta).toBeNull(); expect(lastChange([5]).direction).toBe('flat'); expect(lastChange([100, 100]).direction).toBe('flat');
    expect(pctText(0.1234)).toBe('+12%'); expect(pctText(-0.052)).toBe('-5.2%'); expect(pctText(null)).toBe('');
  });
});
describe('ageing and cash', () => {
  const aging = { labels: ['Not due', '1-30 days', 'Over 90 days'], totalBuckets: [100, 20, 5], total: 125, totalCredits: 0, rows: [{}, {}] };
  it('splits overdue from not due', () => { expect(agingSummary(aging)).toMatchObject({ notDue: 100, overdue: 25, over90: 5, partners: 2, total: 125 }); expect(agingSummary(null)).toBeNull(); });
  it('cash series and lowest balance', () => {
    const c = cashSeries({ cashPosition: 10, minimumBalance: 5, accounts: [], forecast: [{ from: '2026-12-07', inflow: 5, outflow: 20, closing: -5, belowMinimum: true }, { from: '2026-12-14', inflow: 30, outflow: 0, closing: 25, belowMinimum: false }] });
    expect(c.lowest).toBe(-5); expect(c.below).toBe(1); expect(c.outflow[0]).toBe(-20); expect(c.hasAccounts).toBe(false); expect(c.labels[0]).toBe('12-07');
  });
});
describe('pipeline and quota', () => {
  const f = { byStage: [{ currency: 'INR', stage: 'NEGOTIATION', count: 1, amount: 240, weighted: 180 }, { currency: 'USD', stage: 'LEAD', count: 3, amount: 5, weighted: 1 }], byMonth: [{ currency: 'INR', month: '2027-01', count: 1, amount: 240, weighted: 180 }], won: [{ currency: 'INR', count: 1, amount: 60 }] };
  it('filters by currency', () => { const p = pipelineSummary(f, 'INR'); expect(p.openAmount).toBe(240); expect(p.stages.length).toBe(1); expect(p.wonAmount).toBe(60); expect(p.months[0].weighted).toBe(180); });
  it('quota zero is "not configured"', () => {
    const a = attainmentSummary({ totals: [{ currency: 'INR', quota: 0, won: 60 }], rows: [{ currency: 'INR', month: '2026-12', quota: 0, won: 60 }] }, 'INR');
    expect(a.configured).toBe(false); expect(a.attainment).toBeNull(); expect(a.won).toBe(60);
    expect(attainmentSummary({ totals: [{ currency: 'INR', quota: 200, won: 50 }], rows: [] }, 'INR').attainment).toBe(0.25);
  });
});
describe('projects', () => {
  const p = { rows: [{ project: 'A', currency: 'INR', contractValue: 1000, eac: 700, health: 'GREEN', invoiced: 400, bac: 800, acwp: 300, bcwp: 350, bcws: 360 }, { project: 'B', currency: 'INR', contractValue: 0, eac: 50, health: 'RED' }, { project: 'C', currency: 'USD', contractValue: 10, eac: 5, health: 'AMBER' }] };
  it('margin, health and totals per currency', () => {
    const r = projectRows(p, 'INR');
    expect(r.count).toBe(2); expect(r.rows[0].margin).toBeCloseTo(0.3); expect(r.rows[1].margin).toBeNull(); expect(r.health).toEqual({ GREEN: 1, AMBER: 0, RED: 1, OTHER: 0 }); expect(r.margin).toBeCloseTo(0.3);
  });
  it('no rows', () => { expect(projectRows(null, 'INR').count).toBe(0); expect(projectRows(null, 'INR').margin).toBeNull(); });
});
describe('utilisation', () => {
  it('counts weekdays', () => { expect(workingDays('2026-11-23', '2026-11-29')).toBe(5); expect(workingDays('2026-11-28', '2026-11-29')).toBe(0); });
  it('hours over capacity', () => {
    const u = utilisation([{ employee: 'E1', date: '2026-11-23', hoursMilli: 8000 }, { employee: 'E1', date: '2026-11-24', hoursMilli: 4000 }, { employee: 'E2', date: '2026-10-01', hoursMilli: 8000 }], 2, '2026-11-23', '2026-11-27');
    expect(u.hours).toBe(12); expect(u.capacity).toBe(80); expect(u.ratio).toBeCloseTo(0.15); expect(u.people).toBe(1);
  });
  it('no headcount gives no ratio', () => { expect(utilisation([], 0, '2026-11-23', '2026-11-27').ratio).toBeNull(); });
});
describe('people, spend, counts', () => {
  it('workforce', () => { const w = workforceSummary({ headcount: 6, headcountAYearAgo: 5, hiresLast12Months: 1, leaversLast12Months: 0, attritionPct: '0.0', byEmploymentType: [{ employmentType: 'CONTRACT', headcount: 1 }] }); expect(w.attrition).toBe(0); expect(w.byType[0]).toEqual({ label: 'CONTRACT', value: 1 }); expect(workforceSummary(null)).toBeNull(); });
  it('top vendors with Other', () => {
    const v = topVendors({ byVendor: [1, 2, 3].map((i) => ({ vendor: `V${i}`, ordered: i * 10, invoiced: i })) }, 2);
    expect(v.map((x) => x.label)).toEqual(['V3', 'V2', 'Other']); expect(v[2].ordered).toBe(10);
  });
  it('count by status', () => { expect(countBy([{ status: 'A' }, { status: 'B' }, { status: 'A' }])).toEqual([{ label: 'A', value: 2 }, { label: 'B', value: 1 }]); });
});
