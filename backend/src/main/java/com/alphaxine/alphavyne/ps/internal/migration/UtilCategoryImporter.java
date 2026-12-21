package com.alphaxine.alphavyne.ps.internal.migration;

import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of utilisation rules (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class UtilCategoryImporter extends RefKindImporter {
    public UtilCategoryImporter(ReferenceApi refs) { super(refs, kindOf(new PsDocTypes(), com.alphaxine.alphavyne.ps.api.PsA1.UTIL_CATEGORY), "PS_UTIL_CATEGORY", "Utilisation rules", 345); }
}
