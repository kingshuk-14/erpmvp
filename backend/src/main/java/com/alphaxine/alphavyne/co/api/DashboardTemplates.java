package com.alphaxine.alphavyne.co.api;

import java.util.List;

/**
 * The built-in reference data of the role dashboards (WP-14): the four fixed role views with their default widget layout and three layout templates. Widget ids are the ids of the
 * front end's widget library (frontend/src/dashboards/widgets.jsx); an id the front end does not know is skipped, never an error. A published layout (reference kind DASH_LAYOUT)
 * replaces the default of its role; the templates are what a publisher starts from. Nothing here is statutory or customer data.
 */
public final class DashboardTemplates {
    private DashboardTemplates() {}

    public record Role(String code, String title, String description, List<String> defaultWidgets) {}

    public record Template(String id, String name, String description, List<String> widgets) {}

    public static final String PMO = "PMO", DELIVERY_HEAD = "DELIVERY_HEAD", PM = "PM", FINANCE = "FINANCE";

    public static final List<Role> ROLES = List.of(
            new Role(PMO, "PMO", "Portfolio health, margin, billing, utilisation and the project-to-ledger reconciliation.",
                    List.of("kpiProjects", "kpiMargin", "kpiUtilisation", "projectHealth", "projectMargin", "projectBilling", "utilisationGauge", "psLedgerRecon")),
            new Role(DELIVERY_HEAD, "Delivery Head", "Utilisation, headcount, contract expiries and the health of delivery projects.",
                    List.of("kpiUtilisation", "kpiProjects", "kpiHeadcount", "utilisationGauge", "projectHealth", "contractExpiry", "headcountSplit")),
            new Role(PM, "Project Manager", "The projects you manage: health, margin and billing.",
                    List.of("kpiProjects", "kpiMargin", "projectHealth", "projectMargin", "projectBilling")),
            new Role(FINANCE, "Finance", "Revenue, receivables, payables, cash, project billing and the project-to-ledger reconciliation.",
                    List.of("kpiRevenue", "kpiReceivables", "kpiPayables", "kpiCash", "revenueTrend", "agingAR", "agingAP", "projectBilling", "psLedgerRecon", "ledgerHealth")));

    public static final List<Template> TEMPLATES = List.of(
            new Template("DELIVERY_OVERVIEW", "Delivery overview", "Health, utilisation and people for the delivery organisation.",
                    List.of("kpiProjects", "kpiUtilisation", "kpiHeadcount", "projectHealth", "utilisationGauge", "headcountSplit", "contractExpiry")),
            new Template("MARGIN_AND_BILLING", "Margin and billing", "Project margin, billing and receivables side by side.",
                    List.of("kpiMargin", "kpiRevenue", "kpiReceivables", "projectMargin", "projectBilling", "agingAR")),
            new Template("CLOSE_AND_RECONCILE", "Close and reconcile", "What Finance and the PMO look at before a period close.",
                    List.of("kpiProjects", "kpiApprovals", "psLedgerRecon", "ledgerHealth", "projectBilling", "approvalsList")));

    public static boolean isRole(String code) { return ROLES.stream().anyMatch(r -> r.code().equals(code)); }

    public static Template template(String id) { return TEMPLATES.stream().filter(t -> t.id().equals(id)).findFirst().orElse(null); }
}
