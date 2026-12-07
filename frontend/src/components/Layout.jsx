import { NavLink, Outlet } from 'react-router-dom';
import { useView } from '../modules/finance/hooks.jsx';
import { api, useQuery } from '../api.js';
import { Errors } from './ui.jsx';
import { FRAMEWORKS, FRAMEWORK_IDS } from '../modules/finance/frameworks.js';
import { fyLabel } from '../modules/finance/dates.js';
import { useAuth } from '../platform/Auth.jsx';
import TopBar from '../platform/TopBar.jsx';

// [path, label, exact-match, permission required to see the link]
const FIN_NAV = [
  ['/finance', 'Dashboard', true, 'fi.account.read'],
  ['/finance/accounts', 'Chart of accounts', false, 'fi.account.read'],
  ['/finance/journal/new', 'Post journal entry', false, 'fi.journal.post'],
  ['/finance/journal', 'Journal register', true, 'fi.journal.read'],
  ['/finance/ledger', 'General ledger', false, 'fi.report.read'],
  ['/finance/trial-balance', 'Trial balance', false, 'fi.report.read'],
  ['/finance/statements', 'Financial statements', false, 'fi.report.read'],
  ['/finance/periods', 'Fiscal periods', false, 'fi.period.read'],
  ['/finance/receivables', 'Customer open items', false, 'fi.open_item.read'],
  ['/finance/ageing/ar', 'Receivables ageing', false, 'fi.open_item.read'],
  ['/finance/ageing/ap', 'Payables ageing', false, 'fi.open_item.read'],
  ['/finance/statement', 'Customer statement', false, 'fi.open_item.read'],
  ['/finance/payables', 'Vendor open items', false, 'fi.open_item.read'],
  ['/finance/reconciliation', 'Sub-ledger reconciliation', false, 'fi.reconciliation.read'],
  ['/finance/period-end', 'Period end', false, 'fi.year_end.read'],
  ['/finance/docs/closerun', 'Close checklists', false, 'fi.closerun.read'],
  ['/finance/docs/parkjv', 'Parked journals', false, 'fi.parkjv.read'],
  ['/finance/docs/payrun', 'Payment runs', false, 'fi.payrun.read'],
  ['/finance/docs/custreceipt', 'Customer receipts', false, 'fi.custreceipt.read'],
  ['/finance/docs/bankstmt', 'Bank statements', false, 'fi.bankstmt.read'],
  ['/finance/docs/vendstmt', 'Vendor statements', false, 'fi.vendstmt.read'],
  ['/finance/docs/dunningrun', 'Dunning runs', false, 'fi.dunningrun.read'],
  ['/finance/treasury', 'Treasury cash position', false, 'fi.treasury.read'],
  ['/finance/docs/icelim', 'Intercompany eliminations', false, 'fi.icelim.read'],
  ['/finance/tax', 'Tax engine', false, 'fi.tax.read'],
  ['/finance/docs/taxinbound', 'Inbound tax documents', false, 'fi.taxinbound.read'],
  ['/finance/docs/taxreq', 'Tax service requests', false, 'fi.taxreq.read'],
  ['/finance/docs/asset', 'Fixed assets', false, 'fi.asset.read'],
  ['/finance/asset-register', 'Asset register', false, 'fi.assetregister.read'],
  ['/finance/docs/deprun', 'Depreciation runs', false, 'fi.deprun.read'],
  ['/finance/asset-classes', 'Asset classes', false, 'fi.assetclass.read'],
];

export default function Layout() {
  const { can } = useAuth();
  const { framework, setFramework, fy, setFy, years, status, error, company, setCompany, companies } = useView();
  const integrity = useQuery(() => (can('fi.integrity.read') && company ? api.integrity(company) : Promise.resolve(null)), [company]);
  const chain = integrity.data;

  return (
    <div className="shell">
      <aside className="sidebar">
        <div className="brand">
          <div className="brand-mark">AV</div>
          <div><div className="brand-name">AlphaVyne</div><div className="brand-tag">The AI-Native ERP</div></div>
        </div>
        <nav aria-label="Finance">
          <div className="nav-title">Finance (FI)</div>
          {FIN_NAV.filter(([, , , perm]) => can(perm)).map(([to, label, end]) => (
            <NavLink key={to} to={to} end={!!end} className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>{label}</NavLink>
          ))}
        </nav>
        <div className="sidebar-foot">Alphaxine Solutions Pvt Ltd<br />Spring Boot + PostgreSQL</div>
      </aside>
      <div className="main">
        <TopBar title="Finance">
          <div className="seg" role="group" aria-label="Reporting framework">
            {FRAMEWORK_IDS.map((id) => (
              <button key={id} className={framework === id ? 'on' : ''} aria-pressed={framework === id} onClick={() => setFramework(id)}>
                {FRAMEWORKS[id].name}
              </button>
            ))}
          </div>
          <label className="inline">
            <span className="muted">Company code</span>
            <select value={company} onChange={(e) => setCompany(e.target.value)} aria-label="Company code">
              {companies.map((c) => <option key={c.code} value={c.code}>{c.code} ({c.localCurrency})</option>)}
            </select>
          </label>
          <label className="inline">
            <span className="muted">Fiscal year</span>
            <select value={fy} onChange={(e) => setFy(Number(e.target.value))}>
              {years.map((y) => <option key={y} value={y}>{fyLabel(y)}</option>)}
            </select>
          </label>
          {can('fi.integrity.read') && (chain ? (
            <span className={`pill ${chain.ok ? 'ok' : 'bad'}`} title={chain.ok ? `${chain.checked} entries verified (SHA-256 chain)` : `${chain.reason} at ${chain.brokenAt}`}>
              {chain.ok ? `Ledger integrity verified · ${chain.checked} entries` : `INTEGRITY FAILURE at ${chain.brokenAt}`}
            </span>
          ) : <span className="pill">Verifying ledger…</span>)}
        </TopBar>
        <main className="content">
          {status === 'ready' ? <Outlet /> : status === 'no-company'
            ? <div className="empty">Finance is not set up for any company code you may access. An administrator can switch it on under Admin Console, Finance setup.</div>
            : status === 'error'
            ? <Errors errors={error?.errors ?? [String(error)]} title="Cannot connect to the AlphaVyne server" />
            : <div className="empty">Loading…</div>}
        </main>
      </div>
    </div>
  );
}
