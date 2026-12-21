package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of cost elements (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class CostElementImporter extends RefKindImporter {
    public CostElementImporter(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), com.alphaxine.alphavyne.co.api.CoA1.COST_ELEMENT), "CO_COST_ELEMENT", "Cost elements", 330); }
}
