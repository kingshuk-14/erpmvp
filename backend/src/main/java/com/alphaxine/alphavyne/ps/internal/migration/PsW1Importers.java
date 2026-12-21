package com.alphaxine.alphavyne.ps.internal.migration;

import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW1;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of the gap wave 1 Project System reference data (budget set aside per fiscal year). */
@Component
public class PsW1Importers extends RefKindImporter {
    public PsW1Importers(ReferenceApi refs) { super(refs, kindOf(new PsDocTypes(), PsW1.BUDGET_YEAR), "PS_BUDGET_YEAR", "Project budget per fiscal year", 961); }
}
