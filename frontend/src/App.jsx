import { lazy, Suspense, useState } from 'react';
import { Routes, Route, Navigate } from 'react-router-dom';
import { ViewProvider } from './modules/finance/hooks.jsx';
import Layout from './components/Layout.jsx';
import Dashboard from './pages/Dashboard.jsx';
import ChartOfAccounts from './pages/ChartOfAccounts.jsx';
import JournalEntry from './pages/JournalEntry.jsx';
import JournalRegister from './pages/JournalRegister.jsx';
import GeneralLedger from './pages/GeneralLedger.jsx';
import TrialBalance from './pages/TrialBalance.jsx';
import Statements from './pages/Statements.jsx';
import Periods from './pages/Periods.jsx';
import OpenItems from './pages/OpenItems.jsx';
import Reconciliation from './pages/Reconciliation.jsx';
import YearEnd from './pages/YearEnd.jsx';
import AccountPrefs from './platform/AccountPrefs.jsx';
import { AuthProvider, Login, OidcCallback, RequireAuth } from './platform/Auth.jsx';
import { isOidcReturn } from './platform/oidc.js';
import { AiProvider } from './platform/AiPanel.jsx';
import Launcher from './platform/Launcher.jsx';
import AdminLayout from './admin/AdminLayout.jsx';
import Organisation from './admin/Organisation.jsx';
import UsersRoles from './admin/UsersRoles.jsx';
import NumberRanges from './admin/NumberRanges.jsx';
import MasterData from './admin/MasterData.jsx';
import FinanceSetup from './admin/FinanceSetup.jsx';
import Determination from './admin/Determination.jsx';
import ModuleConfig, { RefPage } from './admin/RefEditor.jsx';
import ConfigItems from './admin/ConfigItems.jsx';
import ApprovalChains from './admin/ApprovalChains.jsx';
import SodRules from './admin/SodRules.jsx';
import SecurityPolicy from './admin/SecurityPolicy.jsx';
import AiSettings from './admin/AiSettings.jsx';
import AuditViewer from './admin/AuditViewer.jsx';
import CsvImport from './admin/CsvImport.jsx';
import DataMigration from './admin/DataMigration.jsx';
import MailLog from './admin/MailLog.jsx';
import SystemPage from './admin/SystemPage.jsx';
import LogPage from './admin/LogPage.jsx';
import DataProtectionPage from './admin/DataProtectionPage.jsx';
import AccessPage from './admin/AccessPage.jsx';
import MigrationRecon from './admin/MigrationRecon.jsx';
import Approvals from './platform/Approvals.jsx';
import Notifications from './platform/Notifications.jsx';
import PreferencesPage from './platform/PreferencesPage.jsx';
import Planned from './platform/Planned.jsx';
const MmApp = lazy(() => import('./modules/mm/MmApp.jsx'));
const WmApp = lazy(() => import('./modules/wm/WmApp.jsx'));
const SdApp = lazy(() => import('./modules/sd/SdApp.jsx'));
const CrmApp = lazy(() => import('./modules/crm/CrmApp.jsx'));
const PlmApp = lazy(() => import('./modules/plm/PlmApp.jsx'));
const PpApp = lazy(() => import('./modules/pp/PpApp.jsx'));
const QmApp = lazy(() => import('./modules/qm/QmApp.jsx'));
const PmApp = lazy(() => import('./modules/pm/PmApp.jsx'));
import ScanApp from './modules/mobile/ScanApp.jsx';  // eager: the mobile screens must open offline (service worker caches the shell)
import MobileApp from './modules/mobile/MobileApp.jsx';
const PsApp = lazy(() => import('./modules/ps/PsApp.jsx'));
const HcmApp = lazy(() => import('./modules/hcm/HcmApp.jsx'));
import CareerSitePage from './modules/careers/CareerSitePage.jsx';
import OfferPage from './modules/careers/OfferPage.jsx';
import DocumentsPage from './admin/DocumentsPage.jsx';
import { ArchivePage, SecurityEventsPage, RequestsOverduePage } from './admin/W3Pages.jsx';
import { PreboardingPage, OptOutPage } from './modules/careers/PublicTokenPages.jsx';
import { EmergencyAccessPage, InboundPage, LegalHoldsPage, ReadLogPage, ServiceAccountsPage, WebhooksPage } from './admin/W2Pages.jsx';
const DashboardsApp = lazy(() => import('./dashboards/DashboardsApp.jsx'));
import { ToastProvider } from './components/Toast.jsx';
import { SkeletonBlock } from './components/States.jsx';
const CoApp = lazy(() => import('./modules/co/CoApp.jsx'));
const SrcApp = lazy(() => import('./modules/src/SrcApp.jsx'));
const PortalApp = lazy(() => import('./modules/src/PortalApp.jsx'));
const CustomerPortalApp = lazy(() => import('./modules/sd/CustomerPortalApp.jsx'));
import { DocDetail, DocForm, DocList } from './docs/DocPages.jsx';
import { AssetRegister, AgingReport, CustomerStatement, fiExtras } from './modules/finance/FiDocs.jsx';
import { TreasuryPage, TaxPage, TdsPage } from './modules/finance/FiExtPages.jsx';
import { PaymentReviewPage } from './modules/finance/PaymentReview.jsx';
import { a1Page } from './modules/a1/A1Reports.jsx';
const FiAssetSchedule = a1Page('asset-schedule'), FiAssetForecast = a1Page('asset-forecast'), FiDueSchedule = a1Page('due-schedule'), FiAccrualReport = a1Page('accrual-report'), FiDimPl = a1Page('dim-pl'), FiDimTb = a1Page('dim-tb'), FiApAgeing = a1Page('ap-ageing'), FiApAdvances = a1Page('ap-advances'), FiApClaims = a1Page('ap-claims'), FiGstItc = a1Page('gst-itc'), FiGstLiability = a1Page('gst-liability'), FiGstStatus = a1Page('gst-status'), FiPostingControls = a1Page('fi-posting-controls'), FiCollections = a1Page('fi-collections'), FiPrintStatement = a1Page('fi-print-statement'), FiPrintVoucher = a1Page('fi-print-voucher'), FiPrintStatements = a1Page('fi-print-statements');
const FiBalancePeriod = a1Page('fi-balance-period'), FiBudgetActual = a1Page('fi-budget-actual'), FiRegrouping = a1Page('fi-regrouping'), FiCheques = a1Page('fi-cheques');
const FiBankGlItems = a1Page('fi-bank-gl-items'), FiScheduledReports = a1Page('fi-scheduled-reports'), FiReportDownload = a1Page('fi-report-download'), FiJournalCopy = a1Page('fi-journal-copy'), FiIcRecon = a1Page('fi-ic-recon'), FiAccountGroups = a1Page('fi-account-groups');
import { W3_FI_NAV } from './modules/w3/fiSpecs.js';
import { W3_FI_ACTION_NAV, w3ActionPage } from './modules/w3/fiActions.jsx';
const W3_FI_ROUTES = [...W3_FI_NAV.map(([path, key]) => [path, a1Page(key)]), ...W3_FI_ACTION_NAV.map(([path, key]) => [path, w3ActionPage(key)])];   // gap wave 3 Finance pages
const FiReportWriter = a1Page('fi-report-writer'), FiReportList = a1Page('fi-report-list'), FiFunctionalStatement = a1Page('fi-functional-statement'), FiNumberRanges = a1Page('fi-number-ranges'), FiAssetInventory = a1Page('fi-asset-inventory'), FiOverdueInterest = a1Page('fi-overdue-interest'), FiEcl = a1Page('fi-ecl'), FiGrIrClearing = a1Page('fi-grir-clearing'), FiReportPack = a1Page('fi-report-pack'), FiAssetGroups = a1Page('fi-asset-groups'), FiMassChange = a1Page('fi-mass-change'), FiCopyAssignment = a1Page('fi-copy-assignment');   // gap wave 2 (w57)
import { ManagementPackPage } from './modules/finance/ManagementPack.jsx';
import { LedgerReconciliationPage } from './modules/finance/LedgerReconciliation.jsx';

// Finance data is only requested once the user is signed in and may open the module.
const FinanceShell = () => (
  <RequireAuth permission="fi.account.read">
    <ViewProvider><Layout /></ViewProvider>
  </RequireAuth>
);

export default function App() {
  const [returning, setReturning] = useState(() => isOidcReturn());
  if (returning) return <AuthProvider><OidcCallback onDone={() => setReturning(false)} /></AuthProvider>;
  return (
    <AuthProvider>
      <AiProvider>
        <ToastProvider>
        <AccountPrefs />
        <Suspense fallback={<div className="content" role="status" aria-busy="true"><SkeletonBlock lines={5} h={20} /></div>}>
        <Routes>
          <Route path="/login" element={<Login />} />
          <Route path="/careers/:slug" element={<CareerSitePage />} />
          <Route path="/offer/:token" element={<OfferPage />} />
          <Route path="/preboarding/:token" element={<PreboardingPage />} />
          <Route path="/nurture/optout/:token" element={<OptOutPage />} />
          <Route path="/" element={<RequireAuth><Launcher /></RequireAuth>} />
          <Route element={<FinanceShell />}>
            <Route path="/finance" element={<Dashboard />} />
            <Route path="/finance/accounts" element={<ChartOfAccounts />} />
            <Route path="/finance/journal/new" element={<JournalEntry />} />
            <Route path="/finance/journal" element={<JournalRegister />} />
            <Route path="/finance/ledger" element={<GeneralLedger />} />
            <Route path="/finance/trial-balance" element={<TrialBalance />} />
            <Route path="/finance/statements" element={<Statements />} />
            <Route path="/finance/management-pack" element={<ManagementPackPage />} />
            <Route path="/finance/ledger-reconciliation" element={<LedgerReconciliationPage />} />
            <Route path="/finance/periods" element={<Periods />} />
            <Route path="/finance/receivables" element={<OpenItems key="AR" type="AR" />} />
            <Route path="/finance/payables" element={<OpenItems key="AP" type="AP" />} />
            <Route path="/finance/reconciliation" element={<Reconciliation />} />
            <Route path="/finance/period-end" element={<YearEnd />} />
            <Route path="/finance/asset-register" element={<AssetRegister />} />
            <Route path="/finance/treasury" element={<TreasuryPage />} />
            <Route path="/finance/payment-review" element={<PaymentReviewPage />} />
            <Route path="/finance/asset-schedule" element={<FiAssetSchedule />} />
            <Route path="/finance/asset-forecast" element={<FiAssetForecast />} />
            <Route path="/finance/due-schedule" element={<FiDueSchedule />} />
            <Route path="/finance/accrual-report" element={<FiAccrualReport />} />
            <Route path="/finance/dimension-pl" element={<FiDimPl />} />
            <Route path="/finance/dimension-tb" element={<FiDimTb />} />
            <Route path="/finance/posting-controls" element={<FiPostingControls />} />
            <Route path="/finance/collections" element={<FiCollections />} />
            <Route path="/finance/balance-by-period" element={<FiBalancePeriod />} />
            <Route path="/finance/budget-actual" element={<FiBudgetActual />} />
            <Route path="/finance/regrouping" element={<FiRegrouping />} />
            <Route path="/finance/cheque-register" element={<FiCheques />} />
            <Route path="/finance/bank-gl-items" element={<FiBankGlItems />} />
            <Route path="/finance/report-writer" element={<FiReportWriter />} />
            <Route path="/finance/report-list" element={<FiReportList />} />
            <Route path="/finance/functional-statement" element={<FiFunctionalStatement />} />
            <Route path="/finance/number-ranges" element={<FiNumberRanges />} />
            <Route path="/finance/report-pack" element={<FiReportPack />} />
            <Route path="/finance/asset-groups" element={<FiAssetGroups />} />
            <Route path="/finance/grir-clearing" element={<FiGrIrClearing />} />
            <Route path="/finance/ecl" element={<FiEcl />} />
            {W3_FI_ROUTES.map(([path, Page]) => <Route key={path} path={path} element={<Page />} />)}
            <Route path="/finance/overdue-interest" element={<FiOverdueInterest />} />
            <Route path="/finance/asset-inventory" element={<FiAssetInventory />} />
            <Route path="/finance/mass-change" element={<FiMassChange />} />
            <Route path="/finance/copy-assignment" element={<FiCopyAssignment />} />
            <Route path="/finance/journal-copy" element={<FiJournalCopy />} />
            <Route path="/finance/ic-reconciliation" element={<FiIcRecon />} />
            <Route path="/finance/account-groups" element={<FiAccountGroups />} />
            <Route path="/finance/scheduled-reports" element={<FiScheduledReports />} />
            <Route path="/finance/report-download" element={<FiReportDownload />} />
            <Route path="/finance/print/statement" element={<FiPrintStatement />} />
            <Route path="/finance/print/voucher" element={<FiPrintVoucher />} />
            <Route path="/finance/print/financial-statements" element={<FiPrintStatements />} />
            <Route path="/finance/ap-ageing" element={<FiApAgeing />} />
            <Route path="/finance/ap-advances" element={<FiApAdvances />} />
            <Route path="/finance/expense-claim-status" element={<FiApClaims />} />
            <Route path="/finance/gst-itc" element={<FiGstItc />} />
            <Route path="/finance/gst-liability" element={<FiGstLiability />} />
            <Route path="/finance/gst-status" element={<FiGstStatus />} />
            <Route path="/finance/tax" element={<TaxPage />} />
            <Route path="/finance/tds" element={<TdsPage />} />
            <Route path="/finance/ageing/ar" element={<AgingReport key="AR" type="AR" />} />
            <Route path="/finance/ageing/ap" element={<AgingReport key="AP" type="AP" />} />
            <Route path="/finance/statement" element={<CustomerStatement />} />
            <Route path="/finance/asset-classes" element={<RefPage module="fi" kind="ASSET_CLASS" title="Asset classes" subtitle="Defaults for depreciation by class; account determination uses the class as material group." />} />
            <Route path="/finance/docs/:kind" element={<DocList module="fi" route="/finance/docs" />} />
            <Route path="/finance/docs/:kind/new" element={<DocForm module="fi" route="/finance/docs" defaults={() => ({ currency: 'INR' })} />} />
            <Route path="/finance/docs/:kind/:number" element={<DocDetail module="fi" route="/finance/docs" extras={fiExtras} />} />
            <Route path="/finance/docs/:kind/:number/edit" element={<DocForm module="fi" route="/finance/docs" />} />
          </Route>
          <Route path="/admin" element={<RequireAuth permission="admin.console.access"><AdminLayout /></RequireAuth>}>
            <Route index element={<Navigate to="organisation" replace />} />
            <Route path="organisation" element={<Organisation />} />
            <Route path="users" element={<UsersRoles />} />
            <Route path="numbering" element={<NumberRanges />} />
            <Route path="masterdata" element={<MasterData />} />
            <Route path="finance" element={<FinanceSetup />} />
            <Route path="determination" element={<Determination />} />
            <Route path="modules" element={<ModuleConfig />} />
            <Route path="config-items" element={<ConfigItems />} />
            <Route path="chains" element={<ApprovalChains />} />
            <Route path="sod" element={<SodRules />} />
            <Route path="security" element={<SecurityPolicy />} />
            <Route path="ai" element={<AiSettings />} />
            <Route path="audit" element={<AuditViewer />} />
            <Route path="import" element={<CsvImport />} />
            <Route path="migration" element={<DataMigration />} />
            <Route path="system" element={<SystemPage />} />
            <Route path="log" element={<LogPage />} />
            <Route path="data-protection" element={<DataProtectionPage />} />
            <Route path="access" element={<AccessPage />} />
            <Route path="mail" element={<MailLog />} />
            <Route path="migration-recon" element={<MigrationRecon />} />
            <Route path="documents" element={<DocumentsPage />} />
            <Route path="service-accounts" element={<ServiceAccountsPage />} />
            <Route path="emergency-access" element={<EmergencyAccessPage />} />
            <Route path="webhooks" element={<WebhooksPage />} />
            <Route path="inbound" element={<InboundPage />} />
            <Route path="legal-holds" element={<LegalHoldsPage />} />
            <Route path="read-log" element={<ReadLogPage />} />
            <Route path="archive" element={<ArchivePage />} />
            <Route path="security-events" element={<SecurityEventsPage />} />
            <Route path="requests-overdue" element={<RequestsOverduePage />} />
            <Route path="privacy/:kind" element={<DocList module="privacy" route="/admin/privacy" />} />
            <Route path="privacy/:kind/new" element={<DocForm module="privacy" route="/admin/privacy" />} />
            <Route path="privacy/:kind/:number" element={<DocDetail module="privacy" route="/admin/privacy" />} />
            <Route path="privacy/:kind/:number/edit" element={<DocForm module="privacy" route="/admin/privacy" />} />
            <Route path="ops-docs/:kind" element={<DocList module="ops" route="/admin/ops-docs" />} />
            <Route path="ops-docs/:kind/new" element={<DocForm module="ops" route="/admin/ops-docs" />} />
            <Route path="ops-docs/:kind/:number" element={<DocDetail module="ops" route="/admin/ops-docs" />} />
            <Route path="ops-docs/:kind/:number/edit" element={<DocForm module="ops" route="/admin/ops-docs" />} />
          </Route>
          <Route path="/approvals" element={<RequireAuth permission="workflow.inbox.read"><Approvals /></RequireAuth>} />
          <Route path="/preferences" element={<RequireAuth><PreferencesPage /></RequireAuth>} />
          <Route path="/notifications" element={<RequireAuth permission="notify.inbox.read"><Notifications /></RequireAuth>} />
          <Route path="/planned/:id" element={<RequireAuth><Planned /></RequireAuth>} />
          <Route path="/dashboards/*" element={<DashboardsApp />} />
          <Route path="/mm/*" element={<MmApp />} />
          <Route path="/wm/*" element={<WmApp />} />
          <Route path="/sd/*" element={<SdApp />} />
          <Route path="/crm/*" element={<CrmApp />} />
          <Route path="/plm/*" element={<PlmApp />} />
          <Route path="/pp/*" element={<PpApp />} />
          <Route path="/qm/*" element={<QmApp />} />
          <Route path="/pm/*" element={<PmApp />} />
          <Route path="/m/scan/*" element={<ScanApp />} />
          <Route path="/m/*" element={<MobileApp />} />
          <Route path="/ps/*" element={<PsApp />} />
          <Route path="/hcm/*" element={<HcmApp />} />
          <Route path="/co/*" element={<CoApp />} />
          <Route path="/src/*" element={<SrcApp />} />
          <Route path="/supplier-portal/*" element={<PortalApp />} />
          <Route path="/customer-portal/*" element={<CustomerPortalApp />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
        </Suspense>
        </ToastProvider>
      </AiProvider>
    </AuthProvider>
  );
}
