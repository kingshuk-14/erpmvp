import { Outlet } from 'react-router-dom';
import { useView } from '../modules/finance/hooks.jsx';
import { api, useQuery } from '../api.js';
import { ErrorState, NotConfigured, SkeletonBlock } from './States.jsx';
import { FRAMEWORKS, FRAMEWORK_IDS } from '../modules/finance/frameworks.js';
import { fyLabel } from '../modules/finance/dates.js';
import { useAuth } from '../platform/Auth.jsx';
import { W3_FI_NAV } from '../modules/w3/fiSpecs.js';
import { W3_FI_ACTION_NAV } from '../modules/w3/fiActions.jsx';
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
  ['/finance/management-pack', 'Management pack', 'fi.report.read', false, undefined, 'Reports'],
  ['/finance/ledger-reconciliation', 'Ind AS / US GAAP reconciliation', 'fi.report.read', false, undefined, 'Reports'],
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
  ['/finance/payment-review', 'Payment proposal review', 'fi.payrun.read', false, undefined, 'Payables'],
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
  ['/finance/asset-schedule', 'Depreciation schedule', 'fi.assetschedule.read', false, undefined, 'Assets'],
  ['/finance/asset-forecast', 'Depreciation forecast', 'fi.assetschedule.read', false, undefined, 'Assets'],
  ['/finance/due-schedule', 'Due schedule by payment term', 'fi.terms.read', false, undefined, 'Payables'],
  ['/finance/accrual-report', 'Accruals and deferrals report', 'fi.accrualreport.read', false, undefined, 'Period end'],
  ['/finance/dimension-pl', 'Profit and loss by dimension', 'fi.ledgerdim.read', false, undefined, 'Reports'],
  ['/finance/dimension-tb', 'Trial balance by dimension', 'fi.ledgerdim.read', false, undefined, 'Reports'],
  ['/finance/balance-by-period', 'Balance by period', 'fi.balancebyperiod.read', false, undefined, 'Receivables'],
  ['/finance/budget-actual', 'G/L budget against actual', 'fi.glbudgetreport.read', false, undefined, 'Reports'],
  ['/finance/regrouping', 'Regrouping of receivables and payables', 'fi.regrouping.read', false, undefined, 'Period end'],
  ['/finance/bank-gl-items', 'Bank G/L items to clear', 'fi.bankglitems.read', false, undefined, 'Cash and reconciliation'],
  ['/finance/report-writer', 'Saved reports', 'fi.reportwriter.run', false, undefined, 'Reports'],
  ['/finance/report-list', 'List of saved reports', 'fi.reportwriter.run', false, undefined, 'Reports'],
  ['/finance/functional-statement', 'Income statement by function', 'fi.functionalstatement.read', false, undefined, 'Reports'],
  ['/finance/number-ranges', 'Journal number ranges', 'fi.numberranges.read', false, undefined, 'Period end'],
  ['/finance/report-pack', 'Report pack', 'fi.reportwriter.run', false, undefined, 'Reports'],
  ['/finance/asset-groups', 'Group assets', 'fi.assetgroups.read', false, undefined, 'Reports'],
  ['/finance/grir-clearing', 'GR/IR clearing', 'fi.grirproposal.read', false, undefined, 'Period end'],
  ['/finance/docs/deparearun', 'Depreciation area runs', 'fi.deparearun.read', false, undefined, 'Assets'],
  ['/finance/docs/auc', 'Assets under construction (documents)', 'fi.auc.read', false, undefined, 'Assets'],
  ['/finance/docs/assetretire', 'Asset retirements', 'fi.assetretire.read', false, undefined, 'Assets'],
  ['/finance/docs/assetimpair', 'Asset impairments and revaluations', 'fi.assetimpair.read', false, undefined, 'Assets'],
  ['/finance/docs/lease', 'Leases', 'fi.lease.read', false, undefined, 'Assets'],
  ['/finance/docs/ledgeradj', 'Ledger adjustments', 'fi.ledgeradj.read', false, undefined, 'Reports'],
  ['/finance/docs/advreceipt', 'Customer advance receipts', 'fi.advreceipt.read', false, undefined, 'Receivables'],
  ['/finance/docs/payrolljrn', 'Payroll journals', 'fi.payrolljrn.read', false, undefined, 'Journals'],
  ['/finance/docs/netting', 'Partner netting', 'fi.netting.read', false, undefined, 'Payables'],
  ['/finance/docs/ccjournal', 'Cross-company journals', 'fi.ccjournal.read', false, undefined, 'Journals'],
  ['/finance/docs/payfile', 'Payment files (documents)', 'fi.payfile.read', false, undefined, 'Bank'],
  ['/finance/docs/vamatch', 'Virtual account matches', 'fi.vamatch.read', false, undefined, 'Bank'],
  ['/finance/docs/statwork', 'Statutory workings (documents)', 'fi.statwork.read', false, undefined, 'Tax'],
  ['/finance/docs/archivemanifest', 'Archive manifests', 'fi.archivemanifest.read', false, undefined, 'Reports'],
  ['/finance/ecl', 'Expected credit loss', 'fi.ecl.read', false, undefined, 'Reports'],
  ['/finance/overdue-interest', 'Interest on overdue items', 'fi.overdueinterest.read', false, undefined, 'Reports'],
  ['/finance/asset-inventory', 'Asset inventory', 'fi.assetinventory.read', false, undefined, 'Reports'],
  ['/finance/mass-change', 'Mass change of accounts', 'fi.account.massupdate', false, undefined, 'Master data'],
  ['/finance/copy-assignment', 'Copy of account assignment', 'fi.account.massupdate', false, undefined, 'Master data'],
  ['/finance/journal-copy', 'Copy of a journal', 'fi.journalcopy.read', false, undefined, 'Reports'],
  ['/finance/account-groups', 'Account group check', 'fi.accountgroup.read', false, undefined, 'Reports'],
  ['/finance/ic-reconciliation', 'Intercompany reconciliation', 'fi.icrecon.read', false, undefined, 'Period end'],
  ['/finance/scheduled-reports', 'Scheduled reports', 'fi.scheduledreport.read', false, undefined, 'Reports'],
  ['/finance/report-download', 'Download a report', 'fi.scheduledreport.read', false, undefined, 'Reports'],
  ['/finance/cheque-register', 'Cheque register', 'fi.chequeregister.read', false, undefined, 'Payables'],
  ['/finance/docs/cheque', 'Cheques', 'fi.cheque.read', false, undefined, 'Payables'],
  ['/finance/docs/journaltemplate', 'Journal templates', 'fi.journaltemplate.read', false, undefined, 'Reports'],
  ['/finance/collections', 'Collector worklist', 'fi.collections.read', false, undefined, 'Receivables'],
  ['/finance/docs/dispute', 'Customer disputes', 'fi.dispute.read', false, undefined, 'Receivables'],
  ['/finance/docs/promise', 'Promises to pay', 'fi.promise.read', false, undefined, 'Receivables'],
  ['/finance/docs/collact', 'Collection activities', 'fi.collact.read', false, undefined, 'Receivables'],
  ['/finance/print/statement', 'Customer statement (PDF)', 'fi.output.print', false, undefined, 'Receivables'],
  ['/finance/print/voucher', 'Journal voucher (PDF)', 'fi.output.print', false, undefined, 'Reports'],
  ['/finance/print/financial-statements', 'Financial statements (PDF)', 'fi.output.print', false, undefined, 'Reports'],
  ['/finance/posting-controls', 'Posting controls', 'fi.postingcontrol.read', false, undefined, 'Reports'],
  ['/finance/docs/nonpo_invoice', 'Vendor invoices without PO', 'fi.nonpo_invoice.read', false, undefined, 'Payables'],
  ['/finance/docs/vendor_memo', 'Vendor credit and debit memos', 'fi.vendor_memo.read', false, undefined, 'Payables'],
  ['/finance/docs/vendor_pay', 'Vendor payments and advances', 'fi.vendor_pay.read', false, undefined, 'Payables'],
  ['/finance/docs/vendor_bank_change', 'Vendor bank change requests', 'fi.vendor_bank_change.read', false, undefined, 'Payables'],
  ['/finance/ap-ageing', 'Vendor ageing (MSME)', 'fi.apreport.read', false, undefined, 'Payables'],
  ['/finance/ap-advances', 'Open vendor advances', 'fi.apreport.read', false, undefined, 'Payables'],
  ['/finance/docs/expense_claim', 'Expense claims', 'fi.expense_claim.read', false, undefined, 'Payables'],
  ['/finance/expense-claim-status', 'Expense claim status', 'fi.apreport.read', false, undefined, 'Payables'],
  ['/finance/gst-status', 'GST determination status', 'fi.gst.read', false, undefined, 'Tax'],
  ['/finance/gst-itc', 'Input tax credit workings', 'fi.gstreport.read', false, undefined, 'Tax'],
  ['/finance/gst-liability', 'Tax liability register', 'fi.gstreport.read', false, undefined, 'Tax'],
  ['/finance/asset-classes', 'Asset classes', 'fi.assetclass.read', false, undefined, 'Assets'],
  ...W3_FI_NAV.map(([path, , label, perm, group]) => [path, label, perm, false, undefined, group]),   // gap wave 3 report pages
  ...W3_FI_ACTION_NAV.map(([path, , label, perm, group]) => [path, label, perm, false, undefined, group]),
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
