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
import Approvals from './platform/Approvals.jsx';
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
        <Suspense fallback={<div className="content" role="status" aria-busy="true"><SkeletonBlock lines={5} h={20} /></div>}>
        <Routes>
          <Route path="/login" element={<Login />} />
          <Route path="/careers/:slug" element={<CareerSitePage />} />
          <Route path="/" element={<RequireAuth><Launcher /></RequireAuth>} />
          <Route element={<FinanceShell />}>
            <Route path="/finance" element={<Dashboard />} />
            <Route path="/finance/accounts" element={<ChartOfAccounts />} />
            <Route path="/finance/journal/new" element={<JournalEntry />} />
            <Route path="/finance/journal" element={<JournalRegister />} />
            <Route path="/finance/ledger" element={<GeneralLedger />} />
            <Route path="/finance/trial-balance" element={<TrialBalance />} />
            <Route path="/finance/statements" element={<Statements />} />
            <Route path="/finance/periods" element={<Periods />} />
            <Route path="/finance/receivables" element={<OpenItems key="AR" type="AR" />} />
            <Route path="/finance/payables" element={<OpenItems key="AP" type="AP" />} />
            <Route path="/finance/reconciliation" element={<Reconciliation />} />
            <Route path="/finance/period-end" element={<YearEnd />} />
            <Route path="/finance/asset-register" element={<AssetRegister />} />
            <Route path="/finance/treasury" element={<TreasuryPage />} />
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
          </Route>
          <Route path="/approvals" element={<RequireAuth permission="workflow.inbox.read"><Approvals /></RequireAuth>} />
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
