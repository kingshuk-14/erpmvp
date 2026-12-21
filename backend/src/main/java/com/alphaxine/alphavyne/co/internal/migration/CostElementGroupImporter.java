package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoB1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of Cost element groups (reference data, wave B1): adds records through the same checks and audit as the Admin Console. */
@Component
public class CostElementGroupImporter extends RefKindImporter {
    public CostElementGroupImporter(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), CoB1.CE_GROUP), "CO_CE_GROUP", "Cost element groups", 901); }
}
