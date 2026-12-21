import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { getToken, clearSession } from './session.js';

const BASE = import.meta.env.VITE_API_BASE ?? '/api/finance';

export class ApiError extends Error {
  constructor(errors, status, requestId) {
    super(errors.join('; '));
    this.errors = errors;
    this.status = status;
    this.requestId = requestId ?? null;
  }
}

/** Authenticated call to any API path (for example '/api/iam/users'). Sends the bearer token; a 401 ends the session. */
export async function http(method, path, body) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const token = getToken();
  if (token) headers.Authorization = `Bearer ${token}`;
  let res;
  try {
    res = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  } catch {
    throw new ApiError(['Cannot reach the AlphaVyne server. Is the backend running?'], 0);
  }
  if (res.status === 204) return null;
  let data = null;
  try { data = await res.json(); } catch { /* non-JSON body */ }
  if (res.status === 401 && token) clearSession();
  if (!res.ok) {
    // PLATFORM-066: the correlation id is in the X-Request-Id header and in the error body; a server error shows it so the user can quote it to support.
    const requestId = data?.requestId ?? res.headers?.get?.('X-Request-Id') ?? null;
    const errors = data?.errors ?? [`Request failed (HTTP ${res.status}).`];
    throw new ApiError(res.status >= 500 && requestId ? [...errors, `Reference for support: ${requestId}`] : errors, res.status, requestId);
  }
  return data;
}

/** Finance-module call: path is relative to the finance API base. */
export const request = (method, path, body) => http(method, BASE + path, body);

export const qs = (o) => {
  const p = new URLSearchParams();
  for (const [k, v] of Object.entries(o)) if (v !== undefined && v !== null && v !== '') p.set(k, v);
  const s = p.toString();
  return s ? `?${s}` : '';
};

// Any successful write bumps the revision; mounted queries refetch.
let revision = 0;
const subs = new Set();
const subscribe = (f) => { subs.add(f); return () => subs.delete(f); };
const getRevision = () => revision;
export const invalidate = () => { revision += 1; subs.forEach((f) => f()); };

export const write = async (method, path, body) => {
  const r = await request(method, path, body);
  invalidate();
  return r;
};

/** Platform write: any API path, bumps the revision so mounted queries refetch. */
export const send = async (method, path, body) => {
  const r = await http(method, path, body);
  invalidate();
  return r;
};

export const api = {
  companies: () => request('GET', '/companies'),
  enableCompany: (c) => write('POST', '/companies', c),
  setRetainedEarnings: (company, account) => write('PUT', `/companies/${encodeURIComponent(company)}/retained-earnings`, { account }),
  assignAccounts: (company, accounts) => write('POST', `/companies/${encodeURIComponent(company)}/accounts`, { accounts }),
  accounts: (company) => request('GET', `/accounts${qs({ company })}`),
  addAccount: (a) => write('POST', '/accounts', a),
  periods: (company) => request('GET', `/periods${qs({ company })}`),
  setPeriod: (company, id, status) => write('POST', `/periods/${encodeURIComponent(id)}/status`, { companyCode: company, status }),
  addFiscalYear: (company, startYear) => write('POST', '/fiscal-years', { companyCode: company, startYear }),
  entries: (company) => request('GET', `/entries${qs({ company })}`),
  postEntry: (d) => write('POST', '/entries', d),
  reverseEntry: (company, number, reason, date) => write('POST', '/entries/reverse', { companyCode: company, number, reason, date }),
  trialBalance: (company, framework, asOf, basis) => request('GET', `/trial-balance${qs({ company, framework, asOf, basis })}`),
  generalLedger: (company, framework, account, from, to) => request('GET', `/general-ledger${qs({ company, framework, account, from, to })}`),
  balanceSheet: (company, framework, asOf) => request('GET', `/statements/balance-sheet${qs({ company, framework, asOf })}`),
  incomeStatement: (company, framework, from, to) => request('GET', `/statements/income-statement${qs({ company, framework, from, to })}`),
  comparativeIncome: (company, framework, from, to, priorFrom, priorTo) => request('GET', `/statements/income-statement/comparative${qs({ company, framework, from, to, priorFrom, priorTo })}`),
  comparativeBalance: (company, framework, asOf, priorAsOf) => request('GET', `/statements/balance-sheet/comparative${qs({ company, framework, asOf, priorAsOf })}`),
  cashFlow: (company, framework, from, to) => request('GET', `/statements/cash-flow${qs({ company, framework, from, to })}`),
  drillDown: (company, framework, key, from, to) => request('GET', `/statements/drill-down${qs({ company, framework, key, from, to })}`),
  integrity: (company) => request('GET', `/integrity${qs({ company })}`),
  audit: () => request('GET', '/audit'),

  // account determination (Admin Console) and the posting simulator
  events: () => request('GET', '/determination/events'),
  rules: (event) => request('GET', `/determination/rules${qs({ event })}`),
  createRule: (r) => write('POST', '/determination/rules', r),
  updateRule: (id, r) => write('PUT', `/determination/rules/${id}`, r),
  simulate: (r) => request('POST', '/determination/simulate', r),

  // AP / AR sub-ledger
  openItems: (company, type, partner, all) => request('GET', `/subledger/open-items${qs({ company, type, partner, all: all ? 'true' : '' })}`),
  clearItems: (company, itemIds, note) => write('POST', '/subledger/clear', { companyCode: company, itemIds, note }),
  reconciliation: (company) => request('GET', `/subledger/reconciliation${qs({ company })}`),

  // period end
  yearEndPreview: (company, fy) => request('GET', `/period-end/year-end/preview${qs({ company, fy })}`),
  yearEndClosed: (company) => request('GET', `/period-end/year-end/closed${qs({ company })}`),
  carryForward: (company, fy, framework) => request('GET', `/period-end/year-end/carry-forward${qs({ company, fy, framework })}`),
  yearEndClose: (company, fiscalYear) => write('POST', '/period-end/year-end/close', { companyCode: company, fiscalYear }),
  revaluationPreview: (company, asOf) => request('GET', `/period-end/revaluation/preview${qs({ company, asOf })}`),
  revaluationRun: (company, asOf) => write('POST', '/period-end/revaluation/run', { companyCode: company, asOf }),

  // document flow (platform.documents)
  documentFlow: (type, id) => http('GET', `/api/documents/flow${qs({ type, id })}`),
};

/**
 * Fetches on mount, when `deps` change and after any write. Data from a previous `deps` set is never
 * shown (so switching framework cannot flash the other framework's numbers); a refetch after a write
 * keeps the old data on screen until the new data arrives.
 */
export function useQuery(fetcher, deps = []) {
  const rev = useSyncExternalStore(subscribe, getRevision);
  const key = JSON.stringify(deps);
  const [state, setState] = useState({ key, data: null, error: null });
  const fetcherRef = useRef(fetcher);
  fetcherRef.current = fetcher;

  useEffect(() => {
    let live = true;
    fetcherRef.current()
      .then((data) => live && setState({ key, data, error: null }))
      .catch((error) => live && setState((s) => ({ key, data: s.key === key ? s.data : null, error })));
    return () => { live = false; };
  }, [rev, key]);

  const current = state.key === key;
  return {
    data: current ? state.data : null,
    error: current ? state.error : null,
    loading: !current || (state.data === null && state.error === null),
  };
}
