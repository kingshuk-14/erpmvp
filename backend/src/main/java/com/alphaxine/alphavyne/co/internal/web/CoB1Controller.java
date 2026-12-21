package com.alphaxine.alphavyne.co.internal.web;

import com.alphaxine.alphavyne.co.api.CoB1;
import com.alphaxine.alphavyne.co.internal.service.ActivityPriceService;
import com.alphaxine.alphavyne.co.internal.service.CoReportsB1Service;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave B1 reports of Controlling: activity price analysis and proposals (CO-015), cost element group and user-defined reports (CO-009, CO-063) and the budget holder's view (CO-065). All read only. */
@RestController
@RequestMapping("/api/co/b1")
public class CoB1Controller {
    private final ActivityPriceService prices;
    private final CoReportsB1Service reports;

    public CoB1Controller(ActivityPriceService prices, CoReportsB1Service reports) { this.prices = prices; this.reports = reports; }

    private static int year(Integer y) { return y == null ? LocalDate.now().getYear() : y; }

    @GetMapping("/activity-prices/analysis")
    @RequirePermission(CoB1.P_ACTPRICE_ANALYSE)
    public Map<String, Object> analysis(@RequestParam("company") String company, @RequestParam(name = "year", required = false) Integer year) { return prices.analysis(company, year(year)); }

    @GetMapping("/activity-prices/proposals")
    @RequirePermission(CoB1.P_ACTPRICE_PROPOSE)
    public List<Map<String, Object>> proposals(@RequestParam("company") String company) { return prices.propose(company); }

    @GetMapping("/reports/run")
    @RequirePermission(CoB1.P_GROUP_REPORT)
    public Map<String, Object> run(@RequestParam("company") String company, @RequestParam(name = "definition", required = false) String definition, @RequestParam(name = "groups", required = false) String groups,
                                   @RequestParam(name = "year", required = false) Integer year, @RequestParam(name = "costCentre", required = false) String costCentre, @RequestParam(name = "fromMonth", required = false) Integer fromMonth,
                                   @RequestParam(name = "toMonth", required = false) Integer toMonth) {
        return reports.run(company, definition, groups, year, costCentre, fromMonth, toMonth, CurrentUser.require());
    }

    @GetMapping("/reports/export")
    @RequirePermission(CoB1.P_REPORT_RUN)
    public Map<String, Object> export(@RequestParam("company") String company, @RequestParam(name = "definition", required = false) String definition, @RequestParam(name = "groups", required = false) String groups,
                                      @RequestParam(name = "year", required = false) Integer year, @RequestParam(name = "costCentre", required = false) String costCentre, @RequestParam(name = "fromMonth", required = false) Integer fromMonth,
                                      @RequestParam(name = "toMonth", required = false) Integer toMonth) {
        Map<String, Object> r = reports.run(company, definition, groups, year, costCentre, fromMonth, toMonth, CurrentUser.require());
        return Data.mapOf("filename", "cost-report-" + r.get("year") + ".csv", "mediaType", "text/csv", "content", reports.csv(r));
    }

    @GetMapping("/budget-holder")
    @RequirePermission(CoB1.P_BUDGETHOLDER)
    public Map<String, Object> budgetHolder(@RequestParam("company") String company, @RequestParam(name = "year", required = false) Integer year) { return reports.budgetHolder(company, year(year), CurrentUser.require()); }
}
