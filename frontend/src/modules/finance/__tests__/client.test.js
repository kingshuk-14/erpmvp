import { describe, it, expect, vi, afterEach } from 'vitest';
import { parseAmount, formatMoney, formatAccounting } from '../money.js';
import { fiscalYearOf, generatePeriods, fyShort } from '../dates.js';
import { toDraft, draftProblems } from '../meta.js';
import { FRAMEWORK_IDS, keyMatchesType, lineOptionsForType } from '../frameworks.js';
import { request, qs, ApiError } from '../../../api.js';

describe('money', () => {
  it('parses rupees to integer paise and rejects bad input', () => {
    expect(parseAmount('1,00,000.50')).toBe(10000050);
    expect(parseAmount('0.1')).toBe(10);
    expect(parseAmount('')).toBe(0);
    expect(parseAmount('abc')).toBeNaN();
    expect(parseAmount('1.234')).toBeNaN();
    expect(parseAmount('-5')).toBeNaN();
  });
  it('formats in the Indian grouping', () => {
    expect(formatMoney(1500000000)).toBe('1,50,00,000.00');
    expect(formatAccounting(0)).toBe('–');
    expect(formatAccounting(-12345)).toBe('(123.45)');
  });
});

describe('fiscal calendar', () => {
  it('uses April–March', () => {
    expect(fiscalYearOf('2027-03-31')).toBe(2026);
    expect(fiscalYearOf('2027-04-01')).toBe(2027);
    expect(fyShort(2026)).toBe('26-27');
    expect(Object.keys(generatePeriods(2026))).toHaveLength(12);
  });
});

describe('pre-flight draft check', () => {
  const accounts = [
    { code: '160000', group: true, active: true },
    { code: '160200', group: false, active: true, parent: '160000' },
    { code: '310100', group: false, active: true },
  ];
  const periods = [{ id: '2026-11', status: 'OPEN' }, { id: '2026-10', status: 'CLOSED' }];
  const form = (over = {}) => ({
    date: '2026-11-05', narration: 'x',
    lines: [{ account: '160200', debit: '100', credit: '', memo: '' }, { account: '310100', debit: '', credit: '100', memo: '' }],
    ...over,
  });
  const check = (f) => draftProblems(toDraft(f), accounts, periods);

  it('accepts a balanced entry', () => expect(check(form())).toEqual([]));
  it('flags imbalance, closed period, group account, bad amounts', () => {
    expect(check(form({ lines: [{ account: '160200', debit: '100', credit: '', memo: '' }, { account: '310100', debit: '', credit: '99', memo: '' }] })).join()).toMatch(/not equal/);
    expect(check(form({ date: '2026-10-05' })).join()).toMatch(/closed/);
    expect(check(form({ date: '2030-01-01' })).join()).toMatch(/No fiscal period/);
    expect(check(form({ lines: [{ account: '160000', debit: '1', credit: '', memo: '' }, { account: '310100', debit: '', credit: '1', memo: '' }] })).join()).toMatch(/group/);
    expect(check(form({ lines: [{ account: '160200', debit: 'abc', credit: '', memo: '' }, { account: '310100', debit: '', credit: '1', memo: '' }] })).join()).toMatch(/valid amount/);
    expect(check(form({ narration: ' ' })).join()).toMatch(/Narration/);
  });
});

describe('framework metadata used by the account form', () => {
  it('offers only type-compatible lines', () => {
    for (const fw of FRAMEWORK_IDS) {
      for (const type of ['ASSET', 'LIABILITY', 'EQUITY', 'INCOME', 'EXPENSE']) {
        const opts = lineOptionsForType(fw, type);
        expect(opts.length).toBeGreaterThan(0);
        opts.forEach((o) => expect(keyMatchesType(fw, o.key, type)).toBe(true));
      }
    }
  });
});

describe('api client', () => {
  afterEach(() => vi.unstubAllGlobals());
  const stub = (res) => vi.stubGlobal('fetch', vi.fn(async () => res));

  it('builds query strings without empty values', () => {
    expect(qs({ a: 'x', b: '', c: undefined, d: null, e: 1 })).toBe('?a=x&e=1');
    expect(qs({})).toBe('');
  });
  it('maps server validation errors to ApiError.errors', async () => {
    stub({ ok: false, status: 422, json: async () => ({ errors: ['Entry is out of balance', 'Narration is required.'] }) });
    const err = await request('POST', '/entries', {}).catch((e) => e);
    expect(err).toBeInstanceOf(ApiError);
    expect(err.status).toBe(422);
    expect(err.errors).toEqual(['Entry is out of balance', 'Narration is required.']);
  });
  it('reports an unreachable server clearly', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => { throw new TypeError('network'); }));
    const err = await request('GET', '/accounts').catch((e) => e);
    expect(err.errors[0]).toMatch(/Cannot reach/);
  });
  it('handles 204 and non-JSON error bodies', async () => {
    stub({ ok: true, status: 204 });
    expect(await request('POST', '/x', {})).toBeNull();
    stub({ ok: false, status: 502, json: async () => { throw new Error('html'); } });
    expect((await request('GET', '/x').catch((e) => e)).errors[0]).toMatch(/HTTP 502/);
  });
});

describe('company-aware api calls', () => {
  afterEach(() => vi.unstubAllGlobals());
  const capture = () => {
    const calls = [];
    vi.stubGlobal('fetch', vi.fn(async (url, init) => { calls.push({ url, method: init.method, body: init.body }); return { ok: true, status: 200, json: async () => ({}) }; }));
    return calls;
  };

  it('sends the company code with every read and write', async () => {
    const calls = capture();
    const { api } = await import('../../../api.js');
    await api.entries('2000');
    await api.trialBalance('2000', 'IND_AS', '2027-03-31', 'GROUP');
    await api.openItems('2000', 'AR', '', false);
    await api.postEntry({ companyCode: '2000', lines: [] });
    await api.setPeriod('2000', '2026-05', 'CLOSED');
    await api.yearEndClose('2000', 2026);
    expect(calls[0].url).toBe('/api/finance/entries?company=2000');
    expect(calls[1].url).toBe('/api/finance/trial-balance?company=2000&framework=IND_AS&asOf=2027-03-31&basis=GROUP');
    expect(calls[2].url).toBe('/api/finance/subledger/open-items?company=2000&type=AR');
    expect(JSON.parse(calls[3].body).companyCode).toBe('2000');
    expect(JSON.parse(calls[4].body)).toEqual({ companyCode: '2000', status: 'CLOSED' });
    expect(calls[5].url).toBe('/api/finance/period-end/year-end/close');
    expect(JSON.parse(calls[5].body)).toEqual({ companyCode: '2000', fiscalYear: 2026 });
  });
});

describe('currency-aware amounts and fiscal years', () => {
  it('parses to the minor units of the currency', () => {
    expect(parseAmount('100', 0)).toBe(100);
    expect(parseAmount('100.5', 0)).toBeNaN();
    expect(parseAmount('1.234', 3)).toBe(1234);
    expect(parseAmount('83.25')).toBe(8325);
  });
  it('computes fiscal year bounds for any start month', async () => {
    const { fyStart, fyEnd } = await import('../dates.js');
    expect([fyStart(2026), fyEnd(2026)]).toEqual(['2026-04-01', '2027-03-31']);
    expect([fyStart(2026, 1), fyEnd(2026, 1)]).toEqual(['2026-01-01', '2026-12-31']);
    expect([fyStart(2026, 10), fyEnd(2026, 10)]).toEqual(['2026-10-01', '2027-09-30']);
    expect(fyEnd(2027, 3)).toBe('2028-02-29');
  });
  it('does not insist on equal debits and credits across currencies (the server converts)', () => {
    const accounts = [{ code: '160200', group: false, active: true }, { code: '310100', group: false, active: true }];
    const periods = [{ id: '2026-11', status: 'OPEN' }];
    const form = { date: '2026-11-05', narration: 'x', localCurrency: 'INR', lines: [
      { account: '160200', debit: '100', credit: '', memo: '', currency: 'USD' }, { account: '310100', debit: '', credit: '8325', memo: '', currency: '' }] };
    expect(draftProblems(toDraft(form, { USD: 2, INR: 2 }), accounts, periods)).toEqual([]);
    form.lines[1].currency = 'USD';
    expect(draftProblems(toDraft(form, { USD: 2 }), accounts, periods).join()).toMatch(/not equal/);
  });
});
