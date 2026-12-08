import { Navigate, Route, Routes } from 'react-router-dom';
import AppShell from '../shell/AppShell.jsx';
import { RequireAuth, useAuth } from '../platform/Auth.jsx';
import { dashboardNav } from './registry.js';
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
          <Route path="*" element={<Navigate to="/dashboards" replace />} />
        </Routes>
      </AppShell>
    </RequireAuth>
  );
}
