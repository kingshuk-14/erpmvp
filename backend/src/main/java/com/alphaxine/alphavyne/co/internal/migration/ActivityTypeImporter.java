package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoB1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of Activity types and prices (reference data, wave B1): adds records through the same checks and audit as the Admin Console. */
@Component
public class ActivityTypeImporter extends RefKindImporter {
    public ActivityTypeImporter(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), CoB1.ACTIVITY_TYPE), "CO_ACTIVITY_TYPE", "Activity types and prices", 900); }
}
