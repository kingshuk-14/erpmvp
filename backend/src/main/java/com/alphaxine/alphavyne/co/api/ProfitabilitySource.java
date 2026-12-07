package com.alphaxine.alphavyne.co.api;

import java.time.LocalDate;
import java.util.List;

/**
 * What the sales and project modules offer Controlling for profitability analysis (CO-004), so Controlling never reads their documents. A fact is one revenue, cost-of-goods or
 * project-cost amount with the dimensions it can be analysed by. Amounts are positive for revenue and cost; credits (credit memos, returns) are negative. Amounts are in the document currency.
 */
public interface ProfitabilitySource {
    enum Kind { REVENUE, COGS, PROJECT_COST }

    record Fact(String source, Kind kind, String ref, LocalDate date, String currency, String product, String customer, String channel, String project, long amount) {}

    List<Fact> facts(String companyCode, LocalDate from, LocalDate to);
}
