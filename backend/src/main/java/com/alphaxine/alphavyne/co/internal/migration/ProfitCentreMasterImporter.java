package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of profit centre master (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class ProfitCentreMasterImporter extends RefKindImporter {
    public ProfitCentreMasterImporter(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), com.alphaxine.alphavyne.co.api.CoA1.PC_ATTR), "CO_PROFIT_CENTRE", "Profit centre master", 333); }
}
