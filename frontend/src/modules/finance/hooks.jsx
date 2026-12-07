import { createContext, useCallback, useContext, useMemo, useState } from 'react';
import { api, useQuery } from '../../api.js';
import { fiscalYearOf, fyEnd, fyStart, todayISO } from './dates.js';

const Ctx = createContext(null);
export const useView = () => useContext(Ctx);

const pref = (k, d) => { try { return localStorage.getItem(`alphavyne.ui.${k}`) ?? d; } catch { return d; } };
const savePref = (k, v) => { try { localStorage.setItem(`alphavyne.ui.${k}`, v); } catch { /* ignore */ } };

/** View state of the Finance module: company code (every call is per company), reporting framework and fiscal year. */
export function ViewProvider({ children }) {
  const companies = useQuery(api.companies, []);
  const [companyPref, setCompanyPref] = useState(() => pref('company', ''));
  const list = useMemo(() => companies.data ?? [], [companies.data]);
  const company = list.find((c) => c.code === companyPref)?.code ?? list[0]?.code ?? '';
  const current = list.find((c) => c.code === company);
  const currency = current?.localCurrency ?? '';
  const groupCurrency = current?.groupCurrency ?? '';
  const fyStartMonth = current?.fyStartMonth ?? 4;

  const periods = useQuery(() => (company ? api.periods(company) : Promise.resolve([])), [company]);
  const years = useMemo(() => [...new Set((periods.data ?? []).map((p) => p.fy))].sort(), [periods.data]);
  const [framework, setFw] = useState(() => (pref('framework', 'IND_AS') === 'US_GAAP' ? 'US_GAAP' : 'IND_AS'));
  const [fyPref, setFyPref] = useState(() => Number(pref('fy', fiscalYearOf(todayISO()))));
  const fy = years.includes(fyPref) ? fyPref : years[years.length - 1];

  const setFramework = useCallback((f) => { setFw(f); savePref('framework', f); }, []);
  const setFy = useCallback((y) => { setFyPref(y); savePref('fy', String(y)); }, []);
  const setCompany = useCallback((c) => { setCompanyPref(c); savePref('company', c); }, []);

  const status = companies.error ? 'error' : !companies.data ? 'loading' : list.length === 0 ? 'no-company'
    : periods.error ? 'error' : periods.data ? 'ready' : 'loading';
  const value = {
    status, error: companies.error ?? periods.error, framework, setFramework, fy, setFy, years,
    company, setCompany, companies: list, currency, groupCurrency, fyStartMonth,
    from: fy === undefined ? '' : fyStart(fy, fyStartMonth),
    to: fy === undefined ? '' : fyEnd(fy, fyStartMonth),
  };
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}
