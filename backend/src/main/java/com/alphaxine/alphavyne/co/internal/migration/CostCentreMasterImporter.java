package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of cost centre master and assignment (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class CostCentreMasterImporter extends RefKindImporter {
    public CostCentreMasterImporter(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), com.alphaxine.alphavyne.co.api.CoDocTypes.CC_ASSIGNMENT), "CO_COST_CENTRE", "Cost centre master and assignment", 337); }
}
