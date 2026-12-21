package com.alphaxine.alphavyne.mm.api;

import java.time.LocalDate;
import java.util.List;

/** Read-only list of the posted goods issues charged to a cost object (WP-14 reconciliation of project cost with the ledger). Nothing is changed. */
public interface CostObjectIssues {
    record Issue(String number, String companyCode, LocalDate date, String wbs) {}

    /** Posted ISSUE_COST_OBJECT movements to the cost object of the given type (for example PROJECT), oldest first. */
    List<Issue> postedIssues(String costObjectType, String costObject);
}
