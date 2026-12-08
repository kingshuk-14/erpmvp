import { Outlet } from 'react-router-dom';
import { useView } from '../modules/finance/hooks.jsx';
import { api, useQuery } from '../api.js';
import { ErrorState, NotConfigured, SkeletonBlock } from './States.jsx';
import { FRAMEWORKS, FRAMEWORK_IDS } from '../modules/finance/frameworks.js';
import { fyLabel } from '../modules/finance/dates.js';
import { useAuth } from '../platform/Auth.jsx';
import AppShell from '../shell/AppShell.jsx';

// [path, label, permission needed to see the link, exact-match, icon, group]
const FIN_NAV = [
  ['/finance', 'Dashboard', 'fi.account.read', true, undefined, 'Overview'],
  ['/finance/accounts', 'Chart of accounts', 'fi.account.read', false, undefined, 'Accounting'],
  ['/finance/journal/new', 'Post journal entry', 'fi.journal.post', false, undefined, 'Accounting'],
  ['/finance/journal', 'Journal register', 'fi.journal.read', true, undefined, 'Accounting'],
  ['/finance/ledger', 'General ledger', 'fi.report.read', false, undefined, 'Reports'],
  ['/finance/trial-balance', 'Trial balance', 'fi.report.read', false, undefined, 'Reports'],
  ['/finance/statements', 'Financial statements', 'fi.report.read', false, undefined, 'Reports'],
  ['/finance/periods', 'Fiscal periods', 'fi.period.read', false, undefined, 'Period end'],
  ['/finance/receivables', 'Customer open items', 'fi.open_item.read', false, undefined, 'Receivables'],
  ['/finance/ageing/ar', 'Receivables ageing', 'fi.open_item.read', false, undefined, 'Receivables'],
  ['/finance/ageing/ap', 'Payables ageing', 'fi.open_item.read', false, undefined, 'Receivables'],
  ['/finance/statement', 'Customer statement', 'fi.open_item.read', false, undefined, 'Receivables'],
  ['/finance/payables', 'Vendor open items', 'fi.open_item.read', false, undefined, 'Payables'],
  ['/finance/reconciliation', 'Sub-ledger reconciliation', 'fi.reconciliation.read', false, undefined, 'Cash and reconciliation'],
  ['/finance/period-end', 'Period end', 'fi.year_end.read', false, undefined, 'Period end'],
  ['/finance/docs/closerun', 'Close checklists', 'fi.closerun.read', false, undefined, 'Period end'],
  ['/finance/docs/parkjv', 'Parked journals', 'fi.parkjv.read', false, undefined, 'Period end'],
  ['/finance/docs/payrun', 'Payment runs', 'fi.payrun.read', false, undefined, 'Payables'],
  ['/finance/docs/custreceipt', 'Customer receipts', 'fi.custreceipt.read', false, undefined, 'Receivables'],
  ['/finance/docs/bankstmt', 'Bank statements', 'fi.bankstmt.read', false, undefined, 'Cash and reconciliation'],
  ['/finance/docs/vendstmt', 'Vendor statements', 'fi.vendstmt.read', false, undefined, 'Payables'],
  ['/finance/docs/dunningrun', 'Dunning runs', 'fi.dunningrun.read', false, undefined, 'Receivables'],
  ['/finance/treasury', 'Treasury cash position', 'fi.treasury.read', false, undefined, 'Cash and reconciliation'],
  ['/finance/docs/icelim', 'Intercompany eliminations', 'fi.icelim.read', false, undefined, 'Cash and reconciliation'],
  ['/finance/tax', 'Tax engine', 'fi.tax.read', false, undefined, 'Tax'],
  ['/finance/tds', 'TDS receivable', 'fi.tds.read', false, undefined, 'Tax'],
  ['/finance/docs/tdsentry', 'TDS entries', 'fi.tdsentry.read', false, undefined, 'Tax'],
  ['/finance/docs/tdswriteoff', 'TDS write-offs', 'fi.tdswriteoff.read', false, undefined, 'Tax'],
  ['/finance/docs/tdschallan', 'TDS challans', 'fi.tdschallan.read', false, undefined, 'Tax'],
  ['/finance/docs/taxinbound', 'Inbound tax documents', 'fi.taxinbound.read', false, undefined, 'Tax'],
  ['/finance/docs/taxreq', 'Tax service requests', 'fi.taxreq.read', false, undefined, 'Tax'],
  ['/finance/docs/asset', 'Fixed assets', 'fi.asset.read', false, undefined, 'Assets'],
  ['/finance/asset-register', 'Asset register', 'fi.assetregister.read', false, undefined, 'Assets'],
  ['/finance/docs/deprun', 'Depreciation runs', 'fi.deprun.read', false, undefined, 'Assets'],
  ['/finance/asset-classes', 'Asset classes', 'fi.assetclass.read', false, undefined, 'Assets'],
];

export default function Layout() {
  const { can } = useAuth();
  const { framework, setFramework, fy, setFy, years, status, error, company, setCompany, companies } = useView();
  const integrity = useQuery(() => (can('fi.integrity.read') && company ? api.integrity(company) : Promise.resolve(null)), [company]);
  const chain = integrity.data;

  const toolbar = (
    <>
      <div className="seg" role="group" aria-label="Reporting framework">
        {FRAMEWORK_IDS.map((id) => (
          <button key={id} className={framework === id ? 'on' : ''} aria-pressed={framework === id} onClick={() => setFramework(id)}>{FRAMEWORKS[id].name}</button>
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
    </>
  );
  return (
    <AppShell module={{ title: 'Finance', root: '/finance' }} nav={FIN_NAV} tag="Alphaxine Solutions Pvt Ltd" toolbar={toolbar}>
      {status === 'ready' ? <Outlet /> : status === 'no-company'
        ? <NotConfigured title="Finance is not set up">Finance is not set up for any company code you may access. An administrator can switch it on under Admin Console, Finance setup.</NotConfigured>
        : status === 'error'
        ? <ErrorState title="Cannot connect to the AlphaVyne server" errors={error?.errors ?? [String(error)]} />
        : <SkeletonBlock lines={4} h={20} />}
    </AppShell>
  );
}
