package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.fi.api.ScheduledReportSource;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/** The Controlling reports that can be downloaded as CSV and e-mailed on a schedule (CO-064): cost-centre actuals of the month, internal orders, and the lines of the approved budget plan of the year. Finance owns the schedule. */
public final class CoScheduledReports {
    private CoScheduledReports() {}

    @Component
    public static class CostCentreActuals implements ScheduledReportSource {
        private final CoB2Service b2;
        public CoB2Service service() { return b2; }
        public CostCentreActuals(CoB2Service b2) { this.b2 = b2; }
        @Override public String id() { return "CO_COST_CENTRE_ACTUALS"; }
        @Override public String title() { return "Cost-centre actuals posted in the month"; }
        @Override public Output render(String company, YearMonth period) { return new Output("cost-centre-actuals-" + company + "-" + period + ".csv", "text/csv", b2.actualsCsv(company, period.atDay(1), period.atEndOfMonth(), null).getBytes(StandardCharsets.UTF_8)); }
    }

    @Component
    public static class InternalOrders implements ScheduledReportSource {
        private final CoB2Service b2;
        public InternalOrders(CoB2Service b2) { this.b2 = b2; }
        @Override public String id() { return "CO_INTERNAL_ORDERS"; }
        @Override public String title() { return "Internal orders: budget, collected cost and remaining budget"; }
        @Override public Output render(String company, YearMonth period) { return new Output("internal-orders-" + company + "-" + period + ".csv", "text/csv", b2.orderCsv(b2.orderReport(company, null)).getBytes(StandardCharsets.UTF_8)); }
    }

    @Component
    public static class PlanLines implements ScheduledReportSource {
        private final RecordStores stores;
        private final PlanningService planning;
        public PlanLines(RecordStores stores, PlanningService planning) { this.stores = stores; this.planning = planning; }
        @Override public String id() { return "CO_PLAN_LINES"; }
        @Override public String title() { return "Lines of the approved budget plan of the year (the latest version)"; }

        @Override
        public Output render(String company, YearMonth period) {
            List<Doc> plans = stores.of("co").list(RecordStore.Query.of(CoDocTypes.PLAN).company(company).status("APPROVED").limit(500)).stream()
                    .filter(p -> String.valueOf(period.getYear()).equals(Data.str(p.data(), "year")) && "BUDGET".equals(Data.str(p.data(), "planKind"))).sorted(Comparator.comparing(Doc::number)).toList();
            if (plans.isEmpty()) throw new PlatformException.Invalid("Company " + company + " has no approved budget plan for " + period.getYear() + ".");
            Doc plan = plans.get(plans.size() - 1);
            return new Output("plan-" + plan.number() + ".csv", "text/csv", planning.exportCsv(plan).getBytes(StandardCharsets.UTF_8));
        }
    }
}
