import { Navigate, Route, Routes } from 'react-router-dom';
import AppShell from '../shell/AppShell.jsx';
import { RequireAuth, useAuth } from '../platform/Auth.jsx';
import { dashboardNav } from './registry.js';
import { DrillPortfolio, DrillProject, DrillWbs, RoleDashboard } from './RoleViews.jsx';
import { ExecutiveDashboard, FinanceDashboard, HrDashboard, ProcurementDashboard, ProjectsDashboard, SalesDashboard } from './views.jsx';

/** Entry point of the lazily loaded dashboards chunk (charts and widgets are only downloaded when a dashboard is opened). */
export default function DashboardsApp() {
  const { can } = useAuth();
  return (
    <RequireAuth>
      <AppShell module={{ title: 'Dashboards', root: '/dashboards', icon: 'bars' }} nav={dashboardNav(can)} tag="Management dashboards">
        <Routes>
          <Route index element={<ExecutiveDashboard />} />
          <Route path="finance" element={<FinanceDashboard />} />
          <Route path="sales" element={<SalesDashboard />} />
          <Route path="projects" element={<ProjectsDashboard />} />
          <Route path="hr" element={<HrDashboard />} />
          <Route path="procurement" element={<ProcurementDashboard />} />
          <Route path="role/:slug" element={<RoleDashboard />} />
          <Route path="drill" element={<DrillPortfolio />} />
          <Route path="drill/:project" element={<DrillProject />} />
          <Route path="drill/:project/:wbs" element={<DrillWbs />} />
          <Route path="*" element={<Navigate to="/dashboards" replace />} />
        </Routes>
      </AppShell>
    </RequireAuth>
  );
}
