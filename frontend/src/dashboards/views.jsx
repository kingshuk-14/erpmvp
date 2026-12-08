import { DashboardPage } from './framework.jsx';
import { W } from './widgets.jsx';

const v = (title, subtitle, ids) => function View() { return <DashboardPage title={title} subtitle={subtitle} widgets={ids.map((i) => W[i])} />; };

export const ExecutiveDashboard = v('Executive overview', 'Management view across finance, sales, delivery, people and approvals. Every tile opens the list behind it.',
  ['kpiRevenue', 'kpiProfit', 'kpiCash', 'kpiReceivables', 'kpiPayables', 'kpiPipeline', 'kpiProjects', 'kpiUtilisation', 'kpiHeadcount', 'kpiAttrition', 'kpiApprovals',
    'revenueTrend', 'financialPosition', 'agingAR', 'agingAP', 'cashForecast', 'projectHealth', 'projectBilling', 'pipelineFunnel', 'headcountSplit', 'approvalsList']);
export const FinanceDashboard = v('Finance dashboard', 'Revenue, profit, receivables, payables and cash for the selected company.',
  ['kpiRevenue', 'kpiProfit', 'kpiCash', 'kpiReceivables', 'kpiPayables', 'revenueTrend', 'financialPosition', 'agingAR', 'agingAP', 'cashForecast', 'ledgerHealth', 'approvalsList']);
export const SalesDashboard = v('Sales and CRM', 'Pipeline, forecast and quota attainment from the CRM module.',
  ['kpiPipeline', 'kpiApprovals', 'pipelineFunnel', 'forecastMonths', 'quota', 'leadsByStatus']);
export const ProjectsDashboard = v('Projects', 'Portfolio health, margin at completion, earned value and utilisation.',
  ['kpiProjects', 'kpiMargin', 'kpiUtilisation', 'projectHealth', 'projectBilling', 'utilisationGauge', 'projectMargin']);
export const HrDashboard = v('People (HR)', 'Headcount, attrition and tenure. Groups smaller than five are hidden by the API.',
  ['kpiHeadcount', 'kpiAttrition', 'kpiUtilisation', 'headcountSplit', 'headcountMove', 'tenure', 'contractExpiry']);
export const ProcurementDashboard = v('Procurement', 'Spend by vendor, purchase orders and stock below the reorder point.',
  ['kpiApprovals', 'spendVendors', 'poStatus', 'reorder']);
