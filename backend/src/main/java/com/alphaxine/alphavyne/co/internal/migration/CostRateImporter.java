package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of cost rates per grade (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class CostRateImporter extends RefKindImporter {
    public CostRateImporter(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), com.alphaxine.alphavyne.co.api.CoDocTypes.COST_RATE), "CO_COST_RATE", "Cost rates per grade", 338); }
}
