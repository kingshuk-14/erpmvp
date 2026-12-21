package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoCommitmentSource;
import com.alphaxine.alphavyne.mm.api.CostCentreCommitmentApi;
import java.util.List;
import org.springframework.stereotype.Component;

/** The purchasing source of cost centre commitments (A-1704, A-1707): open order lines and, while mm.w1.line_cost_objects is on, approved requisition lines that name a cost centre. Whether they count is still co.availability.include_commitments. */
@Component
public class MmCostCentreCommitments implements CoCommitmentSource {
    private final CostCentreCommitmentApi purchasing;

    public MmCostCentreCommitments(CostCentreCommitmentApi purchasing) { this.purchasing = purchasing; }

    @Override
    public List<Commitment> openFor(String companyCode) {
        return purchasing.openFor(companyCode).stream().map(c -> new Commitment(c.document(), c.line(), c.costCentre(), c.companyCode(), c.costElement(), c.expected(), c.openValue(), c.currency())).toList();
    }
}
