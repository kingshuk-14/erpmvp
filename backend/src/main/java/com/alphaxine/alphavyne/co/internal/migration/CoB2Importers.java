package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoB2;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of the wave B2 Controlling reference data (scheduled allocation cycles). */
@Component
public class CoB2Importers extends RefKindImporter {
    public CoB2Importers(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), CoB2.SCHEDULED_CYCLE), "CO_SCHEDULED_CYCLE", "Scheduled allocation cycles", 910); }
}
