package com.alphaxine.alphavyne.co.api;

import java.time.LocalDate;
import java.util.List;

/**
 * What the sales and project modules offer Controlling for profitability analysis (CO-004), so Controlling never reads their documents. A fact is one revenue, cost-of-goods or
 * project-cost amount with the dimensions it can be analysed by. Amounts are positive for revenue and cost; credits (credit memos, returns) are negative. Amounts are in the document currency.
 */
public interface ProfitabilitySource {
    /**
     * LABOUR_COST is approved timesheet hours at the grade cost rate (WP-04), UNRATED_HOURS carries hours in thousandths (not money) that could not be costed because the employee has no grade or the
     * grade has no cost rate on the work date, and BOOKED_LABOUR is a project cost booking that was made from those same hours (counted as project cost on the GOODS basis, left out on the HOURS basis so the hours are not counted twice).
     */
    enum Kind { REVENUE, COGS, PROJECT_COST, LABOUR_COST, UNRATED_HOURS, BOOKED_LABOUR }

    record Fact(String source, Kind kind, String ref, LocalDate date, String currency, String product, String customer, String channel, String project, long amount) {}

    List<Fact> facts(String companyCode, LocalDate from, LocalDate to);
}
