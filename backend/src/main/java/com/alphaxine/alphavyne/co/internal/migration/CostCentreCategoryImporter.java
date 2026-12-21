package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of cost centre categories (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class CostCentreCategoryImporter extends RefKindImporter {
    public CostCentreCategoryImporter(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), com.alphaxine.alphavyne.co.api.CoA1.CC_CATEGORY), "CO_CC_CATEGORY", "Cost centre categories", 331); }
}
