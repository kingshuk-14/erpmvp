package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of activities (activity-based costing) (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class ActivityImporter extends RefKindImporter {
    public ActivityImporter(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), com.alphaxine.alphavyne.co.api.CoDocTypes.ACTIVITY), "CO_ACTIVITY", "Activities (activity-based costing)", 339); }
}
