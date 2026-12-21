package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of planning drivers (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class PlanDriverImporter extends RefKindImporter {
    public PlanDriverImporter(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), com.alphaxine.alphavyne.co.api.CoDocTypes.DRIVER), "CO_DRIVER", "Planning drivers", 340); }
}
