package com.alphaxine.alphavyne.hcm.api;

import java.util.List;

/** Published read-only workforce supply per position (filled, recruiting, projected leavers, demand entered) for PS/PP capacity models. Supply side plus the demand entered in HCM; no personal data. */
public interface WorkforceSupplyApi {
    List<PositionSupply> supply(String companyCode);

    /** @param projectedLeavers decimal text, one decimal; @param demandHeadcount headcount demanded at the planning horizon (entered demand, 0 if none). */
    record PositionSupply(String position, String title, long approvedHeadcount, long filled, long inRecruitment, String projectedLeavers, long demandHeadcount) {}
}
